package com.hushhush.explain;

import com.hushhush.model.EvidenceItem;
import com.hushhush.model.SourceRef;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * What the explainer is given, built mechanically from an engine Finding.
 * runId identifies one analysis (e.g. content hash of the workbook bytes), datasetId the workbook,
 * findingId is unique inside a run+dataset. kind is the engine's code (Finding kind name).
 * labels carry verdict (DEVIATION|INVESTIGATE|UNKNOWN|INCOMPLETE|INFO), waitVariant, longestIncludesFirst, etc.
 * unknowns are things the data cannot tell us; they are always shown and never asserted away.
 */
public record ExplainInput(String runId, String datasetId, String findingId, String kind, String caseId,
                           List<EvidenceItem> evidence, Map<String, String> labels, List<String> unknowns) {
    public ExplainInput {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(datasetId, "datasetId");
        Objects.requireNonNull(findingId, "findingId");
        Objects.requireNonNull(kind, "kind");
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
        labels = labels == null ? Map.of() : Map.copyOf(labels);
        unknowns = unknowns == null ? List.of() : List.copyOf(unknowns);
    }

    /** Identity: unique across runs, datasets and findings. Length-prefixed, so no field value can imitate a boundary. */
    public String key() {
        StringBuilder sb = new StringBuilder();
        field(sb, runId);
        field(sb, datasetId);
        field(sb, findingId);
        return sb.toString();
    }

    /**
     * Content key for reusing model text: SHA-256 over an unambiguous canonical encoding of kind, labels
     * (sorted by key), evidence (label, value, refs) and unknowns. Every string is written as
     * "S" + UTF-8 byte length + ":" + text (null as "N"), and every list/map is preceded by its count, so two
     * different inputs can never produce the same byte stream. Excludes runId/datasetId/findingId/caseId on
     * purpose. The model-text cache owner must add model name and prompt version itself. Not an identity.
     */
    public String contentKey() {
        StringBuilder sb = new StringBuilder();
        field(sb, kind);
        sb.append('L').append(labels.size()).append(';');
        new TreeMap<>(labels).forEach((k, v) -> { field(sb, k); field(sb, v); });
        sb.append('E').append(evidence.size()).append(';');
        for (EvidenceItem e : evidence) {
            field(sb, e.label());
            field(sb, e.value());
            sb.append('R').append(e.refs().size()).append(';');
            for (SourceRef r : e.refs()) { field(sb, r.sheet()); sb.append(r.row()).append(';'); }
        }
        sb.append('U').append(unknowns.size()).append(';');
        for (String u : unknowns) field(sb, u);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void field(StringBuilder sb, String s) {
        if (s == null) { sb.append("N;"); return; }
        sb.append('S').append(s.getBytes(StandardCharsets.UTF_8).length).append(':').append(s).append(';');
    }
}
