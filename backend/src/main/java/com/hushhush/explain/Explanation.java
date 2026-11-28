package com.hushhush.explain;

import java.util.List;
import java.util.Objects;

/** Structured result. source is DETERMINISTIC or MODEL. caveats always include the unknowns. */
public record Explanation(String runId, String datasetId, String findingId, String summary,
                          List<String> evidenceLines, List<String> caveats, Source source) {
    public enum Source { DETERMINISTIC, MODEL }
    public Explanation {
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(source, "source");
        evidenceLines = evidenceLines == null ? List.of() : List.copyOf(evidenceLines);
        caveats = caveats == null ? List.of() : List.copyOf(caveats);
    }
}
