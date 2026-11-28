package com.hushhush.model;

/** A row of the Readme sheet (label in column A, text in column B). Kept as context only. */
public record ReadmeRow(String label, String text, SourceRef ref) {}
