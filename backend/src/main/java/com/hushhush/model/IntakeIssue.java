package com.hushhush.model;

/**
 * One problem found while reading a workbook. {@code ref} is null for workbook-level issues;
 * {@code column} is null when the issue concerns the whole row.
 */
public record IntakeIssue(Severity severity, String code, SourceRef ref, String column, String message) {}
