package com.hushhush.intake;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hushhush.model.IntakeIssue;
import com.hushhush.model.IntakeResult;
import com.hushhush.model.SheetStats;
import com.hushhush.model.Severity;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

/** Row accounting, content hash and the warnings added after the first parser stage. */
class XlsxIntakeAccountingTest {

    @ParameterizedTest
    @ValueSource(strings = {"client-delivery", "p2p", "it", "onboarding"})
    void realWorkbooksAreFullyAccountedFor(String name) throws Exception {
        Path file = Path.of("src/test/resources/ps03", name + ".xlsx");
        IntakeResult r = XlsxIntake.read(file);
        byte[] bytes = Files.readAllBytes(file);
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), r.contentSha256());
        assertEquals(List.of(), r.issues(), "no issues, not even INFO, on the supplied workbooks");
        for (SheetStats s : r.sheets()) {
            if (s.headerRow() > 0) {
                try (XSSFWorkbook wb = new XSSFWorkbook(Files.newInputStream(file))) {
                    int last = wb.getSheet(s.sheet()).getLastRowNum() + 1;
                    assertEquals(last - s.headerRow(), s.dataRowsRead() + s.blankRowRefs().size(), s.sheet());
                }
            }
        }
        assertEquals(6, r.sheets().size());
    }

    private static byte[] workbook(boolean hiddenSheet, Object stepInstance, boolean extraColumn) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            put(wb.createSheet("Cases"), new Object[][] {
                {"case_id", "opened_at", "status", "route_authorization"},
                {"K1", "2026-01-05 09:00:00", "Completed", "Standard"}});
            Object[] evHead = extraColumn
                    ? new Object[] {"event_id", "case_id", "activity", "lifecycle", "timestamp", "step_instance", "note"}
                    : new Object[] {"event_id", "case_id", "activity", "lifecycle", "timestamp", "step_instance"};
            Object[] ev = extraColumn
                    ? new Object[] {"E1", "K1", "A", "Start", "2026-01-05 09:15:00", stepInstance, "x"}
                    : new Object[] {"E1", "K1", "A", "Start", "2026-01-05 09:15:00", stepInstance};
            Sheet events = wb.createSheet("Event_Log");
            put(events, new Object[][] {evHead, ev, {}, {"E2", "K1", "A", "Complete", "2026-01-05 09:45:00", 1}});
            put(wb.createSheet("SOP"), new Object[][] {
                {"route", "sequence", "activity", "control"}, {"Standard", 1, "A", "Required"}});
            if (hiddenSheet) {
                wb.setSheetHidden(wb.getSheetIndex("SOP"), true);
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static void put(Sheet sh, Object[][] rows) {
        for (int i = 0; i < rows.length; i++) {
            Row row = sh.createRow(i);
            for (int c = 0; c < rows[i].length; c++) {
                Object v = rows[i][c];
                if (v instanceof Number n) {
                    row.createCell(c).setCellValue(n.doubleValue());
                } else {
                    row.createCell(c).setCellValue(String.valueOf(v));
                }
            }
        }
    }

    private static IntakeResult read(byte[] b) throws Exception {
        return XlsxIntake.read(new ByteArrayInputStream(b), "fixture.xlsx", IntakeLimits.DEFAULT);
    }

    private static List<String> codes(IntakeResult r, Severity s) {
        return r.issues().stream().filter(i -> i.severity() == s).map(IntakeIssue::code).toList();
    }

    @Test
    void blankRowKeepsItsReferenceAndTheHashIsStable() throws Exception {
        byte[] b = workbook(false, 1, false);
        IntakeResult r = read(b);
        SheetStats ev = r.sheets().stream().filter(s -> s.sheet().equals("Event_Log")).findFirst().orElseThrow();
        assertEquals(List.of(3), ev.blankRowRefs());
        assertEquals(2, ev.dataRowsRead());
        assertEquals(Integer.valueOf(1), r.blankRowsSkipped().get("Event_Log"));
        assertEquals(r.contentSha256(), read(b).contentSha256());
    }

    @Test
    void hiddenSheetIsReadAndReported() throws Exception {
        IntakeResult r = read(workbook(true, 1, false));
        assertTrue(codes(r, Severity.WARNING).contains("HIDDEN_SHEET"));
        assertEquals(1, r.workbook().sop().size());
    }

    @Test
    void unmappedColumnIsInfoAndListedOnTheSheet() throws Exception {
        IntakeResult r = read(workbook(false, 1, true));
        assertEquals(List.of("UNMAPPED_COLUMN"), codes(r, Severity.INFO));
        SheetStats ev = r.sheets().stream().filter(s -> s.sheet().equals("Event_Log")).findFirst().orElseThrow();
        assertEquals(List.of("note"), ev.ignoredColumns());
    }

    @Test
    void stepInstanceAsTextDecimalIsAcceptedAndNonPositiveIsWarned() throws Exception {
        IntakeResult ok = read(workbook(false, "1.0", false));
        assertEquals(Integer.valueOf(1), ok.workbook().events().get(0).stepInstance());
        assertEquals(List.of(), codes(ok, Severity.ERROR));
        IntakeResult zero = read(workbook(false, 0, false));
        assertTrue(codes(zero, Severity.WARNING).contains("STEP_INSTANCE_NOT_POSITIVE"));
    }
}
