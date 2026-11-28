package com.hushhush.regression;

import static com.hushhush.regression.support.Rows.wb;
import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.BuildResult;
import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.TimingAnalyzer;
import com.hushhush.engine.TimingKinds;
import com.hushhush.engine.TimingResult;
import com.hushhush.model.*;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins the CURRENT behaviour of the Timing stage through its public API only (TimingAnalyzer.analyze and the result
 * records), so the stage can be refactored internally. Every expected value is worked out by hand in the comments from
 * the rules in the TimingAnalyzer Javadoc and the contract; none is taken from running the code. All fixtures sit on
 * 2026-08-03. Fixtures are built in memory (no XLSX). Not run when written.
 *
 * Where a test pins behaviour that looks questionable it says so: those are drift guards, not claims that the
 * behaviour is right. Questionable behaviours pinned here: (a) a step without Start clears the first-wait flag for
 * the rest of the case; (b) a case that has no waits still counts in statsCaseCount; (c) ties for the longest wait
 * keep the earlier wait.
 */
class TimingBehaviorPinTest {

    // ---------------------------------------------------------------- fixtures

    private static LocalDateTime T(String hms) {
        String s = hms.contains("T") ? hms : "2026-08-03T" + (hms.length() == 5 ? hms + ":00" : hms);
        return LocalDateTime.parse(s);
    }

    private static CaseRow cs(String id, String status, String opened, int row) {
        return new CaseRow(id, "Routine", "Low", opened == null ? null : T(opened), opened, status,
                "Standard", "Email", "Pune", new SourceRef("Cases", row));
    }

    private static EventRow ev(String id, String caseId, String act, String life, String hms, String actor, String dept,
                               int step, int row) {
        return new EventRow(id, caseId, act, life, hms == null ? null : T(hms), hms, actor, dept, "S", step,
                new SourceRef("Event_Log", row));
    }

    /** Start (row) and Complete (row+1) of one step. null start or complete leaves that event out. */
    private static List<EventRow> step(String c, int n, String act, String start, String complete, String sActor,
                                       String sDept, String eActor, String eDept, int row) {
        List<EventRow> l = new ArrayList<>();
        if (start != null) l.add(ev("s" + c + n, c, act, "Start", start, sActor, sDept, n, row));
        if (complete != null) l.add(ev("e" + c + n, c, act, "Complete", complete, eActor, eDept, n, row + 1));
        return l;
    }

    private static List<EventRow> step(String c, int n, String act, String start, String complete, int row) {
        return step(c, n, act, start, complete, "A1", "D", "A1", "D", row);
    }

    @SafeVarargs
    private static List<EventRow> all(List<EventRow>... parts) {
        List<EventRow> l = new ArrayList<>();
        for (List<EventRow> p : parts) l.addAll(p);
        return l;
    }

    private static RawWorkbook one(String status, String opened, List<EventRow> events) {
        return wb("w", List.of(cs("C1", status, opened, 2)), events);
    }

    private static TimingResult run(RawWorkbook w) {
        return TimingAnalyzer.analyze(w.sourceName(), CaseBuilder.build(w));
    }

    private static TimingResult run(RawWorkbook w, TimingAnalyzer.Options o) {
        return TimingAnalyzer.analyze(w.sourceName(), CaseBuilder.build(w), o);
    }

    private static CaseTiming ct(TimingResult r, String id) {
        return r.cases().stream().filter(c -> id.equals(c.caseId())).findFirst().orElseThrow();
    }

    private static String stat(WaitStats s) {
        return s.groupKind() + "|" + s.group() + "|" + s.kind() + "|" + s.n() + "|" + s.mean() + "|" + s.median()
                + "|" + s.p90() + "|" + s.min() + "|" + s.max() + "|" + s.negativeExcluded();
    }

    private static List<String> stats(TimingResult r) {
        return r.stats().stream().map(TimingBehaviorPinTest::stat).toList();
    }

    private static SourceRef ev(int row) {
        return new SourceRef("Event_Log", row);
    }

    // ---------------------------------------------------------------- statistics groups and order

    /**
     * One completed case, opened 09:00. Start events carry the group keys; Complete events carry other values that must
     * NOT be used. Waits: step1 "b" 10:00 = 60 (first); step2 "A" 10:30 after 10:10 = 20; step3 "a" 11:00 after 10:40 = 20.
     * Order: FILE, ACTIVITY, DEPARTMENT, ACTOR blocks; groups by natural string order (uppercase before lowercase);
     * FIRST_WAIT before LATER_WAIT inside a group.
     */
    @Test
    void statsHaveFourGroupBlocksKeyedByStartEventInNaturalOrder() {
        var e = all(step("C1", 1, "b", "10:00", "10:10", "a2", "Z", "X9", "XD", 3),
                step("C1", 2, "A", "10:30", "10:40", "a1", "Y", "X9", "XD", 5),
                step("C1", 3, "a", "11:00", "11:05", "a1", "Z", "X9", "XD", 7));
        var r = run(one("Completed", "09:00", e));
        assertEquals(List.of(
                "FILE||FIRST_WAIT|1|60.0|60.0|60|60|60|0",
                "FILE||LATER_WAIT|2|20.0|20.0|20|20|20|0",
                "ACTIVITY|A|LATER_WAIT|1|20.0|20.0|20|20|20|0",
                "ACTIVITY|a|LATER_WAIT|1|20.0|20.0|20|20|20|0",
                "ACTIVITY|b|FIRST_WAIT|1|60.0|60.0|60|60|60|0",
                "DEPARTMENT|Y|LATER_WAIT|1|20.0|20.0|20|20|20|0",
                "DEPARTMENT|Z|FIRST_WAIT|1|60.0|60.0|60|60|60|0",
                "DEPARTMENT|Z|LATER_WAIT|1|20.0|20.0|20|20|20|0",
                "ACTOR|a1|LATER_WAIT|2|20.0|20.0|20|20|20|0",
                "ACTOR|a2|FIRST_WAIT|1|60.0|60.0|60|60|60|0"), stats(r));
    }

