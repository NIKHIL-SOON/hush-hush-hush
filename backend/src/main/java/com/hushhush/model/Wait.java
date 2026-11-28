package com.hushhush.model;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * P2 waiting time for one step. from/to are the exact timestamps; seconds is exact; minutes = seconds / 60
 * truncated toward zero (Duration.toMinutes). Both are signed and never clamped. firstWait waits start at
 * Cases.opened_at; later waits start at the Complete of the IMMEDIATELY previous step in CaseBuilder order.
 * A wait that cannot be computed is an ExcludedWait, not a Wait.
 */
public record Wait(String caseId, int stepInstance, String activity, WaitFromKind fromKind,
                   LocalDateTime from, LocalDateTime to, long seconds, long minutes,
                   boolean firstWait, Set<WaitFlag> flags, List<SourceRef> refs) {
    public Wait {
        flags = flags == null ? Set.of() : Set.copyOf(flags);
        refs = refs == null ? List.of() : List.copyOf(refs);
    }
}
