package com.hushhush.model;

import java.util.List;

public record ExcludedWait(String caseId, int stepInstance, ExclusionReason reason, List<SourceRef> refs) {
    public ExcludedWait { refs = refs == null ? List.of() : List.copyOf(refs); }
}