    /** Null or blank department / actor on the Start event drop out of those groups; the FILE group and ACTIVITY stay. */
    @Test
    void nullOrBlankDepartmentAndActorAreNotGroupsButFileAndActivityStillCount() {
        var e = step("C1", 1, "A", "10:00", "10:10", "  ", null, "A1", "D", 3);
        var r = run(one("Completed", "09:00", e));
        assertEquals(List.of(
                "FILE||FIRST_WAIT|1|60.0|60.0|60|60|60|0",
                "ACTIVITY|A|FIRST_WAIT|1|60.0|60.0|60|60|60|0"), stats(r));
    }

    /** Several cases feed one group: values pooled per group, first and later kept apart. Hand computed. */
    @Test
    void groupsPoolWaitsFromSeveralCasesAndKeepFirstAndLaterApart() {
        // C1 opened 09:00: P by x/Dep1 start 09:30 (first 30), complete 09:40; Q by y/Dep2 start 10:00 (20 after 09:40)
        // C2 opened 09:00: P by x/Dep1 start 09:50 (first 50), complete 10:00; Q by x/Dep2 start 10:40 (40 after 10:00)
        var cases = List.of(cs("C1", "Completed", "09:00", 2), cs("C2", "Completed", "09:00", 3));
        var e = all(step("C1", 1, "P", "09:30", "09:40", "x", "Dep1", "x", "Dep1", 10),
                step("C1", 2, "Q", "10:00", "10:10", "y", "Dep2", "y", "Dep2", 12),
                step("C2", 1, "P", "09:50", "10:00", "x", "Dep1", "x", "Dep1", 20),
                step("C2", 2, "Q", "10:40", "10:50", "x", "Dep2", "x", "Dep2", 22));
        var r = run(wb("w", cases, e));
        assertEquals(List.of(
                "FILE||FIRST_WAIT|2|40.0|40.0|50|30|50|0",
                "FILE||LATER_WAIT|2|30.0|30.0|40|20|40|0",
                "ACTIVITY|P|FIRST_WAIT|2|40.0|40.0|50|30|50|0",
                "ACTIVITY|Q|LATER_WAIT|2|30.0|30.0|40|20|40|0",
                "DEPARTMENT|Dep1|FIRST_WAIT|2|40.0|40.0|50|30|50|0",
                "DEPARTMENT|Dep2|LATER_WAIT|2|30.0|30.0|40|20|40|0",
                "ACTOR|x|FIRST_WAIT|2|40.0|40.0|50|30|50|0",
                "ACTOR|x|LATER_WAIT|1|40.0|40.0|40|40|40|0",
                "ACTOR|y|LATER_WAIT|1|20.0|20.0|20|20|20|0"), stats(r));
    }

    // ---------------------------------------------------------------- nearest rank, median, mean

    /**
     * For n = 1..30 first waits 1..n minutes (case order shuffled, seeded). Expected by integer formulas that do not
     * touch the code: mean = median = (n+1)/2.0, p90 = nearest rank ceil(9n/10) = (9n+9)/10 (value k at rank k),
     * min 1, max n.
     */
    @Test
    void nearestRankP90MedianAndMeanForOneToThirtyWaits() {
        for (int n = 1; n <= 30; n++) {
            List<Integer> ks = new ArrayList<>();
            for (int k = 1; k <= n; k++) ks.add(k);
            Collections.shuffle(ks, new Random(n));
            List<CaseRow> cases = new ArrayList<>();
            List<EventRow> events = new ArrayList<>();
            int idx = 0;
            for (int k : ks) {
                String id = "C" + k;
                cases.add(cs(id, "Completed", "09:00", 2 + idx));
                String start = LocalDateTime.of(2026, 8, 3, 9, 0).plusMinutes(k).toLocalTime().toString();
                String done = LocalDateTime.of(2026, 8, 3, 9, 0).plusMinutes(k + 1).toLocalTime().toString();
                events.addAll(step(id, 1, "A", start, done, 1000 + 2 * idx));
                idx++;
            }
            var r = run(wb("w", cases, events));
            double mid = (n + 1) / 2.0;
            String expected = "FILE||FIRST_WAIT|" + n + "|" + mid + "|" + mid + "|" + ((9 * n + 9) / 10) + "|1|" + n + "|0";
            assertEquals(expected, stat(r.stats().get(0)), "n=" + n);
            assertEquals(expected.replace("FILE||", "ACTIVITY|A|"), stat(r.stats().get(1)), "n=" + n + " activity group");
            assertEquals(expected.replace("FILE||", "DEPARTMENT|D|"), stat(r.stats().get(2)), "n=" + n + " department group");
            assertEquals(expected.replace("FILE||", "ACTOR|A1|"), stat(r.stats().get(3)), "n=" + n + " actor group");
            assertEquals(4, r.stats().size(), "n=" + n + ": only first waits exist");
            assertEquals(n, r.statsCaseCount());
        }
    }

    // ---------------------------------------------------------------- negative waits

    /**
     * Opened 09:00. s1 10:00-10:30, s2 10:20-10:40 (wait -10, overlap), s3 11:00-11:10 (wait 11:00 - 10:40 = 20).
     * Negative stays in waits, in both totals (all 60-10+20 = 70, later -10+20 = 10) and flagged, never clamped.
     * Longest picks by seconds: incl first = 60 (first), excl first = 20 (s3). Stats leave the negative out and count it.
     * Elapsed: last complete 11:10 -> 130 from opened_at, 70 from first Start.
     */
    @Test
    void negativeWaitStaysInWaitsAndTotalsButNotInStats() {
        var e = all(step("C1", 1, "A", "10:00", "10:30", 3), step("C1", 2, "B", "10:20", "10:40", 5),
                step("C1", 3, "C", "11:00", "11:10", 7));
        var r = run(one("Completed", "09:00", e));
        var t = ct(r, "C1");
        assertEquals(List.of(60L, -10L, 20L), t.waits().stream().map(Wait::minutes).toList());
        assertEquals(Set.of(), t.waits().get(0).flags());
        assertEquals(Set.of(WaitFlag.NEGATIVE), t.waits().get(1).flags());
        assertEquals(-600L, t.waits().get(1).seconds());
        assertEquals(70L, t.totalWaitAllMinutes());
        assertEquals(10L, t.totalWaitLaterOnlyMinutes());
        assertEquals(60L, t.longestWaitIncludingFirst().minutes());
        assertEquals(3, t.longestWaitExcludingFirst().stepInstance());
        assertEquals(130L, t.elapsedOpenedToLastComplete());
        assertEquals(70L, t.elapsedFirstStartToLastComplete());
        assertEquals(List.of(
                "FILE||FIRST_WAIT|1|60.0|60.0|60|60|60|0",
                "FILE||LATER_WAIT|1|20.0|20.0|20|20|20|1",
                "ACTIVITY|A|FIRST_WAIT|1|60.0|60.0|60|60|60|0",
                "ACTIVITY|B|LATER_WAIT|0|0.0|0.0|0|0|0|1",
                "ACTIVITY|C|LATER_WAIT|1|20.0|20.0|20|20|20|0",
                "DEPARTMENT|D|FIRST_WAIT|1|60.0|60.0|60|60|60|0",
                "DEPARTMENT|D|LATER_WAIT|1|20.0|20.0|20|20|20|1",
                "ACTOR|A1|FIRST_WAIT|1|60.0|60.0|60|60|60|0",
                "ACTOR|A1|LATER_WAIT|1|20.0|20.0|20|20|20|1"), stats(r));
    }

