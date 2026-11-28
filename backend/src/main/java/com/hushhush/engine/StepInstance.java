package com.hushhush.engine;

import com.hushhush.model.EventRow;
import java.time.LocalDateTime;
import java.util.List;

/**
 * One step instance, keyed by (caseId, stepInstance). start/complete are the chosen events (null if absent).
 * extraEvents holds every other event with the same key, kept for provenance and never paired.
 * No durations here: Timing computes them.
 */
public record StepInstance(String caseId, int stepInstance, String activity,
                           EventRow start, EventRow complete,
                           List<EventRow> extraEvents, List<PairingIssue> issues) {
    public StepInstance {
        extraEvents = extraEvents == null ? List.of() : List.copyOf(extraEvents);
        issues = issues == null ? List.of() : List.copyOf(issues);
    }

    public boolean isPaired() { return start != null && complete != null; }
    public LocalDateTime startedAt() { return start == null ? null : start.timestamp(); }
    public LocalDateTime completedAt() { return complete == null ? null : complete.timestamp(); }
}
