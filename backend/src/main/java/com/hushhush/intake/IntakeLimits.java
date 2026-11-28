package com.hushhush.intake;

/** Safety limits applied before and during reading. Exceeding one stops intake with an IntakeException. */
public record IntakeLimits(long maxFileBytes, int maxRowsPerSheet, int maxColumns) {
    public static final IntakeLimits DEFAULT = new IntakeLimits(10L * 1024 * 1024, 50_000, 64);
}