    /**
     * Opened 08:00. s1 08:30-09:30 (first 30), s2 09:00-09:10 (later -30), s3 09:05-09:06 (09:05 - 09:10 = -5).
     * Both later waits are negative, so the "longest" later wait is the least negative one (-5, step 3).
     * Later stats: n = 0 with zero numbers and negativeExcluded 2.
     */
    @Test
    void whenAllLaterWaitsAreNegativeTheLongestIsTheLeastNegativeAndStatsAreZeroed() {
        var e = all(step("C1", 1, "A", "08:30", "09:30", 3), step("C1", 2, "B", "09:00", "09:10", 5),
                step("C1", 3, "C", "09:05", "09:06", 7));
        var r = run(one("Completed", "08:00", e));
        var t = ct(r, "C1");
        assertEquals(-35L, t.totalWaitLaterOnlyMinutes());
        assertEquals(-5L, t.totalWaitAllMinutes());
        assertEquals(3, t.longestWaitExcludingFirst().stepInstance());
        assertEquals(-5L, t.longestWaitExcludingFirst().minutes());
        assertEquals(1, t.longestWaitIncludingFirst().stepInstance(), "first wait of 30 beats both negatives");
        assertEquals("FILE||LATER_WAIT|0|0.0|0.0|0|0|0|2", stats(r).get(1));
        assertEquals(2, r.findings().size());
    }

    /**
     * Seconds are exact, minutes truncate toward zero and totals add the TRUNCATED minutes.
     * Opened 09:00:00. s1 start 09:01:30 (90 s = 1 min) done 09:02:00; s2 start 09:03:59 (119 s = 1 min) done 09:05:00;
     * s3 start 09:06:30 (90 s = 1 min) done 09:07:10. Total all = 3, later = 2 (not 5 min of seconds).
     * Longest is chosen by SECONDS: s2 (119 s) although every wait is 1 minute. Elapsed: 430 s -> 7, 340 s -> 5.
     */
    @Test
    void subMinuteWaitsTruncateTotalsAddTruncatedMinutesAndLongestUsesSeconds() {
        var e = all(step("C1", 1, "A", "09:01:30", "09:02:00", 3), step("C1", 2, "B", "09:03:59", "09:05:00", 5),
                step("C1", 3, "C", "09:06:30", "09:07:10", 7));
        var t = ct(run(one("Completed", "09:00:00", e)), "C1");
        assertEquals(List.of(90L, 119L, 90L), t.waits().stream().map(Wait::seconds).toList());
        assertEquals(List.of(1L, 1L, 1L), t.waits().stream().map(Wait::minutes).toList());
        assertEquals(3L, t.totalWaitAllMinutes());
        assertEquals(2L, t.totalWaitLaterOnlyMinutes());
        assertEquals(2, t.longestWaitIncludingFirst().stepInstance());
        assertEquals(2, t.longestWaitExcludingFirst().stepInstance());
        assertEquals(7L, t.elapsedOpenedToLastComplete());
        assertEquals(5L, t.elapsedFirstStartToLastComplete());
    }

    /** Start 119 s before opened_at: seconds -119, minutes -1 (toward zero), NEGATIVE; elapsed -60 s = -1, 59 s = 0. */
    @Test
    void negativeSubMinuteWaitTruncatesTowardZero() {
        var e = step("C1", 1, "A", "08:58:01", "08:59:00", 3);
        var r = run(one("Completed", "09:00:00", e));
        var t = ct(r, "C1");
        var w = t.firstWait();
        assertEquals(-119L, w.seconds());
        assertEquals(-1L, w.minutes());
        assertEquals(Set.of(WaitFlag.NEGATIVE), w.flags());
        assertEquals(-1L, t.totalWaitAllMinutes());
        assertEquals(-1L, t.elapsedOpenedToLastComplete());
        assertEquals(0L, t.elapsedFirstStartToLastComplete());
        assertNull(t.longestWaitExcludingFirst());
        assertEquals("FILE||FIRST_WAIT|0|0.0|0.0|0|0|0|1", stats(r).get(0));
    }

    /** Elapsed uses the latest Complete of any step, not the last step in order. s2 finishes before s1. */
    @Test
    void elapsedUsesTheLatestCompleteNotTheLastStep() {
        var e = all(step("C1", 1, "A", "10:00", "12:00", 3), step("C1", 2, "B", "10:30", "11:00", 5));
        var t = ct(run(one("Completed", "09:00", e)), "C1");
        assertEquals(180L, t.elapsedOpenedToLastComplete());
        assertEquals(120L, t.elapsedFirstStartToLastComplete());
        assertEquals(-90L, t.waits().get(1).minutes());
    }

    // ---------------------------------------------------------------- zero waits

    @Test
    void zeroWaitIsFlaggedZeroOnlyCountedInStatsAndRaisesNoFinding() {
        var e = step("C1", 1, "A", "09:00", "09:10", 3);
        var r = run(one("Completed", "09:00", e));
        assertEquals(Set.of(WaitFlag.ZERO), ct(r, "C1").firstWait().flags());
        assertEquals("FILE||FIRST_WAIT|1|0.0|0.0|0|0|0|0", stats(r).get(0));
        assertTrue(r.findings().isEmpty());
    }

