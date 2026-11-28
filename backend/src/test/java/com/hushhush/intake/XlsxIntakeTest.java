package com.hushhush.intake;

import com.hushhush.model.CaseRow;
import com.hushhush.model.EventRow;
import com.hushhush.model.IntakeIssue;
import com.hushhush.model.IntakeResult;
import com.hushhush.model.SopRow;
import com.hushhush.model.SourceRef;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XlsxIntakeTest {

    // ---------------------------------------------------------------------------------------
    // The four real PS-03 workbooks. Expected values were counted independently with a Python
    // script (openpyxl) on the same files; they are checked here against what POI reads.
    // ---------------------------------------------------------------------------------------

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            client-delivery|2006|1003|9274|C072-06-S|2026-08-03T00:03|C051-05-S|2026-08-31T19:42|Standard,1,Intake,Required|Approved alternative,7,Handover,Required|C001,Routine,Low,2026-08-19T16:21,Completed,Standard,Portal,Remote
            p2p|2022|1011|9332|C074-07-S|2026-09-16T14:57|C090-01-S|2026-08-03T17:03|Standard,1,Request,Required|Approved alternative,7,Payment,Required|C001,Critical,Medium,2026-10-06T14:13,Completed,Standard,Email,Pune
            it|1978|989|8984|C085-08-S|2026-08-03T04:46|C046-03-S|2026-10-20T16:39|Standard,1,Report,Required|Approved alternative,7,Postmortem,Required|C001,Routine,High,2026-09-16T13:35,Completed,Standard,Email,Remote
            onboarding|1990|995|9082|C046-05-S|2026-09-20T22:00|C046-01-E|2026-09-20T18:16|Standard,1,Offer accepted,Required|Approved alternative,7,Activate,Required|C001,Routine,Low,2026-09-19T12:29,Completed,Standard,Email,Bengaluru
            """)
    void readsRealWorkbook(String name, int events, int starts, long stepSum,
                           String firstId, String firstTs, String lastId, String lastTs,
                           String sopFirst, String sopLast, String case1) throws Exception {
        Path file = Path.of("src/test/resources/ps03", name + ".xlsx");
        IntakeResult r = XlsxIntake.read(file);

        assertEquals(List.of(), r.issues(), "no intake issues expected on the supplied workbook");
        assertEquals(Map.of(), r.blankRowsSkipped());
        var wb = r.workbook();
        assertEquals(file.getFileName().toString(), wb.sourceName());
        assertEquals(30, wb.employees().size());
        assertEquals(125, wb.cases().size());
        assertEquals(events, wb.events().size());
        assertEquals(15, wb.sop().size());
        assertEquals(5, wb.policies().size());
        assertEquals(11, wb.readme().size());

        long s = wb.events().stream().filter(e -> "Start".equals(e.lifecycle())).count();
        long c = wb.events().stream().filter(e -> "Complete".equals(e.lifecycle())).count();
        assertEquals(starts, s);
        assertEquals(starts, c);
        assertEquals(stepSum, wb.events().stream().mapToLong(EventRow::stepInstance).sum());
        assertTrue(wb.events().stream().allMatch(e -> e.timestamp() != null && e.stepInstance() != null));
        assertTrue(wb.cases().stream().allMatch(x -> x.openedAt() != null));

        EventRow first = wb.events().get(0);
        assertEquals(firstId, first.eventId());
        assertEquals(LocalDateTime.parse(firstTs), first.timestamp());
        assertEquals(new SourceRef("Event_Log", 2), first.ref());
        EventRow last = wb.events().get(events - 1);
        assertEquals(lastId, last.eventId());
        assertEquals(LocalDateTime.parse(lastTs), last.timestamp());
        assertEquals(new SourceRef("Event_Log", events + 1), last.ref());

        assertSop(sopFirst, wb.sop().get(0), 2);
        assertSop(sopLast, wb.sop().get(14), 16);
        Set<String> routes = wb.sop().stream().map(SopRow::route).collect(Collectors.toSet());
        assertEquals(Set.of("Standard", "Approved alternative"), routes);
        assertEquals(9, wb.events().stream().map(EventRow::activity).distinct().count());

        String[] k = case1.split(",");
        CaseRow c1 = wb.cases().get(0);
        assertEquals(k[0], c1.caseId());
        assertEquals(k[1], c1.priority());
        assertEquals(k[2], c1.complexity());
        assertEquals(LocalDateTime.parse(k[3]), c1.openedAt());
        assertEquals(k[4], c1.status());
        assertEquals(k[5], c1.routeAuthorization());
        assertEquals(k[6], c1.channel());
        assertEquals(k[7], c1.site());
        assertEquals(new SourceRef("Cases", 2), c1.ref());
    }

    private static void assertSop(String expected, SopRow row, int sheetRow) {
        String[] p = expected.split(",");
        assertEquals(p[0], row.route());
        assertEquals(Integer.valueOf(p[1]), row.sequence());
        assertEquals(p[2], row.activity());
        assertEquals(p[3], row.control());
        assertEquals(new SourceRef("SOP", sheetRow), row.ref());
    }

    // ---------------------------------------------------------------------------------------
    // Small hand-built workbooks with answers worked out by hand.
    // ---------------------------------------------------------------------------------------

    private static final String[] CASE_H = {"case_id", "priority", "complexity", "opened_at", "status", "route_authorization", "channel", "site"};
    private static final String[] EVENT_H = {"event_id", "case_id", "activity", "lifecycle", "timestamp", "actor_id", "department", "system", "step_instance"};
    private static final String[] SOP_H = {"route", "sequence", "activity", "control"};

    private static void sheet(XSSFWorkbook wb, String name, String[] headers, Object[]... rows) {
        Sheet sh = wb.createSheet(name);
        Row h = sh.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            h.createCell(i).setCellValue(headers[i]);
        }
        CreationHelper ch = wb.getCreationHelper();
        CellStyle dateStyle = wb.createCellStyle();
        dateStyle.setDataFormat(ch.createDataFormat().getFormat("yyyy-mm-dd hh:mm:ss"));
        int r = 1;
        for (Object[] data : rows) {
            if (data == null) {      // leave an empty (physically absent) row
                r++;
                continue;
            }
            Row row = sh.createRow(r++);
            for (int i = 0; i < data.length; i++) {
                Object v = data[i];
                if (v == null) {
                    continue;
                }
                Cell cell = row.createCell(i);
                if (v instanceof Number n) {
                    cell.setCellValue(n.doubleValue());
                } else if (v instanceof LocalDateTime d) {
                    cell.setCellValue(d);
                    cell.setCellStyle(dateStyle);
                } else {
                    cell.setCellValue(v.toString());
                }
            }
        }
    }

    private static Path save(Path dir, String name, XSSFWorkbook wb) throws IOException {
        Path p = dir.resolve(name);
        try (OutputStream out = Files.newOutputStream(p)) {
            wb.write(out);
        }
        wb.close();
        return p;
    }

    private static XSSFWorkbook valid() {
        XSSFWorkbook wb = new XSSFWorkbook();
        sheet(wb, "Cases", CASE_H,
                new Object[]{"K1", "High", "Low", "2026-01-05 09:00:00", "Completed", "Standard", "Web", "Pune"},
                new Object[]{"K2", "Low", "High", "2026-01-06 10:30:00", "Open", "Approved", "Email", "Remote"});
        sheet(wb, "Event_Log", EVENT_H,
                new Object[]{"K1-01-S", "K1", "Ünïcode step ✓", "Start", "2026-01-05 09:15:00", "A1", "Ops", "Tool", 1},
                new Object[]{"K1-01-E", "K1", "Ünïcode step ✓", "Complete", "2026-01-05 09:45:00", "A1", "Ops", "Tool", 1},
                new Object[]{"K2-01-S", "K2", "Other", "Start", "2026-01-06 11:00:00", "A2", "Ops", "Tool", 1},
                new Object[]{"K2-01-E", "K2", "Other", "Complete", "2026-01-06 11:20:00", "A2", "Ops", "Tool", 1});
        sheet(wb, "SOP", SOP_H,
                new Object[]{"Standard", 1, "Ünïcode step ✓", "Required"},
                new Object[]{"Standard", 2, "Other", "Optional"});
        sheet(wb, "Employees", new String[]{"actor_id", "department", "role", "site"},
                new Object[]{"A1", "Ops", "Lead", "Pune"}, new Object[]{"A2", "Ops", "Associate", "Remote"});
        return wb;
    }

    @Test
    void readsHandBuiltWorkbookExactly(@TempDir Path dir) throws Exception {
        IntakeResult r = XlsxIntake.read(save(dir, "ok.xlsx", valid()));
        assertEquals(List.of(), r.issues().stream().filter(i -> i.severity() == com.hushhush.model.Severity.ERROR).toList());
        // Policies sheet is absent and Readme too: only a warning for the optional Policies sheet.
        assertEquals(List.of("MISSING_OPTIONAL_SHEET"), r.issues().stream().map(IntakeIssue::code).toList());
        var wb = r.workbook();
        assertEquals(2, wb.cases().size());
        assertEquals(4, wb.events().size());
        EventRow e = wb.events().get(1);
        assertEquals("K1-01-E", e.eventId());
        assertEquals("Ünïcode step ✓", e.activity());           // passes through unchanged: no activity list in code
        assertEquals(LocalDateTime.of(2026, 1, 5, 9, 45), e.timestamp());
        assertEquals("2026-01-05 09:45:00", e.rawTimestamp());
        assertEquals(Integer.valueOf(1), e.stepInstance());
        assertEquals(new SourceRef("Event_Log", 3), e.ref());
        assertEquals("Optional", wb.sop().get(1).control());
        assertEquals(Integer.valueOf(2), wb.sop().get(1).sequence());
        assertEquals(0, r.errorCount());
    }

    @Test
    void acceptsDateCellsDoubleStepAndLooseHeaders(@TempDir Path dir) throws Exception {
        XSSFWorkbook wb = new XSSFWorkbook();
        sheet(wb, "cases", new String[]{"  Case_ID ", "OPENED_AT", "Status", "Route_Authorization"},
                new Object[]{"K1", LocalDateTime.of(2026, 3, 1, 8, 0, 0), "Open", "Standard"});
        sheet(wb, "EVENT_LOG", new String[]{"event_id", "case_id", "activity", "lifecycle", "timestamp", "step_instance"},
                new Object[]{"E1", "K1", "X", "start", LocalDateTime.of(2026, 3, 1, 8, 5, 0), 3.0});
        sheet(wb, "Sop", SOP_H, new Object[]{"Standard", 1.0, "X", "Required"});
        IntakeResult r = XlsxIntake.read(save(dir, "loose.xlsx", wb));
        assertEquals(0, r.errorCount());
        EventRow e = r.workbook().events().get(0);
        assertEquals(LocalDateTime.of(2026, 3, 1, 8, 5), e.timestamp());
        assertEquals(Integer.valueOf(3), e.stepInstance());
        assertEquals(LocalDateTime.of(2026, 3, 1, 8, 0), r.workbook().cases().get(0).openedAt());
        assertNull(r.workbook().cases().get(0).priority());      // optional column absent
        assertTrue(r.issues().stream().anyMatch(i -> i.code().equals("MISSING_OPTIONAL_COLUMN") && "priority".equals(i.column())));
    }

    @Test
    void reportsEachProblemWithItsRowAndKeepsTheRow(@TempDir Path dir) throws Exception {
        XSSFWorkbook wb = new XSSFWorkbook();
        sheet(wb, "Cases", CASE_H,
                new Object[]{"K1", "High", "Low", "not a date", "Completed", "Standard", "Web", "Pune"},      // row 2
                new Object[]{"K1", "High", "Low", "2026-01-05 09:00:00", "Completed", "Standard", "Web", "Pune"}); // row 3 duplicate id
        sheet(wb, "Event_Log", EVENT_H,
                new Object[]{"E1", "K1", "Act", "Start", "2026-01-05 09:15:00", "A1", "Ops", "Tool", 1},        // row 2 ok
                new Object[]{"E1", "K1", "Act", "Pause", "2026-01-05 09:30:00", "A9", "Ops", "Tool", 1},        // row 3 dup id, lifecycle, unknown actor
                new Object[]{"E3", "K9", "Act", "Complete", "2026-13-45 99:00:00", "A1", "Ops", "Tool", 1.5},   // row 4 unknown case, bad ts, bad int
                new Object[]{"E4", "K1", null, "Complete", null, "A1", "Ops", "Tool", null});                   // row 5 empties
        sheet(wb, "SOP", SOP_H, new Object[]{"Standard", "x", "Act", "Required"});                              // row 2 bad sequence
        sheet(wb, "Employees", new String[]{"actor_id"}, new Object[]{"A1"});
        sheet(wb, "Policies", new String[]{"rule", "description"}, new Object[]{"P1", "d"});
        IntakeResult r = XlsxIntake.read(save(dir, "bad.xlsx", wb));

        Set<String> got = r.issues().stream()
                .filter(i -> i.ref() != null)
                .map(i -> i.code() + "@" + i.ref() + (i.column() == null ? "" : ":" + i.column()))
                .collect(Collectors.toSet());
        assertEquals(Set.of(
                "BAD_TIMESTAMP@Cases!row 2:opened_at",
                "DUPLICATE_CASE_ID@Cases!row 3:case_id",
                "DUPLICATE_EVENT_ID@Event_Log!row 3:event_id",
                "UNKNOWN_LIFECYCLE@Event_Log!row 3:lifecycle",
                "EVENT_UNKNOWN_ACTOR@Event_Log!row 3:actor_id",
                "EVENT_UNKNOWN_CASE@Event_Log!row 4:case_id",
                "BAD_TIMESTAMP@Event_Log!row 4:timestamp",
                "BAD_INTEGER@Event_Log!row 4:step_instance",
                "EMPTY_REQUIRED@Event_Log!row 5:activity",
                "EMPTY_REQUIRED@Event_Log!row 5:timestamp",
                "EMPTY_REQUIRED@Event_Log!row 5:step_instance",
                "BAD_INTEGER@SOP!row 2:sequence"), got);

        // Rows are kept, with nulls where a value could not be read; the raw text survives.
        assertEquals(2, r.workbook().cases().size());
        assertNull(r.workbook().cases().get(0).openedAt());
        assertEquals("not a date", r.workbook().cases().get(0).rawOpenedAt());
        assertEquals(4, r.workbook().events().size());
        assertNull(r.workbook().events().get(2).timestamp());
        assertEquals("2026-13-45 99:00:00", r.workbook().events().get(2).rawTimestamp());
        assertNull(r.workbook().events().get(2).stepInstance());
    }

    @Test
    void skipsBlankRowsButKeepsRealRowNumbers(@TempDir Path dir) throws Exception {
        XSSFWorkbook wb2 = new XSSFWorkbook();
        sheet(wb2, "Cases", CASE_H, new Object[]{"K1", null, null, "2026-01-05 09:00:00", "Open", "Standard", null, null});
        sheet(wb2, "Event_Log", EVENT_H,
                new Object[]{"E1", "K1", "A", "Start", "2026-01-05 09:15:00", null, null, null, 1},
                null,
                new Object[]{"E2", "K1", "A", "Complete", "2026-01-05 09:20:00", null, null, null, 1});
        sheet(wb2, "SOP", SOP_H, new Object[]{"Standard", 1, "A", "Required"});
        IntakeResult r = XlsxIntake.read(save(dir, "blank.xlsx", wb2));
        assertEquals(0, r.errorCount());
        assertEquals(Map.of("Event_Log", 1), r.blankRowsSkipped());
        assertEquals(2, r.workbook().events().size());
        assertEquals(new SourceRef("Event_Log", 4), r.workbook().events().get(1).ref());
    }

    @Test
    void failsClearlyOnUnreadableStructure(@TempDir Path dir) throws Exception {
        XSSFWorkbook noSop = new XSSFWorkbook();
        sheet(noSop, "Cases", CASE_H);
        sheet(noSop, "Event_Log", EVENT_H);
        assertEquals("MISSING_SHEET", assertThrows(IntakeException.class, () -> XlsxIntake.read(save(dir, "a.xlsx", noSop))).code());

        XSSFWorkbook noCol = new XSSFWorkbook();
        sheet(noCol, "Cases", CASE_H);
        sheet(noCol, "Event_Log", new String[]{"event_id", "case_id", "activity", "lifecycle", "timestamp"});
        sheet(noCol, "SOP", SOP_H);
        IntakeException e = assertThrows(IntakeException.class, () -> XlsxIntake.read(save(dir, "b.xlsx", noCol)));
        assertEquals("MISSING_COLUMN", e.code());
        assertTrue(e.getMessage().contains("step_instance"));

        XSSFWorkbook dup = new XSSFWorkbook();
        sheet(dup, "Cases", new String[]{"case_id", "Case_ID", "opened_at", "status", "route_authorization"});
        sheet(dup, "Event_Log", EVENT_H);
        sheet(dup, "SOP", SOP_H);
        assertEquals("DUPLICATE_HEADER", assertThrows(IntakeException.class, () -> XlsxIntake.read(save(dir, "c.xlsx", dup))).code());
    }

    @Test
    void enforcesSafetyLimitsAndRejectsNonXlsx(@TempDir Path dir) throws Exception {
        Path junk = dir.resolve("junk.xlsx");
        Files.writeString(junk, "this is not a spreadsheet");
        assertEquals("NOT_XLSX", assertThrows(IntakeException.class, () -> XlsxIntake.read(junk)).code());

        Path ok = save(dir, "ok.xlsx", valid());
        assertEquals("FILE_TOO_LARGE", assertThrows(IntakeException.class,
                () -> XlsxIntake.read(ok, new IntakeLimits(1000, 50_000, 64))).code());
        assertEquals("ROW_LIMIT", assertThrows(IntakeException.class,
                () -> XlsxIntake.read(ok, new IntakeLimits(10_000_000, 3, 64))).code());
        assertEquals("COLUMN_LIMIT", assertThrows(IntakeException.class,
                () -> XlsxIntake.read(ok, new IntakeLimits(10_000_000, 50_000, 3))).code());
        assertNotNull(XlsxIntake.read(ok).workbook());
    }
}
