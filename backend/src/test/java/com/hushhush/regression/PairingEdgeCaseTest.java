package com.hushhush.regression;

import static com.hushhush.regression.support.Rows.*;
import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.BuildResult;
import com.hushhush.engine.BuiltCase;
import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.PairingIssue;
import com.hushhush.engine.StepInstance;
import com.hushhush.model.CaseRow;
import com.hushhush.model.EventRow;
import com.hushhush.model.RawWorkbook;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Synthetic anomaly fixtures against the CaseBuilder contract v3. Written against signatures, not run. */
class PairingEdgeCaseTest {

    private static boolean has(BuildResult r, PairingIssue.Code c) {
        return r.issues().stream().anyMatch(i -> i.code() == c);
    }

    private static BuiltCase only(BuildResult r, String id) {
        return r.cases().stream().filter(c -> id.equals(c.caseId())).findFirst().orElseThrow();
    }

    /** Every EventRow exactly once, by identity. Shared by all tests below. */
    static void assertEventConservation(RawWorkbook wb, BuildResult r) {
        Map<EventRow, Integer> seen = new IdentityHashMap<>();
        for (BuiltCase c : r.cases()) {
            for (StepInstance s : c.steps()) {
                if (s.start() != null) seen.merge(s.start(), 1, Integer::sum);
                if (s.complete() != null) seen.merge(s.complete(), 1, Integer::sum);
                s.extraEvents().forEach(e -> seen.merge(e, 1, Integer::sum));
            }
            c.unpairable().forEach(e -> seen.merge(e, 1, Integer::sum));
        }
        r.caselessEvents().forEach(e -> seen.merge(e, 1, Integer::sum));
        for (EventRow e : wb.events()) {
            assertEquals(1, seen.getOrDefault(e, 0), "event placed exactly once: " + e.ref());
        }
        assertEquals(wb.events().size(), seen.size(), "no event invented");
    }

    /** Every CaseRow exactly once. */
    static void assertCaseRowConservation(RawWorkbook wb, BuildResult r) {
        Map<CaseRow, Integer> seen = new IdentityHashMap<>();
        for (BuiltCase c : r.cases()) {
            if (c.caseRow() != null) seen.merge(c.caseRow(), 1, Integer::sum);
            c.extraCaseRows().forEach(x -> seen.merge(x, 1, Integer::sum));
        }
        r.unkeyedCaseRows().forEach(x -> seen.merge(x, 1, Integer::sum));
        for (CaseRow c : wb.cases()) {
            assertEquals(1, seen.getOrDefault(c, 0), "case row placed exactly once: " + c.ref());
        }
    }

    private static BuildResult run(RawWorkbook wb) {
        BuildResult r = CaseBuilder.build(wb);
        assertEventConservation(wb, r);
        assertCaseRowConservation(wb, r);
        return r;
    }