    // ---------------------------------------------------------------- ties and ordering of steps

    /**
     * Ties for the longest wait keep the EARLIER wait (Stream.max with maxBy keeps the first of equal elements; this is
     * the JDK rule, so the claim is from source, not from a run). C1: later waits 20, 20, 10 -> step 2 (not 3);
     * first wait 60 wins including first. C2: first 30 and later 30 tie -> step 1 including first, step 2 excluding it.
     */
    @Test
    void longestWaitTiesKeepTheEarlierWait() {
        var c1 = all(step("C1", 1, "A", "10:00", "10:10", 3), step("C1", 2, "B", "10:30", "10:40", 5),
                step("C1", 3, "C", "11:00", "11:10", 7), step("C1", 4, "D", "11:20", "11:25", 9));
        var c2 = all(step("C2", 1, "A", "09:30", "09:40", 13), step("C2", 2, "B", "10:10", "10:20", 15));
        var r = run(wb("w", List.of(cs("C1", "Completed", "09:00", 2), cs("C2", "Completed", "09:00", 3)), all(c1, c2)));
        assertEquals(2, ct(r, "C1").longestWaitExcludingFirst().stepInstance());
        assertEquals(1, ct(r, "C1").longestWaitIncludingFirst().stepInstance());
        assertEquals(1, ct(r, "C2").longestWaitIncludingFirst().stepInstance());
        assertEquals(2, ct(r, "C2").longestWaitExcludingFirst().stepInstance());
    }

    /**
     * Step order is by Start time, then step_instance, and the wait basis follows that order.
     * C1: instances 1 and 2 both start 10:00 -> instance 1 first; instance 2's wait = 10:00 - 10:30 = -30.
     * C2: instance 2 starts 10:00, instance 1 starts 10:30 -> order 2, 1; the FIRST wait belongs to instance 2 and
     * instance 1's later wait is measured from instance 2's Complete (10:10) = 20.
     */
    @Test
    void stepsAreOrderedByStartThenInstanceAndWaitsFollowThatOrder() {
        var c1 = all(step("C1", 1, "A", "10:00", "10:30", 3), step("C1", 2, "B", "10:00", "10:10", 5));
        var c2 = all(step("C2", 2, "B", "10:00", "10:10", 13), step("C2", 1, "A", "10:30", "10:40", 15));
        var r = run(wb("w", List.of(cs("C1", "Completed", "09:00", 2), cs("C2", "Completed", "09:00", 3)), all(c1, c2)));
        var a = ct(r, "C1");
        assertEquals(List.of(1, 2), a.waits().stream().map(Wait::stepInstance).toList());
        assertEquals(-30L, a.waits().get(1).minutes());
        var b = ct(r, "C2");
        assertEquals(List.of(2, 1), b.waits().stream().map(Wait::stepInstance).toList());
        assertTrue(b.waits().get(0).firstWait());
        assertEquals(60L, b.firstWait().minutes());
        assertFalse(b.waits().get(1).firstWait());
        assertEquals(T("10:10"), b.waits().get(1).from());
        assertEquals(20L, b.waits().get(1).minutes());
    }

    // ---------------------------------------------------------------- missing Start / Complete, exclusions, refs

    /**
     * (a) C1: first step has only a Complete (10:30). No Start -> excluded STEP_MISSING_START (refs = its Complete row 4)
     * and the "first" flag is cleared, so there is NO first wait. Step 2 (start 11:00) is then a LATER wait measured
     * from step 1's Complete (30 min, PREV_COMPLETE). Elapsed: 11:10 - 09:00 = 130; first Start is 11:00 -> 10.
     * (b) C2: step 2 has only a Complete (10:50); step 3 starts 11:00 -> its wait is from step 2's Complete = 10, not
     * from step 1's Complete. Pinned as current behaviour; flagged as questionable in an earlier report.
     */
    @Test
    void stepWithoutStartExcludesItselfClearsTheFirstWaitAndNextWaitUsesItsComplete() {
        var c1 = all(step("C1", 1, "A", null, "10:30", 3), step("C1", 2, "B", "11:00", "11:10", 5));
        var c2 = all(step("C2", 1, "A", "10:00", "10:30", 13), step("C2", 2, "B", null, "10:50", 15),
                step("C2", 3, "C", "11:00", "11:10", 17));
        var r = run(wb("w", List.of(cs("C1", "Completed", "09:00", 2), cs("C2", "Completed", "09:00", 3)), all(c1, c2)));
        var a = ct(r, "C1");
        assertNull(a.firstWait());
        assertEquals(1, a.waits().size());
        assertEquals(WaitFromKind.PREV_COMPLETE, a.waits().get(0).fromKind());
        assertFalse(a.waits().get(0).firstWait());
        assertEquals(30L, a.waits().get(0).minutes());
        assertEquals(30L, a.totalWaitAllMinutes());
        assertEquals(30L, a.totalWaitLaterOnlyMinutes());
        assertEquals(2, a.longestWaitIncludingFirst().stepInstance());
        assertEquals(2, a.longestWaitExcludingFirst().stepInstance());
        assertEquals(1, a.excluded().size());
        assertEquals(ExclusionReason.STEP_MISSING_START, a.excluded().get(0).reason());
        assertEquals(1, a.excluded().get(0).stepInstance());
        assertEquals(List.of(ev(4)), a.excluded().get(0).refs());
        assertEquals(130L, a.elapsedOpenedToLastComplete());
        assertEquals(10L, a.elapsedFirstStartToLastComplete());

        var b = ct(r, "C2");
        assertEquals(List.of(1, 3), b.waits().stream().map(Wait::stepInstance).toList());
        assertEquals(List.of(60L, 10L), b.waits().stream().map(Wait::minutes).toList());
        assertEquals(List.of(ev(16)), b.excluded().get(0).refs());
        assertEquals(2, r.excludedWaitCount());
    }

