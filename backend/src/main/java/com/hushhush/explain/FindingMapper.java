package com.hushhush.explain;

import com.hushhush.model.Finding;
import java.util.LinkedHashMap;
import java.util.Map;

/** Mechanical Finding to ExplainInput mapping. No wording logic here. Written against CONTRACTS-v2 section 5. */
public final class FindingMapper {
    private FindingMapper() {}

    public static ExplainInput toInput(String runId, String datasetId, Finding f) {
        Map<String, String> labels = new LinkedHashMap<>();
        if (f.labels() != null) labels.putAll(f.labels());
        labels.put("verdict", f.verdict().name());          // always set from the Finding, never from producer labels
        if (f.activity() != null) labels.putIfAbsent("activity", f.activity());
        return new ExplainInput(runId, datasetId, f.findingId(), f.kind(), f.caseId(),
                f.evidence(), labels, f.unknowns());
    }
}
