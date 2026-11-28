package com.hushhush.model;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-run finding id source. Ids are "STAGE:KIND:00001" (counter per stage and kind, in the producer's deterministic
 * output order), so there is no delimiter or null-text problem and a rerun on the same content gives the same ids.
 * Create one per stage per analysis run; not thread-safe.
 */
public final class FindingIds {
    private final Map<String, Integer> counters = new HashMap<>();

    public String next(String stage, String kind) {
        String key = stage + ":" + kind;
        int n = counters.merge(key, 1, Integer::sum);
        return key + ":" + String.format("%05d", n);
    }
}
