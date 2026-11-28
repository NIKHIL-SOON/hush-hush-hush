package com.hushhush.regression;

import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.BuildResult;
import com.hushhush.engine.BuiltCase;
import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.StepInstance;
import com.hushhush.engine.TimingAnalyzer;
import com.hushhush.engine.TimingResult;
import com.hushhush.intake.XlsxIntake;
import com.hushhush.model.CaseRow;
import com.hushhush.model.CaseTiming;
import com.hushhush.model.IntakeResult;
import com.hushhush.model.Wait;
import com.hushhush.model.WaitKind;
import com.hushhush.model.WaitStats;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * One end-to-end test of the committed pipeline: XLSX intake -> CaseBuilder -> Timing, on all four supplied workbooks.
 *
 * It checks the stages against each other, not only each stage alone:
 *  - identity: every Cases row reaches Timing exactly once, same id and same status text, no invented case;
 *  - rows: every Event_Log row is placed by CaseBuilder once (identity), and every built step becomes exactly one wait;
 *  - basis: each Wait's from/to are the very timestamps of the intake EventRows of the step and of the immediately
 *    previous step (or Cases.opened_at for the first step); seconds and truncated minutes follow from them;
 *  - composition: totals, elapsed variants and longest waits are rebuilt from that Wait list;
 *  - population: stats counts equal the completed-case count read from the Cases sheet text, and the stats n equal
 *    the number of waits of completed cases in the stage output;
 *  - independent oracle: expected counts (events, steps, completed) and the per-case values in
 *    ps03-golden/timing-NAME.csv come from a separate Python/openpyxl read of the workbooks, not from Java output.
 * The wait basis rebuild above uses intake timestamps (Java), so first wait, elapsed and total waits are also tied
 * to the independent CSV. Nothing here is derived by running the code under test.
 * Each workbook is analysed in isolation: case ids repeat across files.
 */
class EndToEndPipelineTest {

    /** name, Event_Log rows, steps (all paired), completed cases. Source-derived (Python), not engine output. */
    private record Ds(String name, int events, int steps, int completed) {}

    private static final List<Ds> DATASETS = List.of(
            new Ds("client-delivery", 2006, 1003, 119),
            new Ds("p2p", 2022, 1011, 119),
            new Ds("it", 1978, 989, 121),
            new Ds("onboarding", 1990, 995, 119));

    @Test
    void intakeToCaseBuilderToTimingOnAllFourWorkbooks() throws Exception {
        Set<String> sourceNames = new HashSet<>();
        for (Ds d : DATASETS) {
            runOne(d, sourceNames);
        }
        assertEquals(4, sourceNames.size(), "each workbook keeps its own source name through the pipeline");
    }

