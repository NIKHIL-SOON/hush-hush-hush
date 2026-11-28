package com.hushhush.regression;

import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.TimingAnalyzer;
import com.hushhush.engine.TimingResult;
import com.hushhush.intake.XlsxIntake;
import com.hushhush.model.CaseTiming;
import com.hushhush.model.WaitKind;
import com.hushhush.model.WaitStats;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Timing on the 4 supplied workbooks against an independent Python oracle (openpyxl on the same files; not Java output).
 * Oracle rules: steps ordered by Start time then step_instance; first wait = first Start minus Cases.opened_at;
 * later wait = Start minus the Complete of the IMMEDIATELY previous step; minutes = seconds truncated toward zero
 * (all four files are whole-minute, no negatives); elapsedOpenedToLastComplete = max Complete minus opened_at;
 * elapsedFirstStartToLastComplete = max Complete minus min Start. Longest waits by seconds.
 * Per-case values: src/test/resources/ps03-golden/timing-<file>.csv (125 rows each).
 * Population for statistics: COMPLETED cases only (P4), non-negative waits, FILE group ("" key), first and later waits separate.
 */
class AllDatasetsTimingTest {

    private record Exp(int n, double mean, double median, long p90, long min, long max) {}

    private void check(String name, int completed, Exp first, Exp later) throws Exception {
        var wb = XlsxIntake.read(Path.of("src/test/resources/ps03", name + ".xlsx")).workbook();
        TimingResult r = TimingAnalyzer.analyze(wb.sourceName(), CaseBuilder.build(wb));

        assertEquals(125, r.cases().size());
        assertEquals(completed, r.statsCaseCount(), "stats population = completed cases");
        assertFalse(r.includedOpenCases());
        assertEquals(0, r.excludedWaitCount(), "every step in the supplied data can be timed");
        assertTrue(r.findings().isEmpty(), "no negative waits, no exclusions, no LONG_WAIT by default");

        List<String> lines = Files.readAllLines(Path.of("src/test/resources/ps03-golden/timing-" + name + ".csv"));
        assertEquals(126, lines.size());
        for (String line : lines.subList(1, lines.size())) {
            String[] c = line.split(",", -1);
            CaseTiming t = r.cases().stream().filter(x -> c[0].equals(x.caseId())).findFirst().orElseThrow();
            String at = name + " " + c[0];
            assertEquals(Boolean.parseBoolean(c[1]), t.completedCase(), at + " completed");
            assertEquals(c[2].isEmpty() ? null : Long.valueOf(c[2]), t.firstWait() == null ? null : t.firstWait().minutes(), at + " first wait");
            assertEquals(Long.parseLong(c[3]), t.elapsedOpenedToLastComplete(), at + " elapsed opened->last complete");
            assertEquals(Long.parseLong(c[4]), t.elapsedFirstStartToLastComplete(), at + " elapsed first start->last complete");
            assertEquals(Long.parseLong(c[5]), t.totalWaitAllMinutes(), at + " total wait all");
            assertEquals(Long.parseLong(c[6]), t.totalWaitLaterOnlyMinutes(), at + " total wait later only");
            assertEquals(c[7].isEmpty() ? null : Long.valueOf(c[7]),
                    t.longestWaitIncludingFirst() == null ? null : t.longestWaitIncludingFirst().minutes(), at + " longest incl first");
            assertEquals(c[8].isEmpty() ? null : Long.valueOf(c[8]),
                    t.longestWaitExcludingFirst() == null ? null : t.longestWaitExcludingFirst().minutes(), at + " longest excl first");
            assertEquals(Integer.parseInt(c[9]), t.waits().size(), at + " wait count");
            assertTrue(t.excluded().isEmpty(), at + " no excluded waits");
            assertTrue(t.waits().stream().allMatch(w -> w.minutes() >= 0 && w.seconds() % 60 == 0), at + " whole-minute, non-negative");
        }

        stat(r, WaitKind.FIRST_WAIT, first, name);
        stat(r, WaitKind.LATER_WAIT, later, name);
    }

    private static void stat(TimingResult r, WaitKind k, Exp e, String name) {
        WaitStats s = r.stats().stream().filter(x -> x.groupKind().equals("FILE") && x.kind() == k)
                .findFirst().orElseThrow(() -> new AssertionError(name + " no FILE stats for " + k));
        assertEquals(e.n(), s.n(), name + " " + k + " n");
        assertEquals(e.mean(), s.mean(), 1e-6, name + " " + k + " mean");
        assertEquals(e.median(), s.median(), 1e-9, name + " " + k + " median");
        assertEquals(e.p90(), s.p90(), name + " " + k + " p90 (nearest rank)");
        assertEquals(e.min(), s.min(), name + " " + k + " min");
        assertEquals(e.max(), s.max(), name + " " + k + " max");
        assertEquals(0, s.negativeExcluded());
    }

    @Test
    void clientDelivery() throws Exception {
        check("client-delivery", 119,
                new Exp(119, 66.63865546218487, 58, 150, 5, 190),
                new Exp(861, 80.4308943089431, 58, 160, 3, 1080));
    }

    @Test
    void p2p() throws Exception {
        check("p2p", 119,
                new Exp(119, 62.21848739495798, 54, 136, 4, 186),
                new Exp(859, 84.60069848661234, 60, 166, 2, 1182));
    }

    @Test
    void it() throws Exception {
        check("it", 121,
                new Exp(121, 61.20661157024794, 59, 114, 6, 176),
                new Exp(854, 82.94847775175644, 58.0, 166, 2, 1120));
    }

    @Test
    void onboarding() throws Exception {
        check("onboarding", 119,
                new Exp(119, 64.43697478991596, 54, 134, 4, 190),
                new Exp(849, 87.83627797408717, 60, 166, 5, 1197));
    }
}