    /**
     * s1 has a Start but no Complete. Its own wait (first, 60) exists. s2's wait is excluded PREVIOUS_MISSING_COMPLETE
     * with refs = only s2's Start row (nothing borrowed). Elapsed still use the other step's Complete (10:40): 100 and 40.
     */
    @Test
    void previousStepWithoutCompleteExcludesNextWaitWithOnlyItsOwnStartAsEvidence() {
        var e = all(step("C1", 1, "A", "10:00", null, 3), step("C1", 2, "B", "10:30", "10:40", 5));
        var t = ct(run(one("Completed", "09:00", e)), "C1");
        assertEquals(1, t.waits().size());
        assertEquals(60L, t.firstWait().minutes());
        assertEquals(1, t.excluded().size());
        assertEquals(ExclusionReason.PREVIOUS_MISSING_COMPLETE, t.excluded().get(0).reason());
        assertEquals(2, t.excluded().get(0).stepInstance());
        assertEquals(List.of(ev(5)), t.excluded().get(0).refs());
        assertEquals(100L, t.elapsedOpenedToLastComplete());
        assertEquals(40L, t.elapsedFirstStartToLastComplete());
    }

    /** No Complete anywhere: both elapsed variants are null (not 0); the first wait still exists. */
    @Test
    void caseWithNoCompleteHasNullElapsedVariants() {
        var t = ct(run(one("In progress", "09:00", step("C1", 1, "A", "10:00", null, 3))), "C1");
        assertNull(t.elapsedOpenedToLastComplete());
        assertNull(t.elapsedFirstStartToLastComplete());
        assertEquals(60L, t.totalWaitAllMinutes());
        assertNull(t.longestWaitExcludingFirst());
        assertFalse(t.completedCase());
    }

    /**
     * Events of case X9 have no Cases row. Its first wait is excluded NO_CASE_ROW (refs = its Start only), statusText is
     * null, it is not completed, elapsed from opened_at is null while first Start -> Complete (10:10 - 10:00 = 10) is
     * computed. Cases-sheet cases come first, unknown cases after. It is out of the stats by default; with
     * includeOpenCases it counts in statsCaseCount (2) although it has no waits.
     */
    @Test
    void caseWithoutCasesRowIsTimedAsNotCompletedAndExcludesItsFirstWait() {
        var e = all(step("C1", 1, "A", "10:00", "10:10", 3), step("X9", 1, "A", "10:00", "10:10", 13));
        var w = wb("w", List.of(cs("C1", "Completed", "09:00", 2)), e);
        var r = run(w);
        assertEquals(List.of("C1", "X9"), r.cases().stream().map(CaseTiming::caseId).toList());
        var x = ct(r, "X9");
        assertNull(x.statusText());
        assertFalse(x.completedCase());
        assertTrue(x.waits().isEmpty());
        assertNull(x.firstWait());
        assertEquals(1, x.excluded().size());
        assertEquals(ExclusionReason.NO_CASE_ROW, x.excluded().get(0).reason());
        assertEquals(List.of(ev(13)), x.excluded().get(0).refs());
        assertNull(x.elapsedOpenedToLastComplete());
        assertEquals(10L, x.elapsedFirstStartToLastComplete());
        assertEquals(0L, x.totalWaitAllMinutes());
        assertEquals(1, r.statsCaseCount());
        assertEquals(2, run(w, new TimingAnalyzer.Options(true, null, null)).statsCaseCount());
    }

    /**
     * Case row without opened_at: first wait excluded NO_OPENED_AT with refs = the first Start only (the Cases row is
     * not cited), later waits still computed (s2 10:30 after 10:10 = 20), elapsed from opened_at null, from first
     * Start 10:40 - 10:00 = 40. Stats have a LATER row only.
     */
    @Test
    void missingOpenedAtExcludesOnlyTheFirstWait() {
        var e = all(step("C1", 1, "A", "10:00", "10:10", 3), step("C1", 2, "B", "10:30", "10:40", 5));
        var r = run(one("Completed", null, e));
        var t = ct(r, "C1");
        assertEquals(ExclusionReason.NO_OPENED_AT, t.excluded().get(0).reason());
        assertEquals(List.of(ev(3)), t.excluded().get(0).refs());
        assertNull(t.firstWait());
        assertEquals(List.of(20L), t.waits().stream().map(Wait::minutes).toList());
        assertNull(t.elapsedOpenedToLastComplete());
        assertEquals(40L, t.elapsedFirstStartToLastComplete());
        assertEquals(List.of("FILE||LATER_WAIT|1|20.0|20.0|20|20|20|0", "ACTIVITY|B|LATER_WAIT|1|20.0|20.0|20|20|20|0",
                "DEPARTMENT|D|LATER_WAIT|1|20.0|20.0|20|20|20|0", "ACTOR|A1|LATER_WAIT|1|20.0|20.0|20|20|20|0"), stats(r));
    }

    /** A case row with no events at all: empty timing, nulls and zeros; a completed one still counts in statsCaseCount. */
    @Test
    void caseWithNoStepsIsTimedAsEmptyAndStillCountsInStatsCaseCount() {
        var r = run(wb("w", List.of(cs("C9", "Completed", "09:00", 2)), new ArrayList<>()));
        var t = ct(r, "C9");
        assertTrue(t.waits().isEmpty());
        assertTrue(t.excluded().isEmpty());
        assertNull(t.firstWait());
        assertNull(t.elapsedOpenedToLastComplete());
        assertNull(t.elapsedFirstStartToLastComplete());
        assertEquals(0L, t.totalWaitAllMinutes());
        assertEquals(0L, t.totalWaitLaterOnlyMinutes());
        assertNull(t.longestWaitIncludingFirst());
        assertNull(t.longestWaitExcludingFirst());
        assertEquals(1, r.statsCaseCount());
        assertTrue(r.stats().isEmpty());
        assertTrue(r.findings().isEmpty());
    }

    // ---------------------------------------------------------------- source evidence on waits

    /** First wait cites [Cases row, its Start]; later wait cites [previous step's Complete, its Start]. */
    @Test
    void waitRefsPointAtTheExactSourceRows() {
        var e = all(step("C1", 1, "A", "10:00", "10:10", 3), step("C1", 2, "B", "10:30", "10:40", 5));
        var t = ct(run(one("Completed", "09:00", e)), "C1");
        assertEquals(List.of(new SourceRef("Cases", 2), ev(3)), t.waits().get(0).refs());
        assertEquals(List.of(ev(4), ev(5)), t.waits().get(1).refs());
        assertEquals(T("09:00"), t.waits().get(0).from());
        assertEquals(T("10:00"), t.waits().get(0).to());
        assertEquals("A", t.waits().get(0).activity());
        assertEquals("C1", t.waits().get(0).caseId());
    }

