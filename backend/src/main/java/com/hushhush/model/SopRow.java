package com.hushhush.model;

/** One SOP row. control is the workbook's own text (for example Required); intake does not interpret it. */
public record SopRow(String route, Integer sequence, String activity, String control, SourceRef ref) {}
