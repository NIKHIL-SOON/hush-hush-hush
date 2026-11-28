package com.hushhush.intake;

import com.hushhush.model.CaseRow;
import com.hushhush.model.Employee;
import com.hushhush.model.EventRow;
import com.hushhush.model.IntakeIssue;
import com.hushhush.model.IntakeResult;
import com.hushhush.model.PolicyRow;
import com.hushhush.model.RawWorkbook;
import com.hushhush.model.ReadmeRow;
import com.hushhush.model.Severity;
import com.hushhush.model.SopRow;
import com.hushhush.model.SheetStats;
import com.hushhush.model.SourceRef;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads a PS-03 style workbook (.xlsx) into raw rows with source references and an issue list.
 *
 * <p>This is intake only: it does not pair Start/Complete events, sort, compute waits or compare to the SOP.
 * It reads sheet and column names from the file (names are matched ignoring case and surrounding spaces),
 * and never assumes any activity name. Formulas are not evaluated; cached values are read as text.
 */
public final class XlsxIntake {

    public static final String SHEET_README = "Readme";
    public static final String SHEET_EMPLOYEES = "Employees";
    public static final String SHEET_CASES = "Cases";
    public static final String SHEET_EVENTS = "Event_Log";
    public static final String SHEET_SOP = "SOP";
    public static final String SHEET_POLICIES = "Policies";

    private static final List<DateTimeFormatter> TIMESTAMP_FORMATS = List.of(
            strict("uuuu-MM-dd HH:mm:ss"),
            strict("uuuu-MM-dd'T'HH:mm:ss"),
            strict("uuuu-MM-dd HH:mm"),
            strict("uuuu-MM-dd'T'HH:mm"));

    private XlsxIntake() {}

    private static DateTimeFormatter strict(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    }

    public static IntakeResult read(Path file) throws IntakeException, IOException {
        return read(file, IntakeLimits.DEFAULT);
    }

    public static IntakeResult read(Path file, IntakeLimits limits) throws IntakeException, IOException {
        long size = Files.size(file);
        if (size > limits.maxFileBytes()) {
            throw new IntakeException("FILE_TOO_LARGE", "File is " + size + " bytes; limit is " + limits.maxFileBytes());
        }
        try (InputStream in = Files.newInputStream(file)) {
            return read(in, file.getFileName().toString(), limits);
        }
    }

    public static IntakeResult read(InputStream in, String sourceName, IntakeLimits limits)
            throws IntakeException, IOException {
        byte[] bytes = in.readNBytes((int) Math.min(Integer.MAX_VALUE - 8L, limits.maxFileBytes() + 1));
        if (bytes.length > limits.maxFileBytes()) {
            throw new IntakeException("FILE_TOO_LARGE", "File is larger than the limit of " + limits.maxFileBytes() + " bytes");
        }
        String sha256 = sha256Hex(bytes);
        Workbook wb;
        try {
            wb = new XSSFWorkbook(new ByteArrayInputStream(bytes));
        } catch (Exception e) {
            // Only the exception class is reported: messages may echo file content.
            throw new IntakeException("NOT_XLSX", "File could not be opened as an .xlsx workbook (" + e.getClass().getSimpleName() + ")");
        }
        try (wb) {
            return new Reader(wb, sourceName, limits).run(sha256);
        }
    }

