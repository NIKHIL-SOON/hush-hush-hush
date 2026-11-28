package com.hushhush.engine;

import com.hushhush.model.CaseRow;
import com.hushhush.model.EventRow;
import java.util.List;

/**
 * Cases are in Cases-sheet order, then ids seen only in Event_Log in first-seen order.
 * Conservation: every EventRow appears exactly once across steps[].start, steps[].complete, steps[].extraEvents,
 * BuiltCase.unpairable and caselessEvents. Every CaseRow appears exactly once across BuiltCase.caseRow,
 * extraCaseRows and unkeyedCaseRows.
 */
public record BuildResult(List<BuiltCase> cases, List<EventRow> caselessEvents,
                          List<CaseRow> unkeyedCaseRows, List<PairingIssue> issues) {
    public BuildResult {
        cases = cases == null ? List.of() : List.copyOf(cases);
        caselessEvents = caselessEvents == null ? List.of() : List.copyOf(caselessEvents);
        unkeyedCaseRows = unkeyedCaseRows == null ? List.of() : List.copyOf(unkeyedCaseRows);
        issues = issues == null ? List.of() : List.copyOf(issues);
    }
}
