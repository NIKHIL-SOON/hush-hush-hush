package com.hushhush.model;

import java.util.List;

/**
 * Per sheet that was actually read (none for an absent optional sheet). All row numbers are 1-based sheet rows,
 * the same convention as SourceRef. dataRowsRead + blankRowRefs.size() = lastRow - headerRow.
 */
public record SheetStats(String sheet, int headerRow, int dataRowsRead, List<Integer> blankRowRefs,
                         int rowsWithIssues, List<String> ignoredColumns, boolean hidden) {
    public SheetStats {
        blankRowRefs = blankRowRefs == null ? List.of() : List.copyOf(blankRowRefs);
        ignoredColumns = ignoredColumns == null ? List.of() : List.copyOf(ignoredColumns);
    }
}