    // ---------------------------------------------------------------- status handling and open cases

    /**
     * Status is read trimmed, case-insensitive, inner spaces collapsed; statusText keeps the raw cell. C1 "COMPLETED"
     * and C2 " completed " are completed; C3 "In  Progress" and C4 "done" are not. Default stats cover 2 cases.
     */
    @Test
    void statusReadingAndDefaultPopulation() {
        List<CaseRow> cases = List.of(cs("C1", "COMPLETED", "09:00", 2), cs("C2", " completed ", "09:00", 3),
                cs("C3", "In  Progress", "09:00", 4), cs("C4", "done", "09:00", 5));
        var e = all(step("C1", 1, "A", "10:00", "10:10", 10), step("C2", 1, "A", "10:00", "10:10", 12),
                step("C3", 1, "A", "10:00", "10:10", 14), step("C4", 1, "A", "10:00", "10:10", 16));
        var r = run(wb("w", cases, e));
        assertEquals(List.of(true, true, false, false), r.cases().stream().map(CaseTiming::completedCase).toList());
        assertEquals(" completed ", ct(r, "C2").statusText());
        assertEquals("done", ct(r, "C4").statusText());
        assertEquals(2, r.statsCaseCount());
        assertFalse(r.includedOpenCases());
        assertEquals("FILE||FIRST_WAIT|2|60.0|60.0|60|60|60|0", stats(r).get(0));
        assertEquals(1, ct(r, "C3").waits().size(), "open cases keep their labelled waits");
    }

    /**
     * includeOpenCases: C1 completed first wait 60, C2 "In progress" first wait 30, C3 "Paused" (unrecognised) 90.
     * Default: n=1. With the option: values [30,60,90]: mean 60, median 60, p90 rank ceil(2.7)=3 -> 90.
     * Also with two values [30,60]: even median 45, p90 rank 2 -> 60.
     */
    @Test
    void includeOpenCasesOptionPutsOpenAndUnrecognisedCasesIntoTheStatistics() {
        List<CaseRow> cases = List.of(cs("C1", "Completed", "09:00", 2), cs("C2", "In progress", "09:00", 3),
                cs("C3", "Paused", "09:00", 4));
        var e = all(step("C1", 1, "A", "10:00", "10:10", 10), step("C2", 1, "A", "09:30", "09:40", 12),
                step("C3", 1, "A", "10:30", "10:40", 14));
        var w = wb("w", cases, e);
        var def = run(w);
        assertEquals(1, def.statsCaseCount());
        assertEquals("FILE||FIRST_WAIT|1|60.0|60.0|60|60|60|0", stats(def).get(0));
        var open = run(w, new TimingAnalyzer.Options(true, null, null));
        assertTrue(open.includedOpenCases());
        assertEquals(3, open.statsCaseCount());
        assertEquals("FILE||FIRST_WAIT|3|60.0|60.0|90|30|90|0", stats(open).get(0));
        var two = run(wb("w", cases.subList(0, 2), e.subList(0, 4)), new TimingAnalyzer.Options(true, null, null));
        assertEquals("FILE||FIRST_WAIT|2|45.0|45.0|60|30|60|0", stats(two).get(0));
    }

    // ---------------------------------------------------------------- findings: kinds, ids, order, evidence

    private static RawWorkbook findingsFixture() {
        List<CaseRow> cases = List.of(cs("C1", "Completed", "08:00", 2), cs("C2", "In progress", "08:00", 3),
                cs("C3", "Completed", "08:00", 4), cs("C4", "Completed", "08:00", 5), cs("C5", "Completed", "10:00", 6));
        var e = all(
                // C1: s2 starts 09:00, before s1 completes 09:30 -> -30 NEGATIVE (later)
                step("C1", 1, "A", "08:30", "09:30", 100), step("C1", 2, "B", "09:00", "09:10", 102),
                // C2 (open): s1 has no Start -> excluded; s2 wait from s1 Complete 08:30 = 30
                step("C2", 1, "M", null, "08:30", 110), step("C2", 2, "N", "09:00", "09:10", 112),
                // C3: like C1
                step("C3", 1, "A", "08:30", "09:30", 120), step("C3", 2, "B", "09:00", "09:10", 122),
                // C4: s2 negative (-30) and s3 has no Start (sorts at its Complete 09:20)
                step("C4", 1, "A", "08:30", "09:30", 130), step("C4", 2, "B", "09:00", "09:10", 132),
                step("C4", 3, "Z", null, "09:20", 134),
                // C5: first wait negative (start 09:30 before opened 10:00)
                step("C5", 1, "A", "09:30", "09:40", 140));
        return wb("w", cases, e);
    }

    /**
     * Finding order: cases in order; inside a case the exclusions first, then the per-wait findings in step order;
     * counters are per kind across the whole run, 5 digits: TIMING:KIND:00001. Excluded findings come from every case
     * (also open ones); negative findings too (an open case's negatives are not in stats but are still reported).
     */
    @Test
    void findingKindsIdsAndOrderAcrossCases() {
        var r = run(findingsFixture());
        assertEquals(List.of(
                "TIMING:NEGATIVE_WAIT:00001|C1",
                "TIMING:UNPAIRED_STEP_EXCLUDED:00001|C2",
                "TIMING:NEGATIVE_WAIT:00002|C3",
                "TIMING:UNPAIRED_STEP_EXCLUDED:00002|C4",
                "TIMING:NEGATIVE_WAIT:00003|C4",
                "TIMING:NEGATIVE_WAIT:00004|C5"),
                r.findings().stream().map(f -> f.findingId() + "|" + f.caseId()).toList());
        assertEquals(2, r.excludedWaitCount());
        assertEquals(List.of(TimingKinds.NEGATIVE_WAIT, TimingKinds.UNPAIRED_STEP_EXCLUDED, TimingKinds.NEGATIVE_WAIT,
                TimingKinds.UNPAIRED_STEP_EXCLUDED, TimingKinds.NEGATIVE_WAIT, TimingKinds.NEGATIVE_WAIT),
                r.findings().stream().map(Finding::kind).toList());
        assertTrue(r.findings().stream().allMatch(f -> f.stage().equals("TIMING") && f.verdict() == Verdict.INFO));
        assertEquals(r.findings().size(), r.findings().stream().map(Finding::findingId).distinct().count());
    }