    @Test
    void cleanPairProducesOnePairedStepAndNoIssues() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "09:00", 2)),
                list(ev("e1", "C1", "QA", "Start", "10:00", 1, 2), ev("e2", "C1", "QA", "Complete", "10:30", 1, 3)));
        var r = run(wb);
        assertEquals(List.of(), r.issues());
        var s = only(r, "C1").steps().get(0);
        assertNotNull(s.start());
        assertNotNull(s.complete());
    }

    @Test
    void orphanStartIsKeptAndFlagged() {
        var wb = wb("w", List.of(cs("C1", "In progress", "Standard", "09:00", 2)),
                list(ev("e1", "C1", "QA", "Start", "10:00", 1, 2)));
        var r = run(wb);
        assertTrue(has(r, PairingIssue.Code.MISSING_COMPLETE));
        assertNull(only(r, "C1").steps().get(0).complete());
    }

    @Test
    void orphanCompleteIsKeptAndFlagged() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "09:00", 2)),
                list(ev("e1", "C1", "QA", "Complete", "10:00", 1, 2)));
        var r = run(wb);
        assertTrue(has(r, PairingIssue.Code.MISSING_START));
    }

    @Test
    void reversedPairIsFlaggedNotRepaired() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "09:00", 2)),
                list(ev("e1", "C1", "QA", "Start", "11:00", 1, 2), ev("e2", "C1", "QA", "Complete", "10:00", 1, 3)));
        var r = run(wb);
        assertTrue(has(r, PairingIssue.Code.COMPLETE_BEFORE_START));
        var s = only(r, "C1").steps().get(0);
        assertEquals(t("11:00"), s.start().timestamp(), "timestamps are not swapped");
    }

    @Test
    void duplicateCompleteRulePicksFirstCompleteNotBeforeStart() {
        // Contract v3 Q2: earliest Complete AT OR AFTER the chosen Start. 09:00 is before Start, 12:00 is valid.
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", "C1", "QA", "Start", "10:00", 1, 2),
                        ev("e2", "C1", "QA", "Complete", "09:00", 1, 3),
                        ev("e3", "C1", "QA", "Complete", "12:00", 1, 4)));
        var r = run(wb);
        assertTrue(has(r, PairingIssue.Code.DUPLICATE_COMPLETE));
        var s = only(r, "C1").steps().get(0);
        assertEquals(t("12:00"), s.complete().timestamp());
        assertEquals(1, s.extraEvents().size());
        assertFalse(has(r, PairingIssue.Code.COMPLETE_BEFORE_START), "a valid pairing exists");
    }

    @Test
    void duplicateStartUsesEarliestAndKeepsTheRest() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", "C1", "QA", "Start", "10:05", 1, 2),
                        ev("e2", "C1", "QA", "Start", "10:00", 1, 3),
                        ev("e3", "C1", "QA", "Complete", "10:30", 1, 4)));
        var r = run(wb);
        assertTrue(has(r, PairingIssue.Code.DUPLICATE_START));
        assertEquals(t("10:00"), only(r, "C1").steps().get(0).start().timestamp());
    }

    @Test
    void equalTimestampsInOnePairAreNotAnIssue() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", "C1", "QA", "Start", "10:00", 1, 2), ev("e2", "C1", "QA", "Complete", "10:00", 1, 3)));
        assertEquals(List.of(), run(wb).issues());
    }

    @Test
    void equalStartsAcrossStepsTieBreakByStepInstance() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", "C1", "B", "Start", "10:00", 2, 2), ev("e2", "C1", "B", "Complete", "10:10", 2, 3),
                        ev("e3", "C1", "A", "Start", "10:00", 1, 4), ev("e4", "C1", "A", "Complete", "10:10", 1, 5)));
        var steps = only(run(wb), "C1").steps();
        assertEquals(1, steps.get(0).stepInstance());
        assertEquals(2, steps.get(1).stepInstance());
    }

    @Test
    void activityMismatchIsFlaggedExactAfterTrimOnly() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", "C1", "QA", "Start", "10:00", 1, 2), ev("e2", "C1", "qa", "Complete", "10:10", 1, 3)));
        assertTrue(has(run(wb), PairingIssue.Code.ACTIVITY_MISMATCH));
    }

    @Test
    void lifecycleVariantsAreAcceptedButUnknownIsKeptAndFlagged() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", "C1", "QA", " start ", "10:00", 1, 2), ev("e2", "C1", "QA", "COMPLETE", "10:10", 1, 3),
                        ev("e3", "C1", "QA", "Paused", "10:20", 1, 4)));
        var r = run(wb);
        assertTrue(has(r, PairingIssue.Code.UNKNOWN_LIFECYCLE));
        assertEquals(1, only(r, "C1").unpairable().size());
    }

    @Test
    void nullKeysNeverDropEvents() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", null, "QA", "Start", "10:00", 1, 2),
                        ev("e2", "C1", "QA", "Start", "10:00", null, 3),
                        ev("e3", "C1", "QA", "Start", null, 1, 4)));
        var r = run(wb);
        assertTrue(has(r, PairingIssue.Code.MISSING_KEY));
        assertEquals(1, r.caselessEvents().size());
    }

    @Test
    void eventForCaseNotInCasesSheetIsFlaggedAndKept() {
        var wb = wb("w", List.of(), list(ev("e1", "GHOST", "QA", "Start", "10:00", 1, 2), ev("e2", "GHOST", "QA", "Complete", "10:10", 1, 3)));
        var r = run(wb);
        assertTrue(has(r, PairingIssue.Code.EVENT_UNKNOWN_CASE));
        assertNull(only(r, "GHOST").caseRow());
    }

    @Test
    void caseWithNoEventsStillExistsWithEmptySteps() {
        var wb = wb("w", List.of(cs("C1", "In progress", "Standard", "08:00", 2)), list());
        var c = only(run(wb), "C1");
        assertTrue(c.steps().isEmpty());
    }

    @Test
    void duplicateCaseRowIsKeptAsExtraAndFlagged() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2), cs("C1", "In progress", "Approved", "09:00", 3)), list());
        var r = run(wb);
        assertTrue(has(r, PairingIssue.Code.DUPLICATE_CASE));
        assertEquals("Completed", only(r, "C1").caseRow().status());
        assertEquals(1, only(r, "C1").extraCaseRows().size());
    }

    @Test
    void caseRowWithNullIdIsNotDropped() {
        var wb = wb("w", List.of(cs(null, "Completed", "Standard", "08:00", 2)), list());
        var r = run(wb);
        assertEquals(1, r.unkeyedCaseRows().size());
        assertTrue(has(r, PairingIssue.Code.UNKEYED_CASE_ROW));
    }

    @Test
    void emptyStringCaseIdDoesNotCollideWithCaselessHolder() {
        var wb = wb("w", List.of(cs("", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", null, "QA", "Start", "10:00", 1, 2), ev("e2", "", "QA", "Start", "10:00", 1, 3)));
        run(wb); // conservation asserts inside
    }

    @Test
    void caseIdsDifferingByCaseAreDifferentCases() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2), cs("c1", "Completed", "Standard", "08:00", 3)), list());
        assertEquals(2, run(wb).cases().size());
    }

    @Test
    void sameCaseIdInTwoWorkbooksStaysIsolated() {
        var a = wb("a", List.of(cs("C1", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", "C1", "QA", "Start", "10:00", 1, 2), ev("e2", "C1", "QA", "Complete", "10:10", 1, 3)));
        var b = wb("b", List.of(cs("C1", "In progress", "Standard", "08:00", 2)), list());
        assertEquals(1, only(run(a), "C1").steps().size());
        assertEquals(0, only(run(b), "C1").steps().size());
    }

    @Test
    void buildIsDeterministic() {
        var wb = wb("w", List.of(cs("C1", "Completed", "Standard", "08:00", 2)),
                list(ev("e1", "C1", "B", "Start", "10:00", 2, 2), ev("e2", "C1", "B", "Complete", "10:10", 2, 3),
                        ev("e3", "C1", "A", "Start", "09:00", 1, 4), ev("e4", "C1", "A", "Complete", "09:10", 1, 5)));
        assertEquals(CaseBuilder.build(wb).issues().toString(), CaseBuilder.build(wb).issues().toString());
        List<Integer> o1 = new ArrayList<>(), o2 = new ArrayList<>();
        only(CaseBuilder.build(wb), "C1").steps().forEach(s -> o1.add(s.stepInstance()));
        only(CaseBuilder.build(wb), "C1").steps().forEach(s -> o2.add(s.stepInstance()));
        assertEquals(o1, o2);
        assertEquals(List.of(1, 2), o1, "time order, not input order");
    }
}