    private void runOne(Ds d, Set<String> sourceNames) throws Exception {
        String at = d.name();
        IntakeResult in = XlsxIntake.read(Path.of("src/test/resources/ps03", d.name() + ".xlsx"));
        var wb = in.workbook();
        assertEquals(0, in.errorCount(), at + " intake errors");
        assertEquals(d.events(), wb.events().size(), at + " event rows read");
        assertEquals(125, wb.cases().size(), at + " case rows read");

        BuildResult built = CaseBuilder.build(wb);
        PairingEdgeCaseTest.assertEventConservation(wb, built);
        PairingEdgeCaseTest.assertCaseRowConservation(wb, built);

        TimingResult timing = TimingAnalyzer.analyze(wb.sourceName(), built);
        assertEquals(wb.sourceName(), timing.sourceName(), at + " source name carried");
        sourceNames.add(timing.sourceName());

        // ---- identity: Cases rows -> built cases -> timing cases
        Set<String> caseIds = new HashSet<>();
        Map<String, CaseRow> rows = new HashMap<>();
        for (CaseRow c : wb.cases()) {
            assertTrue(caseIds.add(c.caseId()), at + " duplicate case id in Cases: " + c.caseId());
            rows.put(c.caseId(), c);
        }
        assertEquals(125, timing.cases().size(), at + " timing cases");
        Map<String, CaseTiming> tByCase = new HashMap<>();
        for (CaseTiming t : timing.cases()) {
            assertNull(tByCase.put(t.caseId(), t), at + " case timed twice: " + t.caseId());
        }
        assertEquals(caseIds, tByCase.keySet(), at + " same case ids in Cases and Timing");
        Map<String, BuiltCase> bByCase = new HashMap<>();
        for (BuiltCase b : built.cases()) {
            if (b.caseRow() != null) assertNull(bByCase.put(b.caseId(), b), at + " case built twice");
        }
        assertEquals(caseIds, bByCase.keySet(), at + " every Cases row built, no unknown case");
        for (String id : caseIds) {
            assertEquals(rows.get(id).status(), tByCase.get(id).statusText(), at + " " + id + " status text carried");
        }

        // ---- rows -> steps -> waits
        long totalSteps = built.cases().stream().mapToLong(b -> b.steps().size()).sum();
        assertEquals(d.steps(), totalSteps, at + " step instances");
        assertTrue(built.cases().stream().allMatch(b -> b.unpairable().isEmpty()), at + " nothing unpairable");
        assertTrue(built.cases().stream().flatMap(b -> b.steps().stream())
                .allMatch(s -> s.isPaired() && s.extraEvents().isEmpty()), at + " every step is one Start + one Complete");
        long totalWaits = timing.cases().stream().mapToLong(t -> t.waits().size()).sum();
        assertEquals(d.steps(), totalWaits, at + " one wait per built step across all cases");
        assertEquals(0, timing.excludedWaitCount(), at + " no excluded wait");

        // ---- per case: wait basis, composition
        long completedFromSheet = rows.values().stream()
                .filter(c -> c.status() != null && c.status().trim().equalsIgnoreCase("completed")).count();
        assertEquals(d.completed(), completedFromSheet, at + " completed cases on the Cases sheet");
        assertEquals(d.completed(), timing.statsCaseCount(), at + " stats population = completed cases");

        long statFirst = 0, statLater = 0;
        for (String id : caseIds) {
            CaseTiming t = tByCase.get(id);
            BuiltCase b = bByCase.get(id);
            String cat = at + " " + id;
            List<StepInstance> steps = b.steps();
            assertEquals(steps.size(), t.waits().size(), cat + " waits = steps");
            assertFalse(steps.isEmpty(), cat + " has steps");
            assertEquals(CaseRowCompleted(rows.get(id)), t.completedCase(), cat + " completed flag");

            long firstSec = 0, allMin = 0, laterMin = 0, maxAll = Long.MIN_VALUE, maxLater = Long.MIN_VALUE;
            long lastCompleteIdx = 0;
            for (int i = 0; i < steps.size(); i++) {
                StepInstance s = steps.get(i);
                Wait w = t.waits().get(i);
                var from = i == 0 ? rows.get(id).openedAt() : steps.get(i - 1).complete().timestamp();
                var to = s.start().timestamp();
                assertEquals(s.stepInstance(), w.stepInstance(), cat + " step " + i + " instance");
                assertEquals(s.activity(), w.activity(), cat + " step " + i + " activity");
                assertEquals(i == 0, w.firstWait(), cat + " step " + i + " first-wait flag");
                assertEquals(from, w.from(), cat + " step " + i + " wait from");
                assertEquals(to, w.to(), cat + " step " + i + " wait to");
                long sec = Duration.between(from, to).getSeconds();
                assertEquals(sec, w.seconds(), cat + " step " + i + " seconds");
                assertEquals(sec / 60, w.minutes(), cat + " step " + i + " minutes (toward zero)");
                allMin += w.minutes();
                maxAll = Math.max(maxAll, w.minutes());
                if (i > 0) {
                    laterMin += w.minutes();
                    maxLater = Math.max(maxLater, w.minutes());
                }
            }
            assertSame(t.waits().get(0), t.firstWait(), cat + " firstWait is the first wait");
            assertEquals(allMin, t.totalWaitAllMinutes(), cat + " total wait all");
            assertEquals(laterMin, t.totalWaitLaterOnlyMinutes(), cat + " total wait later only");
            assertEquals(t.firstWait().minutes() + laterMin, t.totalWaitAllMinutes(), cat + " all = first + later");
            assertEquals(maxAll, t.longestWaitIncludingFirst().minutes(), cat + " longest incl first");
            if (steps.size() > 1) {
                assertEquals(maxLater, t.longestWaitExcludingFirst().minutes(), cat + " longest excl first");
            } else {
                assertNull(t.longestWaitExcludingFirst(), cat + " no later wait");
            }
            // elapsed variants from the intake timestamps of the built steps
            var lastComplete = steps.stream().map(s -> s.complete().timestamp()).max(java.time.LocalDateTime::compareTo).orElseThrow();
            var firstStart = steps.stream().map(s -> s.start().timestamp()).min(java.time.LocalDateTime::compareTo).orElseThrow();
            assertEquals(Duration.between(rows.get(id).openedAt(), lastComplete).toMinutes(),
                    t.elapsedOpenedToLastComplete(), cat + " elapsed opened -> last complete");
            assertEquals(Duration.between(firstStart, lastComplete).toMinutes(),
                    t.elapsedFirstStartToLastComplete(), cat + " elapsed first start -> last complete");
            assertEquals(t.firstWait().minutes(), t.elapsedOpenedToLastComplete() - t.elapsedFirstStartToLastComplete(),
                    cat + " the two elapsed variants differ by exactly the first wait");

            if (t.completedCase()) {
                statFirst++;
                statLater += steps.size() - 1;
            }
        }

        // ---- population of the statistics = waits of completed cases in the stage output
        WaitStats f = fileStats(timing, WaitKind.FIRST_WAIT, at);
        WaitStats l = fileStats(timing, WaitKind.LATER_WAIT, at);
        assertEquals(statFirst, f.n(), at + " first-wait n = completed cases");
        assertEquals(statLater, l.n(), at + " later-wait n = later waits of completed cases");
        assertEquals(0, f.negativeExcluded());
        assertEquals(0, l.negativeExcluded());
        assertTrue(f.min() <= f.median() && f.median() <= f.max(), at + " first order stats");
        assertTrue(l.min() <= l.median() && l.median() <= l.max(), at + " later order stats");
        double meanLater = timing.cases().stream().filter(CaseTiming::completedCase)
                .flatMap(t -> t.waits().stream()).filter(w -> !w.firstWait())
                .mapToLong(Wait::minutes).average().orElseThrow();
        assertEquals(meanLater, l.mean(), 1e-9, at + " later mean from the waits of completed cases");

        // ---- independent oracle (Python CSV): same cases, same per-case numbers, through the full pipeline
        List<String> lines = Files.readAllLines(Path.of("src/test/resources/ps03-golden/timing-" + d.name() + ".csv"));
        assertEquals(126, lines.size(), at + " csv rows");
        for (String line : lines.subList(1, lines.size())) {
            String[] c = line.split(",", -1);
            CaseTiming t = tByCase.get(c[0]);
            assertNotNull(t, at + " csv case in pipeline: " + c[0]);
            String cat = at + " " + c[0] + " vs oracle";
            assertEquals(Boolean.parseBoolean(c[1]), t.completedCase(), cat + " completed");
            assertEquals(Long.parseLong(c[2]), t.firstWait().minutes(), cat + " first wait");
            assertEquals(Long.parseLong(c[3]), t.elapsedOpenedToLastComplete(), cat + " elapsed 1");
            assertEquals(Long.parseLong(c[4]), t.elapsedFirstStartToLastComplete(), cat + " elapsed 2");
            assertEquals(Long.parseLong(c[5]), t.totalWaitAllMinutes(), cat + " total all");
            assertEquals(Long.parseLong(c[6]), t.totalWaitLaterOnlyMinutes(), cat + " total later");
            assertEquals(Integer.parseInt(c[9]), t.waits().size(), cat + " wait count");
        }

        // ---- determinism: the whole pipeline run again gives identical timing records
        TimingResult again = TimingAnalyzer.analyze(wb.sourceName(), CaseBuilder.build(wb));
        assertEquals(timing.cases(), again.cases(), at + " same input, same timing");
    }

    private static boolean CaseRowCompleted(CaseRow c) {
        return c.status() != null && c.status().trim().equalsIgnoreCase("completed");
    }

    private static WaitStats fileStats(TimingResult r, WaitKind k, String at) {
        return r.stats().stream().filter(x -> x.groupKind().equals("FILE") && x.kind() == k)
                .findFirst().orElseThrow(() -> new AssertionError(at + " no FILE stats for " + k));
    }
}
