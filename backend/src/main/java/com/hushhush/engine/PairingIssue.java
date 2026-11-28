package com.hushhush.engine;

import com.hushhush.model.Severity;
import com.hushhush.model.SourceRef;
import java.util.List;

/** A reconstruction anomaly. Nothing is dropped because of it; refs point at the source rows involved. */
public record PairingIssue(Code code, String caseId, Integer stepInstance, List<SourceRef> refs, String message) {
    public PairingIssue {
        if (code == null) throw new IllegalArgumentException("code is required");
        refs = refs == null ? List.of() : List.copyOf(refs);
    }

    public enum Code {
        MISSING_KEY(Severity.WARNING),            // case_id, step_instance or timestamp missing/unparseable
        UNKNOWN_LIFECYCLE(Severity.WARNING),      // lifecycle is neither Start nor Complete (model.Lifecycle)
        EVENT_UNKNOWN_CASE(Severity.WARNING),     // case_id not in Cases
        DUPLICATE_START(Severity.WARNING),
        DUPLICATE_COMPLETE(Severity.WARNING),
        MISSING_START(Severity.WARNING),
        MISSING_COMPLETE(Severity.WARNING),
        COMPLETE_BEFORE_START(Severity.WARNING),
        ACTIVITY_MISMATCH(Severity.WARNING),
        DUPLICATE_CASE(Severity.WARNING),         // same case_id on several Cases rows
        UNKEYED_CASE_ROW(Severity.WARNING),       // Cases row with no case_id
        STEP_ORDER_MISMATCH(Severity.INFO);       // stepInstance order differs from time order

        private final Severity severity;
        Code(Severity severity) { this.severity = severity; }
        public Severity severity() { return severity; }
    }
}
