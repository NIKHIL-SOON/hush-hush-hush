package com.hushhush.explain.nvidia;

import java.util.Map;

/**
 * The ONLY data the model ever sees: derived, already-computed facts about one finding.
 * No raw workbook rows. Keys are fact ids the answer must cite, values are short display strings.
 * (Interface proposal: Explanation developer's finding type adapts to this; ids must be unique across datasets,
 * so scopeId = datasetId + ":" + findingId.)
 */
public record FactBundle(String scopeId, String kind, Map<String, String> facts) {
    public FactBundle {
        facts = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(facts)); // keeps caller's deterministic order
    }
}
