package com.hushhush.regression;

import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.TimingAnalyzer;
import com.hushhush.engine.TimingResult;
import com.hushhush.intake.XlsxIntake;
import com.hushhush.model.WaitKind;
import com.hushhush.model.WaitStats;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ALL statistics rows (FILE, ACTIVITY, DEPARTMENT, ACTOR) for the 4 supplied workbooks, in exact output order.
 * Expected rows: src/test/resources/ps03-golden/timing-groups-NAME.tsv, written by an independent Python/openpyxl
 * script that reads the workbooks (not Java output). Rules used by the script: completed cases only; steps ordered by
 * Start time then step_instance; first wait = first Start minus opened_at, later wait = Start minus the Complete of the
 * immediately previous step; minutes truncated toward zero; department and actor are those of the step's Start event;
 * blank group keys dropped except FILE; groups in natural string order; FIRST_WAIT before LATER_WAIT;
 * nearest-rank p90; median of an even count is the mean of the two middle values.
 * The test never writes or regenerates the files and fails if one is missing.
 * Columns (tab separated): groupKind group kind n mean median p90 min max.
 */
class AllDatasetsTimingGroupsTest {

    private void check(String name) throws Exception {
        var wb = XlsxIntake.read(Path.of("src/test/resources/ps03", name + ".xlsx")).workbook();
        TimingResult r = TimingAnalyzer.analyze(wb.sourceName(), CaseBuilder.build(wb));
        Path golden = Path.of("src/test/resources/ps03-golden/timing-groups-" + name + ".tsv");
        assertTrue(Files.exists(golden), "golden file missing: " + golden);
        List<String> lines = Files.readAllLines(golden);
        assertEquals("groupKind\tgroup\tkind\tn\tmean\tmedian\tp90\tmin\tmax", lines.get(0));
        List<String> rows = lines.subList(1, lines.size());
        assertEquals(53, rows.size(), name + " golden row count (2 FILE + 9 ACTIVITY + 6 DEPARTMENT + 36 ACTOR)");
        List<WaitStats> stats = r.stats();
        assertEquals(rows.size(), stats.size(), name + " number of stats rows");
        for (int i = 0; i < rows.size(); i++) {
            String[] c = rows.get(i).split("\t", -1);
            WaitStats s = stats.get(i);
            String at = name + " stats row " + i + " (" + c[0] + "/" + c[1] + "/" + c[2] + ")";
            assertEquals(c[0], s.groupKind(), at + " group kind (order)");
            assertEquals(c[1], s.group(), at + " group (order)");
            assertEquals(WaitKind.valueOf(c[2]), s.kind(), at + " kind (order)");
            assertEquals(Integer.parseInt(c[3]), s.n(), at + " n");
            assertEquals(Double.parseDouble(c[4]), s.mean(), 1e-9, at + " mean");
            assertEquals(Double.parseDouble(c[5]), s.median(), 1e-9, at + " median");
            assertEquals(Long.parseLong(c[6]), s.p90(), at + " p90");
            assertEquals(Long.parseLong(c[7]), s.min(), at + " min");
            assertEquals(Long.parseLong(c[8]), s.max(), at + " max");
            assertEquals(0, s.negativeExcluded(), at + " negativeExcluded");
        }
        // every group kind partitions the same waits: per wait kind, the n of each kind sums to the FILE n
        for (WaitKind k : WaitKind.values()) {
            int file = stats.stream().filter(s -> s.groupKind().equals("FILE") && s.kind() == k).mapToInt(WaitStats::n).sum();
            for (String gk : List.of("ACTIVITY", "DEPARTMENT", "ACTOR")) {
                int sum = stats.stream().filter(s -> s.groupKind().equals(gk) && s.kind() == k).mapToInt(WaitStats::n).sum();
                assertEquals(file, sum, name + " " + gk + " " + k + " partitions the FILE waits");
            }
        }
    }

    @Test void clientDelivery() throws Exception { check("client-delivery"); }
    @Test void p2p() throws Exception { check("p2p"); }
    @Test void it() throws Exception { check("it"); }
    @Test void onboarding() throws Exception { check("onboarding"); }
}
