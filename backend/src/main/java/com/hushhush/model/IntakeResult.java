package com.hushhush.model;

import java.util.List;
import java.util.Map;

/**
 * Result of reading one workbook: the raw data, every issue found, and how many fully blank rows
 * were skipped per sheet. Rows with issues are kept in the data so nothing is silently dropped.
 */
public record IntakeResult(RawWorkbook workbook, List<IntakeIssue> issues, Map<String, Integer> blankRowsSkipped) {
    public long errorCount() {
        return issues.stream().filter(i -> i.severity() == Severity.ERROR).count();
    }
}