    // ------------------------------------------------------------------------------------------

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required on every Java platform", e);
        }
    }

    private static final class Table {
        final String name;
        final Sheet sheet;
        final Map<String, Integer> cols;
        final List<String> ignored;
        final boolean hidden;
        final List<Integer> blankRefs = new ArrayList<>();
        int dataRowsRead;

        Table(String name, Sheet sheet, Map<String, Integer> cols, List<String> ignored, boolean hidden) {
            this.name = name;
            this.sheet = sheet;
            this.cols = cols;
            this.ignored = ignored;
            this.hidden = hidden;
        }
    }

    private static final class Reader {
        private final Workbook wb;
        private final String sourceName;
        private final IntakeLimits limits;
        private final DataFormatter formatter = new DataFormatter(Locale.ROOT);
        private final List<IntakeIssue> issues = new ArrayList<>();
        private final Map<String, Integer> blanks = new LinkedHashMap<>();

        Reader(Workbook wb, String sourceName, IntakeLimits limits) {
            this.wb = wb;
            this.sourceName = sourceName;
            this.limits = limits;
        }

        IntakeResult run(String sha256) throws IntakeException {
            Table casesT = open(SHEET_CASES, List.of("case_id", "opened_at", "status", "route_authorization"),
                    List.of("priority", "complexity", "channel", "site"), true);
            Table eventsT = open(SHEET_EVENTS, List.of("event_id", "case_id", "activity", "lifecycle", "timestamp", "step_instance"),
                    List.of("actor_id", "department", "system"), true);
            Table sopT = open(SHEET_SOP, List.of("route", "sequence", "activity", "control"), List.of(), true);
            Table empT = open(SHEET_EMPLOYEES, List.of("actor_id"), List.of("department", "role", "site"), false);
            Table polT = open(SHEET_POLICIES, List.of("rule", "description"), List.of(), false);
            Sheet readmeSheet = findSheet(SHEET_README);

            List<CaseRow> cases = readCases(casesT);
            List<EventRow> events = readEvents(eventsT);
            List<SopRow> sop = readSop(sopT);
            List<Employee> employees = empT == null ? List.of() : readEmployees(empT);
            List<PolicyRow> policies = polT == null ? List.of() : readPolicies(polT);
            Table readmeTable = readmeSheet == null ? null : new Table(SHEET_README, readmeSheet, Map.of(), List.of(),
                    isHidden(readmeSheet));
            List<ReadmeRow> readme = readmeSheet == null ? List.of() : readReadme(readmeTable);
            if (readmeTable != null && readmeTable.dataRowsRead == 0 && readmeTable.blankRefs.isEmpty()
                    && readmeSheet.getLastRowNum() + 1 > limits.maxRowsPerSheet()) {
                readmeTable = null; // not read at all: no stats (README_SKIPPED was reported)
            }

            crossChecks(cases, events, employees, empT != null);
            RawWorkbook raw = new RawWorkbook(sourceName, readme, employees, cases, events, sop, policies);
            List<SheetStats> stats = new ArrayList<>();
            for (Table t : new Table[] {readmeTable, casesT, eventsT, sopT, empT, polT}) {
                if (t != null) {
                    stats.add(statsFor(t));
                }
            }
            return new IntakeResult(raw, List.copyOf(issues), Map.copyOf(blanks), List.copyOf(stats), sha256);
        }

        private boolean isHidden(Sheet sheet) {
            int i = wb.getSheetIndex(sheet);
            return i >= 0 && (wb.isSheetHidden(i) || wb.isSheetVeryHidden(i));
        }

        /** Row accounting for one sheet. rowsWithIssues counts distinct data rows carrying at least one issue. */
        private SheetStats statsFor(Table t) {
            Set<Integer> rowsWithIssues = new HashSet<>();
            for (IntakeIssue i : issues) {
                if (i.ref() != null && t.name.equals(i.ref().sheet())) {
                    rowsWithIssues.add(i.ref().row());
                }
            }
            int headerRow = t.cols.isEmpty() ? 0 : t.sheet.getFirstRowNum() + 1;
            return new SheetStats(t.name, headerRow, t.dataRowsRead, t.blankRefs, rowsWithIssues.size(), t.ignored, t.hidden);
        }

        // ---- sheets and headers ----

        private Sheet findSheet(String name) {
            Sheet found = null;
            int matches = 0;
            for (int i = 0; i < wb.getNumberOfSheets(); i++) {
                if (wb.getSheetName(i).trim().equalsIgnoreCase(name)) {
                    matches++;
                    if (found == null) {
                        found = wb.getSheetAt(i);
                        if (wb.isSheetHidden(i) || wb.isSheetVeryHidden(i)) {
                            issues.add(new IntakeIssue(Severity.WARNING, "HIDDEN_SHEET", null, null,
                                    "Sheet '" + name + "' is hidden; it was read anyway"));
                        }
                    }
                }
            }
            if (matches > 1) {
                issues.add(new IntakeIssue(Severity.WARNING, "DUPLICATE_SHEET_NAME", null, null,
                        matches + " sheets match '" + name + "'; only the first was read"));
            }
            return found;
        }

        private Table open(String name, List<String> required, List<String> optional, boolean mandatory) throws IntakeException {
            Sheet sheet = findSheet(name);
            if (sheet == null) {
                if (mandatory) {
                    throw new IntakeException("MISSING_SHEET", "Required sheet '" + name + "' not found");
                }
                issues.add(new IntakeIssue(Severity.WARNING, "MISSING_OPTIONAL_SHEET", null, null,
                        "Optional sheet '" + name + "' not found"));
                return null;
            }
            if (sheet.getPhysicalNumberOfRows() == 0) {
                throw new IntakeException("MISSING_HEADER", "Sheet '" + name + "' is empty");
            }
            if (sheet.getLastRowNum() + 1 > limits.maxRowsPerSheet()) {
                throw new IntakeException("ROW_LIMIT", "Sheet '" + name + "' has more than " + limits.maxRowsPerSheet() + " rows");
            }
            Row header = sheet.getRow(sheet.getFirstRowNum());
            if (header == null || header.getLastCellNum() < 0) {
                throw new IntakeException("MISSING_HEADER", "Sheet '" + name + "' has no header row");
            }
            if (header.getLastCellNum() > limits.maxColumns()) {
                throw new IntakeException("COLUMN_LIMIT", "Sheet '" + name + "' has more than " + limits.maxColumns() + " columns");
            }
            Map<String, Integer> cols = new HashMap<>();
            for (int c = 0; c < header.getLastCellNum(); c++) {
                String h = cellText(header.getCell(c));
                if (h == null) {
                    continue;
                }
                String key = h.toLowerCase(Locale.ROOT);
                if (cols.putIfAbsent(key, c) != null) {
                    throw new IntakeException("DUPLICATE_HEADER", "Sheet '" + name + "' has a repeated column '" + key + "'");
                }
            }
            List<String> missing = new ArrayList<>();
            for (String r : required) {
                if (!cols.containsKey(r)) {
                    missing.add(r);
                }
            }
            if (!missing.isEmpty()) {
                throw new IntakeException("MISSING_COLUMN", "Sheet '" + name + "' lacks required column(s): " + String.join(", ", missing));
            }
            List<String> ignored = new ArrayList<>();
            for (String present : cols.keySet()) {
                if (!required.contains(present) && !optional.contains(present)) {
                    ignored.add(present);
                    issues.add(new IntakeIssue(Severity.INFO, "UNMAPPED_COLUMN", null, present,
                            "Column '" + present + "' in sheet '" + name + "' is not used by intake"));
                }
            }
            java.util.Collections.sort(ignored);
            for (String o : optional) {
                if (!cols.containsKey(o)) {
                    issues.add(new IntakeIssue(Severity.WARNING, "MISSING_OPTIONAL_COLUMN", null, o,
                            "Optional column '" + o + "' not found in sheet '" + name + "'"));
                }
            }
            return new Table(name, sheet, cols, ignored, isHidden(sheet));
        }

        // ---- cell helpers ----

        private boolean isDateCell(Cell cell) {
            CellType t = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
            return t == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell);
        }

        /** Trimmed text of a cell, or null when empty. Numbers are formatted as Excel shows them. */
        private String cellText(Cell cell) {
            if (cell == null) {
                return null;
            }
            String s = (cell.getCellType() == CellType.STRING ? cell.getStringCellValue() : formatter.formatCellValue(cell));
            if (s == null) {
                return null;
            }
            s = s.trim();
            return s.isEmpty() ? null : s;
        }

        private String text(Row row, Table t, String col) {
            Integer idx = t.cols.get(col);
            return idx == null ? null : cellText(row.getCell(idx));
        }

        private String requiredText(Row row, Table t, String sheet, String col) {
            String v = text(row, t, col);
            if (v == null) {
                issues.add(new IntakeIssue(Severity.ERROR, "EMPTY_REQUIRED", ref(sheet, row), col,
                        "Required value '" + col + "' is empty"));
            }
            return v;
        }

        private SourceRef ref(String sheet, Row row) {
            return new SourceRef(sheet, row.getRowNum() + 1);
        }

        private record Stamp(String raw, LocalDateTime value) {}

        private Stamp timestamp(Row row, Table t, String sheet, String col) {
            Integer idx = t.cols.get(col);
            Cell cell = idx == null ? null : row.getCell(idx);
            String raw = cellText(cell);
            if (raw == null) {
                issues.add(new IntakeIssue(Severity.ERROR, "EMPTY_REQUIRED", ref(sheet, row), col,
                        "Required value '" + col + "' is empty"));
                return new Stamp(null, null);
            }
            if (cell != null && isDateCell(cell)) {
                LocalDateTime v = cell.getLocalDateTimeCellValue();
                return new Stamp(v.toString(), v);
            }
            for (DateTimeFormatter f : TIMESTAMP_FORMATS) {
                try {
                    return new Stamp(raw, LocalDateTime.parse(raw, f));
                } catch (DateTimeParseException ignored) {
                    // try next format
                }
            }
            issues.add(new IntakeIssue(Severity.ERROR, "BAD_TIMESTAMP", ref(sheet, row), col,
                    "Value '" + raw + "' in '" + col + "' is not a recognised date-time"));
            return new Stamp(raw, null);
        }

        private Integer integer(Row row, Table t, String sheet, String col) {
            Integer idx = t.cols.get(col);
            Cell cell = idx == null ? null : row.getCell(idx);
            String raw = cellText(cell);
            if (raw == null) {
                issues.add(new IntakeIssue(Severity.ERROR, "EMPTY_REQUIRED", ref(sheet, row), col,
                        "Required value '" + col + "' is empty"));
                return null;
            }
            try {
                if (cell.getCellType() == CellType.NUMERIC) {
                    double d = cell.getNumericCellValue();
                    if (d == Math.rint(d) && Math.abs(d) <= Integer.MAX_VALUE) {
                        return (int) d;
                    }
                } else {
                    return new java.math.BigDecimal(raw).intValueExact();
                }
            } catch (NumberFormatException | ArithmeticException ignored) {
                // fall through to the issue below
            }
            issues.add(new IntakeIssue(Severity.ERROR, "BAD_INTEGER", ref(sheet, row), col,
                    "Value '" + raw + "' in '" + col + "' is not a whole number"));
            return null;
        }

        private boolean isBlank(Row row) {
            for (int c = 0; c < row.getLastCellNum(); c++) {
                if (cellText(row.getCell(c)) != null) {
                    return false;
                }
            }
            return true;
        }

        /** Data rows after the header; fully blank rows are skipped and counted. */
        private List<Row> dataRows(Table t, String sheetName) {
            List<Row> rows = new ArrayList<>();
            int headerIdx = t.sheet.getFirstRowNum();
            for (int i = headerIdx + 1; i <= t.sheet.getLastRowNum(); i++) {
                Row row = t.sheet.getRow(i);
                if (row == null || isBlank(row)) {
                    blanks.merge(sheetName, 1, Integer::sum);
                    t.blankRefs.add(i + 1);
                } else {
                    scanRow(row, sheetName);
                    rows.add(row);
                    t.dataRowsRead++;
                }
            }
            return rows;
        }

        /** Flags rows and cells whose content may not be what the sheet shows. The row is still kept. */
        private void scanRow(Row row, String sheetName) {
            SourceRef r = ref(sheetName, row);
            if (row.getZeroHeight()) {
                issues.add(new IntakeIssue(Severity.WARNING, "HIDDEN_ROW", r, null, "Row is hidden; it was read anyway"));
            }
            for (int c = 0; c < row.getLastCellNum(); c++) {
                Cell cell = row.getCell(c);
                if (cell == null) {
                    continue;
                }
                CellType t = cell.getCellType();
                CellType shown = t == CellType.FORMULA ? cell.getCachedFormulaResultType() : t;
                if (t == CellType.FORMULA) {
                    issues.add(new IntakeIssue(Severity.INFO, "FORMULA_CELL", r, "col " + (c + 1),
                            "Cell holds a formula; its saved value was read, not recalculated"));
                }
                if (shown == CellType.ERROR) {
                    issues.add(new IntakeIssue(Severity.WARNING, "ERROR_CELL", r, "col " + (c + 1),
                            "Cell holds an Excel error value"));
                }
            }
        }

        private void duplicate(Map<String, SourceRef> seen, String id, SourceRef ref, String code, String col) {
            if (id == null) {
                return;
            }
            SourceRef first = seen.putIfAbsent(id, ref);
            if (first != null) {
                issues.add(new IntakeIssue(Severity.ERROR, code, ref, col,
                        "Duplicate " + col + " '" + id + "' (first seen at " + first + ")"));
            }
        }

        // ---- sheet readers ----

        private List<CaseRow> readCases(Table t) {
            List<CaseRow> out = new ArrayList<>();
            Map<String, SourceRef> seen = new HashMap<>();
            for (Row row : dataRows(t, SHEET_CASES)) {
                String id = requiredText(row, t, SHEET_CASES, "case_id");
                Stamp opened = timestamp(row, t, SHEET_CASES, "opened_at");
                String status = requiredText(row, t, SHEET_CASES, "status");
                String auth = requiredText(row, t, SHEET_CASES, "route_authorization");
                SourceRef ref = ref(SHEET_CASES, row);
                duplicate(seen, id, ref, "DUPLICATE_CASE_ID", "case_id");
                out.add(new CaseRow(id, text(row, t, "priority"), text(row, t, "complexity"),
                        opened.value(), opened.raw(), status, auth, text(row, t, "channel"), text(row, t, "site"), ref));
            }
            return out;
        }

        private List<EventRow> readEvents(Table t) {
            List<EventRow> out = new ArrayList<>();
            Map<String, SourceRef> seen = new HashMap<>();
            for (Row row : dataRows(t, SHEET_EVENTS)) {
                String eventId = requiredText(row, t, SHEET_EVENTS, "event_id");
                String caseId = requiredText(row, t, SHEET_EVENTS, "case_id");
                String activity = requiredText(row, t, SHEET_EVENTS, "activity");
                String lifecycle = requiredText(row, t, SHEET_EVENTS, "lifecycle");
                Stamp ts = timestamp(row, t, SHEET_EVENTS, "timestamp");
                Integer step = integer(row, t, SHEET_EVENTS, "step_instance");
                SourceRef ref = ref(SHEET_EVENTS, row);
                if (step != null && step < 1) {
                    issues.add(new IntakeIssue(Severity.WARNING, "STEP_INSTANCE_NOT_POSITIVE", ref, "step_instance",
                            "step_instance " + step + " is below 1"));
                }
                duplicate(seen, eventId, ref, "DUPLICATE_EVENT_ID", "event_id");
                if (lifecycle != null && !lifecycle.equalsIgnoreCase("Start") && !lifecycle.equalsIgnoreCase("Complete")) {
                    issues.add(new IntakeIssue(Severity.ERROR, "UNKNOWN_LIFECYCLE", ref, "lifecycle",
                            "Lifecycle '" + lifecycle + "' is neither Start nor Complete"));
                }
                out.add(new EventRow(eventId, caseId, activity, lifecycle, ts.value(), ts.raw(),
                        text(row, t, "actor_id"), text(row, t, "department"), text(row, t, "system"), step, ref));
            }
            return out;
        }

        private List<SopRow> readSop(Table t) {
            List<SopRow> out = new ArrayList<>();
            for (Row row : dataRows(t, SHEET_SOP)) {
                out.add(new SopRow(requiredText(row, t, SHEET_SOP, "route"), integer(row, t, SHEET_SOP, "sequence"),
                        requiredText(row, t, SHEET_SOP, "activity"), requiredText(row, t, SHEET_SOP, "control"),
                        ref(SHEET_SOP, row)));
            }
            return out;
        }

        private List<Employee> readEmployees(Table t) {
            List<Employee> out = new ArrayList<>();
            Map<String, SourceRef> seen = new HashMap<>();
            for (Row row : dataRows(t, SHEET_EMPLOYEES)) {
                String id = requiredText(row, t, SHEET_EMPLOYEES, "actor_id");
                SourceRef ref = ref(SHEET_EMPLOYEES, row);
                duplicate(seen, id, ref, "DUPLICATE_ACTOR_ID", "actor_id");
                out.add(new Employee(id, text(row, t, "department"), text(row, t, "role"), text(row, t, "site"), ref));
            }
            return out;
        }

        private List<PolicyRow> readPolicies(Table t) {
            List<PolicyRow> out = new ArrayList<>();
            for (Row row : dataRows(t, SHEET_POLICIES)) {
                out.add(new PolicyRow(requiredText(row, t, SHEET_POLICIES, "rule"),
                        requiredText(row, t, SHEET_POLICIES, "description"), ref(SHEET_POLICIES, row)));
            }
            return out;
        }

        private List<ReadmeRow> readReadme(Table t) {
            Sheet sheet = t.sheet;
            List<ReadmeRow> out = new ArrayList<>();
            if (sheet.getLastRowNum() + 1 > limits.maxRowsPerSheet()) {
                issues.add(new IntakeIssue(Severity.WARNING, "README_SKIPPED", null, null,
                        "Readme sheet has more than " + limits.maxRowsPerSheet() + " rows and was not read"));
                return out;
            }
            for (int i = sheet.getFirstRowNum(); i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                String a = row == null ? null : cellText(row.getCell(0));
                String b = row == null ? null : cellText(row.getCell(1));
                if (a != null || b != null) {
                    out.add(new ReadmeRow(a, b, new SourceRef(SHEET_README, i + 1)));
                    t.dataRowsRead++;
                } else {
                    blanks.merge(SHEET_README, 1, Integer::sum);
                    t.blankRefs.add(i + 1);
                }
            }
            return out;
        }

        // ---- cross-sheet checks ----

        private void crossChecks(List<CaseRow> cases, List<EventRow> events, List<Employee> employees, boolean haveEmployees) {
            Set<String> caseIds = new HashSet<>();
            for (CaseRow c : cases) {
                if (c.caseId() != null) {
                    caseIds.add(c.caseId());
                }
            }
            Set<String> actorIds = new HashSet<>();
            for (Employee e : employees) {
                if (e.actorId() != null) {
                    actorIds.add(e.actorId());
                }
            }
            for (EventRow e : events) {
                if (e.caseId() != null && !caseIds.contains(e.caseId())) {
                    issues.add(new IntakeIssue(Severity.ERROR, "EVENT_UNKNOWN_CASE", e.ref(), "case_id",
                            "Event refers to case '" + e.caseId() + "' which is not in the Cases sheet"));
                }
                if (haveEmployees && e.actorId() != null && !actorIds.contains(e.actorId())) {
                    issues.add(new IntakeIssue(Severity.WARNING, "EVENT_UNKNOWN_ACTOR", e.ref(), "actor_id",
                            "Event refers to actor '" + e.actorId() + "' which is not in the Employees sheet"));
                }
            }
        }
    }
}
