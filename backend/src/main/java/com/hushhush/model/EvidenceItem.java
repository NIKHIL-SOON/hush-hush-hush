package com.hushhush.model;

import java.util.List;

/**
 * One fact behind a finding: label, value as computed (with unit and definition inside the value text),
 * and where it came from. Values must be person-free: no employee names or actor ids (they can reach a model).
 */
public record EvidenceItem(String label, String value, List<SourceRef> refs) {
    public EvidenceItem {
        refs = refs == null ? List.of() : List.copyOf(refs);
    }
}
