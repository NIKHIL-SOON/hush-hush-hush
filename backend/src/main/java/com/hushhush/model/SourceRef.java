package com.hushhush.model;

/** Where a value came from: sheet name and 1-based spreadsheet row number (as shown in Excel). */
public record SourceRef(String sheet, int row) {
    @Override
    public String toString() {
        return sheet + "!row " + row;
    }
}
