package com.hushhush.model;

import java.util.List;
import java.util.Map;

/**
 * A finding from Conformance or Timing. kind is a String code owned by the producing stage
 * (constants in ConformanceKinds / TimingKinds); the explainer has a generic fallback for unknown codes.
 * findingId: use FindingIds.next(stage, kind) so it never needs escaping and never collides inside a run.
 * labels are producer labels (for example "control", "routeMatched", "waitVariant"); the explain mapper
 * always sets labels["verdict"] itself from verdict(), so a producer cannot override it.
 * caseId and activity may be null (case-less events, case-level findings).
 */
public record Finding(String findingId, String stage, String caseId, String kind, Verdict verdict,
                      String activity, List<EvidenceItem> evidence, List<String> unknowns,
                      Map<String, String> labels, List<SourceRef> refs) {
    public Finding {
        if (findingId == null || stage == null || kind == null || verdict == null)
            throw new IllegalArgumentException("findingId, stage, kind and verdict are required");
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
        unknowns = unknowns == null ? List.of() : List.copyOf(unknowns);
        labels = labels == null ? Map.of() : Map.copyOf(labels);
        refs = refs == null ? List.of() : List.copyOf(refs);
    }
}
