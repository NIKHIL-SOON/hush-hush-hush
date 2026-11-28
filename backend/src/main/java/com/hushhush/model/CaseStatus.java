package com.hushhush.model;

import java.util.Locale;

/**
 * One shared reading of Cases.status for Conformance and Timing. Trimmed, case-insensitive.
 * UNRECOGNISED is neither complete nor in progress: callers treat it as not complete (P4) and Conformance
 * reports a STATUS_UNRECOGNISED finding (verdict UNKNOWN). Timing raises nothing.
 */
public enum CaseStatus {
    COMPLETED, IN_PROGRESS, UNRECOGNISED;

    public static CaseStatus of(String raw) {
        if (raw == null) return UNRECOGNISED;
        String s = raw.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        if (s.equals("completed")) return COMPLETED;
        if (s.equals("in progress")) return IN_PROGRESS;
        return UNRECOGNISED;
    }
}
