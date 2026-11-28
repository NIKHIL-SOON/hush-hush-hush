package com.hushhush.regression;

import static com.hushhush.regression.support.Rows.*;
import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.BuildResult;
import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.TimingAnalyzer;
import com.hushhush.engine.TimingKinds;
import com.hushhush.engine.TimingResult;
import com.hushhush.model.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Timing contract v1 checks on synthetic fixtures. Hand-computed expectations. Written against signatures, not run. */
class TimingEdgeCaseTest {

    private static TimingResult time(RawWorkbook wb) {
        return TimingAnalyzer.analyze(wb.sourceName(), CaseBuilder.build(wb));
    }

    private static CaseTiming ct(TimingResult r, String id) {
        return r.cases().stream().filter(c -> id.equals(c.caseId())).findFirst().orElseThrow();
    }

    private static List<EventRow> step(String c, int n, String act, String s, String e, int row) {
        return list(ev("s" + c + n, c, act, "Start", s, n, row), ev("e" + c + n, c, act, "Complete", e, n, row + 1));
    }

    private static RawWorkbook oneCase(String status, String opened, List<EventRow> events) {
        return wb("w", List.of(cs("C1", status, "Standard", opened, 2)), events);
    }

    @Test
    void firstWaitIsOpenedAtToFirstStartAndLaterWaitIsPreviousComplete() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2);
        e.addAll(step("C1", 2, "B", "10:45", "11:00", 4));
        var t = ct(time(oneCase("Completed", "09:00", e)), "C1");
        assertEquals(2, t.waits().size());
        Wait w1 = t.waits().get(0), w2 = t.waits().get(1);
        assertTrue(w1.firstWait());
        assertEquals(WaitFromKind.OPENED_AT, w1.fromKind());
        assertEquals(60, w1.minutes());
        assertFalse(w2.firstWait());
        assertEquals(WaitFromKind.PREV_COMPLETE, w2.fromKind());
        assertEquals(15, w2.minutes());
        assertEquals(60 * 60, w1.seconds());
    }

    @Test
    void bothElapsedVariantsAreSeparateAndLabelled() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2);
        e.addAll(step("C1", 2, "B", "10:45", "11:00", 4));
        var t = ct(time(oneCase("Completed", "09:00", e)), "C1");
        assertEquals(120L, t.elapsedOpenedToLastComplete());
        assertEquals(60L, t.elapsedFirstStartToLastComplete());
    }

    @Test
    void longestWaitIsReportedWithAndWithoutFirstWait() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2); // first wait 60
        e.addAll(step("C1", 2, "B", "10:45", "11:00", 4));          // later wait 15
        var t = ct(time(oneCase("Completed", "09:00", e)), "C1");
        assertEquals(60, t.longestWaitIncludingFirst().minutes());
        assertEquals(15, t.longestWaitExcludingFirst().minutes());
        assertEquals(75, t.totalWaitAllMinutes());
        assertEquals(15, t.totalWaitLaterOnlyMinutes());
    }

    @Test
    void overlapIsANegativeWaitNeverClamped() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2);
        e.addAll(step("C1", 2, "B", "10:20", "11:00", 4));
        var r = time(oneCase("Completed", "09:00", e));
        Wait w = ct(r, "C1").waits().get(1);
        assertEquals(-10, w.minutes());
        assertTrue(w.flags().contains(WaitFlag.NEGATIVE));
        assertTrue(r.findings().stream().anyMatch(f -> TimingKinds.NEGATIVE_WAIT.equals(f.kind()) && f.verdict() == Verdict.INFO));
    }

    @Test
    void negativeWaitsAreLeftOutOfStatsAndCounted() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2);
        e.addAll(step("C1", 2, "B", "10:20", "11:00", 4));
        var r = time(oneCase("Completed", "09:00", e));
        var later = r.stats().stream().filter(s -> s.groupKind().equals("FILE") && s.kind() == WaitKind.LATER_WAIT).findFirst().orElseThrow();
        assertEquals(0, later.n());
        assertEquals(1, later.negativeExcluded());
    }

    @Test
    void zeroWaitIsFlaggedZeroNotNegative() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2);
        e.addAll(step("C1", 2, "B", "10:30", "11:00", 4));
        Wait w = ct(time(oneCase("Completed", "09:00", e)), "C1").waits().get(1);
        assertEquals(0, w.minutes());
        assertTrue(w.flags().contains(WaitFlag.ZERO));
        assertFalse(w.flags().contains(WaitFlag.NEGATIVE));
    }

    @Test
    void previousStepWithoutCompleteExcludesTheNextWaitAndDoesNotBorrow() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2);
        e.add(ev("sx", "C1", "B", "Start", "10:40", 2, 4));            // step 2 has no Complete
        e.addAll(step("C1", 3, "C", "11:00", "11:30", 5));
        var t = ct(time(oneCase("Completed", "09:00", e)), "C1");
        assertEquals(2, t.waits().size(), "step 3 wait must not use step 1's Complete");
        assertTrue(t.excluded().stream().anyMatch(x -> x.stepInstance() == 3 && x.reason() == ExclusionReason.PREVIOUS_MISSING_COMPLETE));
    }

    @Test
    void stepWithoutStartIsExcludedWithReason() {
        List<EventRow> e = list(ev("e1", "C1", "A", "Complete", "10:30", 1, 2));
        var t = ct(time(oneCase("Completed", "09:00", e)), "C1");
        assertTrue(t.excluded().stream().anyMatch(x -> x.reason() == ExclusionReason.STEP_MISSING_START));
        assertTrue(t.waits().isEmpty());
    }

    @Test
    void missingCaseRowAndMissingOpenedAtExcludeOnlyTheFirstWait() {
        List<EventRow> e = step("G", 1, "A", "10:00", "10:30", 2);
        e.addAll(step("G", 2, "B", "10:45", "11:00", 4));
        var ghost = ct(time(wb("w", List.of(), e)), "G");
        assertTrue(ghost.excluded().stream().anyMatch(x -> x.reason() == ExclusionReason.NO_CASE_ROW));
        assertEquals(1, ghost.waits().size());
        assertEquals(15, ghost.waits().get(0).minutes());

        List<EventRow> e2 = step("C1", 1, "A", "10:00", "10:30", 2);
        var noOpen = ct(time(oneCase("Completed", null, e2)), "C1");
        assertTrue(noOpen.excluded().stream().anyMatch(x -> x.reason() == ExclusionReason.NO_OPENED_AT));
        assertNull(noOpen.elapsedOpenedToLastComplete());
        assertNotNull(noOpen.elapsedFirstStartToLastComplete());
    }

    @Test
    void secondsAreExactAndMinutesTruncateTowardZero() {
        LocalDateTime opened = LocalDateTime.parse("2026-08-03T10:00:00");
        LocalDateTime start = LocalDateTime.parse("2026-08-03T09:58:30"); // 90 s before opened_at
        var c = new CaseRow("C1", "Routine", "Low", opened, "x", "Completed", "Standard", "Email", "Pune", new SourceRef("Cases", 2));
        var s = new EventRow("e1", "C1", "A", "Start", start, "x", "A1", "D", "S", 1, new SourceRef("Event_Log", 2));
        var e = new EventRow("e2", "C1", "A", "Complete", start.plusMinutes(5), "x", "A1", "D", "S", 1, new SourceRef("Event_Log", 3));
        Wait w = ct(time(wb("w", List.of(c), list(s, e))), "C1").waits().get(0);
        assertEquals(-90, w.seconds());
        assertEquals(-1, w.minutes());
    }

    @Test
    void nearestRankP90AndEvenCountMedianMatchHandComputation() {
        // 11 steps: later waits are 1..10 minutes. Each step lasts 1 minute.
        List<EventRow> e = new ArrayList<>();
        int clock = 10 * 60;
        int row = 2;
        for (int n = 1; n <= 11; n++) {
            if (n > 1) clock += (n - 1);
            e.addAll(step("C1", n, "A", hhmm(clock), hhmm(clock + 1), row));
            row += 2;
            clock += 1;
        }
        var r = time(oneCase("Completed", "09:00", e));
        var s = r.stats().stream().filter(x -> x.groupKind().equals("FILE") && x.kind() == WaitKind.LATER_WAIT).findFirst().orElseThrow();
        assertEquals(10, s.n());
        assertEquals(5.5, s.median(), 1e-9);
        assertEquals(5.5, s.mean(), 1e-9);
        assertEquals(9, s.p90(), "nearest rank: ceil(0.9*10)=9th smallest");
        assertEquals(1, s.min());
        assertEquals(10, s.max());
    }

    @Test
    void firstWaitsAndLaterWaitsAreNeverMixedInStats() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2);
        e.addAll(step("C1", 2, "B", "10:45", "11:00", 4));
        var r = time(oneCase("Completed", "09:00", e));
        var first = r.stats().stream().filter(x -> x.groupKind().equals("FILE") && x.kind() == WaitKind.FIRST_WAIT).findFirst().orElseThrow();
        var later = r.stats().stream().filter(x -> x.groupKind().equals("FILE") && x.kind() == WaitKind.LATER_WAIT).findFirst().orElseThrow();
        assertEquals(60, first.max());
        assertEquals(15, later.max());
    }

    @Test
    void openCasesAreOutOfStatsByDefaultButKeepLabelledWaits() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2);
        var r = time(oneCase("In progress", "09:00", e));
        assertEquals(0, r.statsCaseCount());
        assertFalse(ct(r, "C1").completedCase());
        assertEquals(1, ct(r, "C1").waits().size());
        var withOpen = TimingAnalyzer.analyze("w", CaseBuilder.build(oneCase("In progress", "09:00", e)),
                new TimingAnalyzer.Options(true, null, null));
        assertEquals(1, withOpen.statsCaseCount());
    }

    @Test
    void unrecognisedStatusIsTreatedAsNotCompleted() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2);
        assertFalse(ct(time(oneCase("Done", "09:00", e)), "C1").completedCase());
    }

    @Test
    void noLongWaitFindingsByDefaultAndWithBasisWhenConfigured() {
        List<EventRow> e = step("C1", 1, "A", "10:00", "10:30", 2); // first wait 60
        var wb = oneCase("Completed", "09:00", e);
        assertTrue(time(wb).findings().stream().noneMatch(f -> TimingKinds.LONG_WAIT.equals(f.kind())));
        var r = TimingAnalyzer.analyze("w", CaseBuilder.build(wb), new TimingAnalyzer.Options(false, 30L, "test basis"));
        var f = r.findings().stream().filter(x -> TimingKinds.LONG_WAIT.equals(x.kind())).findFirst().orElseThrow();
        assertEquals(Verdict.INVESTIGATE, f.verdict());
        assertTrue(f.evidence().stream().anyMatch(i -> i.label().equals("Comparison basis")));
    }

    @Test
    void findingIdsAreUniqueWithinOneRun() {
        List<EventRow> e = new ArrayList<>();
        for (int n = 1; n <= 5; n++) e.addAll(step("C1", n, "A", hhmm(600 + n * 10 - 15 * (n % 2)), hhmm(600 + n * 10 + 5), 2 * n));
        var r = time(oneCase("Completed", "09:00", e));
        Set<String> ids = new HashSet<>();
        r.findings().forEach(f -> assertTrue(ids.add(f.findingId()), "duplicate id " + f.findingId()));
    }

    @Test
    void sameCaseIdInTwoWorkbooksGivesIndependentTiming() {
        var a = oneCase("Completed", "09:00", step("C1", 1, "A", "10:00", "10:30", 2));
        var b = oneCase("Completed", "09:00", step("C1", 1, "A", "12:00", "12:30", 2));
        assertEquals(60, ct(time(a), "C1").waits().get(0).minutes());
        assertEquals(180, ct(time(b), "C1").waits().get(0).minutes());
    }

    private static String hhmm(int minutes) {
        return String.format("%02d:%02d", minutes / 60, minutes % 60);
    }
}
