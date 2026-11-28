package com.hushhush.model;

import java.util.List;
import java.util.Map;

/**
 * Result of reading one workbook: the raw data, every issue found, and how many fully blank rows
 * were skipped per sheet. Rows with issues are kept in the data so nothing is silently dropped.
 * contentSha256 is the lowercase hex SHA-256 of the exact file bytes read (null only from the legacy constructor);
 * it is the run identity (runId). blankRowsSkipped must equal the sizes of the blankRowRefs in sheets.
 */
public record IntakeResult(RawWorkbook workbook, List<IntakeIssue> issues, Map<String, Integer> blankRowsSkipped,
                           List<SheetStats> sheets, String contentSha256) {
    public IntakeResult {
        issues = issues == null ? List.of() : List.copyOf(issues);
        blankRowsSkipped = blankRowsSkipped == null ? Map.of() : Map.copyOf(blankRowsSkipped);
        sheets = sheets == null ? List.of() : List.copyOf(sheets);
    }

    /** Legacy constructor: keeps current callers and tests compiling. */
    public IntakeResult(RawWorkbook workbook, List<IntakeIssue> issues, Map<String, Integer> blankRowsSkipped) {
        this(workbook, issues, blankRowsSkipped, List.of(), null);
    }

    public long errorCount() {
        return issues.stream().filter(i -> i.severity() == Severity.ERROR).count();
    }
}
