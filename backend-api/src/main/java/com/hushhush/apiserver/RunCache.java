package com.hushhush.apiserver;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** In-memory cache of results. Key = runId + "|" + sourceName, so a stale filename is never shown for another upload. */
public final class RunCache {
    private final int max;
    private final Map<String, Map<String, Object>> byKey;
    private final Map<String, String> latestKeyByRun = new LinkedHashMap<>();

    public RunCache(int max) {
        this.max = max;
        this.byKey = new LinkedHashMap<>(16, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Map<String, Object>> e) { return size() > RunCache.this.max; }
        };
    }

    public synchronized void put(String runId, String sourceName, Map<String, Object> result) {
        String key = runId + "|" + sourceName;
        byKey.put(key, result);
        latestKeyByRun.put(runId, key);
    }

    public synchronized Optional<Map<String, Object>> get(String runId, String sourceName) {
        String key = sourceName != null ? runId + "|" + sourceName : latestKeyByRun.get(runId);
        return key == null ? Optional.empty() : Optional.ofNullable(byKey.get(key));
    }
}