    /** NEGATIVE_WAIT finding of C1 step 2: activity, wait variant label, refs = the wait's refs, evidence cites them. */
    @Test
    void negativeWaitFindingCarriesActivityVariantRefsAndEvidence() {
        var r = run(findingsFixture());
        Finding f = r.findings().get(0);
        assertEquals("B", f.activity());
        assertEquals("LATER", f.labels().get("waitVariant"));
        assertEquals(List.of(ev(101), ev(102)), f.refs());
        assertEquals(2, f.evidence().size());
        assertTrue(f.evidence().get(0).value().contains("-30 min"), f.evidence().get(0).value());
        assertEquals(f.refs(), f.evidence().get(0).refs());
        assertFalse(f.unknowns().isEmpty());
        Finding first = r.findings().get(5); // C5 negative FIRST wait: Start 09:30 before opened 10:00
        assertEquals("FIRST", first.labels().get("waitVariant"));
        assertEquals("C5", first.caseId());
        assertEquals(List.of(new SourceRef("Cases", 6), ev(140)), first.refs());
        assertTrue(first.evidence().get(0).value().contains("-30 min"), first.evidence().get(0).value());
    }

    /** UNPAIRED_STEP_EXCLUDED of C2: activity of the excluded step, refs = its Complete row, reason in the evidence. */
    @Test
    void excludedStepFindingCarriesActivityRefsAndReason() {
        var r = run(findingsFixture());
        Finding f = r.findings().get(1);
        assertEquals(TimingKinds.UNPAIRED_STEP_EXCLUDED, f.kind());
        assertEquals("M", f.activity());
        assertEquals(List.of(ev(111)), f.refs());
        assertTrue(f.evidence().get(0).value().contains("STEP_MISSING_START"), f.evidence().get(0).value());
        assertEquals(f.refs(), f.evidence().get(0).refs());
        assertFalse(f.unknowns().isEmpty());
        assertEquals("N", ct(r, "C2").waits().get(0).activity());
        assertEquals(30L, ct(r, "C2").waits().get(0).minutes());
    }

    /**
     * LONG_WAIT is off by default and, when set, uses a strict greater-than on TRUNCATED minutes, never on a negative
     * wait. Numbers are in the fixture comments. Opened 09:00.
     */
    @Test
    void longWaitThresholdIsStrictAndBasisTextIsPinned() {
        // s1 09:30-09:40: first 30. s2 10:11-10:20: later 31. s3 10:30-11:00: later 10 (10:30-10:20).
        // s4 10:50-11:05: 10:50 - 11:00 = -10 (negative, never LONG_WAIT).
        var e = all(step("C1", 1, "A", "09:30", "09:40", 3), step("C1", 2, "B", "10:11", "10:20", 5),
                step("C1", 3, "C", "10:30", "11:00", 7), step("C1", 4, "D", "10:50", "11:05", 9));
        var w = one("Completed", "09:00", e);
        assertEquals(List.of(TimingKinds.NEGATIVE_WAIT),
                run(w).findings().stream().map(Finding::kind).toList(), "no LONG_WAIT without a threshold");

        var r30 = run(w, new TimingAnalyzer.Options(false, 30L, "Policy X"));
        assertEquals(List.of("TIMING:LONG_WAIT:00001", "TIMING:NEGATIVE_WAIT:00001"),
                r30.findings().stream().map(Finding::findingId).toList());
        Finding lw = r30.findings().get(0);
        assertEquals(TimingKinds.LONG_WAIT, lw.kind());
        assertEquals(Verdict.INVESTIGATE, lw.verdict());
        assertEquals("B", lw.activity());
        assertEquals("LATER", lw.labels().get("waitVariant"));
        assertEquals(List.of(ev(4), ev(5)), lw.refs());
        var basis = lw.evidence().stream().filter(x -> x.label().equals("Comparison basis")).toList();
        assertEquals(1, basis.size());
        assertEquals("Policy X (30 min)", basis.get(0).value());
        assertTrue(basis.get(0).refs().isEmpty());
        assertTrue(lw.evidence().get(0).value().contains("31 min"), lw.evidence().get(0).value());

        var r29 = run(w, new TimingAnalyzer.Options(false, 29L, null));
        assertEquals(List.of("TIMING:LONG_WAIT:00001", "TIMING:LONG_WAIT:00002", "TIMING:NEGATIVE_WAIT:00001"),
                r29.findings().stream().map(Finding::findingId).toList());
        assertEquals("FIRST", r29.findings().get(0).labels().get("waitVariant"));
        assertEquals("threshold 29 min", r29.findings().get(0).evidence().stream()
                .filter(x -> x.label().equals("Comparison basis")).findFirst().orElseThrow().value());
        assertEquals("LATER", r29.findings().get(1).labels().get("waitVariant"));
    }

    /** Threshold compares truncated minutes: a 90 s wait is 1 min and is not > 1. Threshold 0: zero waits not flagged. */
    @Test
    void longWaitUsesTruncatedMinutesAndZeroWaitsAreNeverLong() {
        var sub = one("Completed", "09:00:00", step("C1", 1, "A", "09:01:30", "09:02:00", 3));
        assertTrue(run(sub, new TimingAnalyzer.Options(false, 1L, null)).findings().isEmpty());
        assertEquals(1, run(sub, new TimingAnalyzer.Options(false, 0L, null)).findings().size());
        var zero = one("Completed", "09:00", all(step("C1", 1, "A", "09:00", "09:10", 3), step("C1", 2, "B", "09:11", "09:20", 5)));
        var r = run(zero, new TimingAnalyzer.Options(false, 0L, null));
        assertEquals(1, r.findings().size());
        assertEquals("B", r.findings().get(0).activity());
    }

    /** LONG_WAIT findings are raised for open cases too, even though open cases are out of the stats. */
    @Test
    void longWaitFindingsAreNotLimitedToCompletedCases() {
        var w = wb("w", List.of(cs("C1", "In progress", "09:00", 2)), step("C1", 1, "A", "11:00", "11:10", 3));
        var r = run(w, new TimingAnalyzer.Options(false, 60L, null));
        assertEquals(1, r.findings().size());
        assertEquals(0, r.statsCaseCount());
        assertTrue(r.stats().isEmpty());
    }

