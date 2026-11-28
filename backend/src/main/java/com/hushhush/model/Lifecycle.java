package com.hushhush.model;

import java.util.Locale;

/** One shared reading of the raw lifecycle text. The raw value stays on EventRow; this never mutates it. */
public enum Lifecycle {
    START, COMPLETE, UNKNOWN;

    public static Lifecycle of(String raw) {
        if (raw == null) return UNKNOWN;
        String s = raw.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        if (s.equals("start")) return START;
        if (s.equals("complete")) return COMPLETE;
        return UNKNOWN;
    }
}