    // ---------------------------------------------------------------- determinism, immutability, API shape

    @Test
    void sameInputGivesEqualResultDefaultOptionsEqualTwoArgFormAndInputsAreNotModified() {
        var w = findingsFixture();
        BuildResult built = CaseBuilder.build(w);
        var before = CaseBuilder.build(w);
        var a = TimingAnalyzer.analyze("w", built);
        var b = TimingAnalyzer.analyze("w", built);
        assertEquals(a, b);
        assertEquals(a, TimingAnalyzer.analyze("w", built, TimingAnalyzer.Options.DEFAULT));
        assertEquals(before.cases(), built.cases(), "analysis does not change the BuildResult");
        assertEquals(new TimingAnalyzer.Options(false, null, null), TimingAnalyzer.Options.DEFAULT);
        assertEquals("w", a.sourceName());
        assertEquals("other", TimingAnalyzer.analyze("other", built).sourceName());
    }

    @Test
    void resultListsAreUnmodifiable() {
        var r = run(findingsFixture());
        assertThrows(UnsupportedOperationException.class, () -> r.cases().add(null));
        assertThrows(UnsupportedOperationException.class, () -> r.stats().clear());
        assertThrows(UnsupportedOperationException.class, () -> r.findings().add(null));
        var t = r.cases().get(0);
        assertThrows(UnsupportedOperationException.class, () -> t.waits().add(null));
        assertThrows(UnsupportedOperationException.class, () -> t.excluded().add(null));
        assertThrows(UnsupportedOperationException.class, () -> t.waits().get(0).refs().add(null));
    }

    /** Cases come out in Cases-sheet order, not sorted by id. */
    @Test
    void casesKeepTheCasesSheetOrder() {
        List<CaseRow> cases = List.of(cs("C3", "Completed", "09:00", 2), cs("C1", "Completed", "09:00", 3),
                cs("C2", "Completed", "09:00", 4));
        var e = all(step("C1", 1, "A", "10:00", "10:10", 10), step("C2", 1, "A", "10:00", "10:10", 12),
                step("C3", 1, "A", "10:00", "10:10", 14));
        assertEquals(List.of("C3", "C1", "C2"), run(wb("w", cases, e)).cases().stream().map(CaseTiming::caseId).toList());
    }

    private static List<String> names(Class<?> c) {
        return Arrays.stream(c.getRecordComponents()).map(RecordComponent::getName).toList();
    }

    /** The public contract other code (the API wrapper) binds to: record shapes, kind codes, entry points. */
    @Test
    void publicContractShapeIsStable() throws Exception {
        assertEquals(List.of("sourceName", "cases", "stats", "excludedWaitCount", "statsCaseCount", "includedOpenCases",
                "findings"), names(TimingResult.class));
        assertEquals(List.of("caseId", "statusText", "completedCase", "waits", "excluded", "firstWait",
                "elapsedOpenedToLastComplete", "elapsedFirstStartToLastComplete", "totalWaitAllMinutes",
                "totalWaitLaterOnlyMinutes", "longestWaitIncludingFirst", "longestWaitExcludingFirst"), names(CaseTiming.class));
        assertEquals(List.of("caseId", "stepInstance", "activity", "fromKind", "from", "to", "seconds", "minutes",
                "firstWait", "flags", "refs"), names(Wait.class));
        assertEquals(List.of("groupKind", "group", "kind", "n", "mean", "median", "p90", "min", "max", "negativeExcluded"),
                names(WaitStats.class));
        assertEquals(List.of("includeOpenCases", "longWaitThresholdMinutes", "longWaitBasis"), names(TimingAnalyzer.Options.class));
        var rc = CaseTiming.class.getRecordComponents();
        assertEquals(Long.class, Arrays.stream(rc).filter(c -> c.getName().equals("elapsedOpenedToLastComplete")).findFirst().orElseThrow().getType());
        assertEquals(long.class, Arrays.stream(rc).filter(c -> c.getName().equals("totalWaitAllMinutes")).findFirst().orElseThrow().getType());
        var sc = WaitStats.class.getRecordComponents();
        assertEquals(int.class, Arrays.stream(sc).filter(c -> c.getName().equals("n")).findFirst().orElseThrow().getType());
        assertEquals(double.class, Arrays.stream(sc).filter(c -> c.getName().equals("mean")).findFirst().orElseThrow().getType());
        assertEquals(long.class, Arrays.stream(sc).filter(c -> c.getName().equals("p90")).findFirst().orElseThrow().getType());
        assertEquals(List.of(WaitKind.FIRST_WAIT, WaitKind.LATER_WAIT), List.of(WaitKind.values()));
        assertEquals(List.of(WaitFlag.NEGATIVE, WaitFlag.ZERO), List.of(WaitFlag.values()));
        assertEquals(List.of(WaitFromKind.OPENED_AT, WaitFromKind.PREV_COMPLETE), List.of(WaitFromKind.values()));
        assertEquals(List.of(ExclusionReason.NO_CASE_ROW, ExclusionReason.NO_OPENED_AT, ExclusionReason.STEP_MISSING_START,
                ExclusionReason.PREVIOUS_MISSING_COMPLETE), List.of(ExclusionReason.values()));
        assertEquals("TIMING", TimingKinds.STAGE);
        assertEquals("LONG_WAIT", TimingKinds.LONG_WAIT);
        assertEquals("NEGATIVE_WAIT", TimingKinds.NEGATIVE_WAIT);
        assertEquals("UNPAIRED_STEP_EXCLUDED", TimingKinds.UNPAIRED_STEP_EXCLUDED);
        assertTrue(Modifier.isFinal(TimingAnalyzer.class.getModifiers()));
        assertTrue(Modifier.isPublic(TimingAnalyzer.class.getMethod("analyze", String.class, BuildResult.class).getModifiers()));
        assertTrue(Modifier.isStatic(TimingAnalyzer.class.getMethod("analyze", String.class, BuildResult.class, TimingAnalyzer.Options.class).getModifiers()));
    }
}
