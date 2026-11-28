package com.hushhush.engine;

import com.hushhush.model.CaseRow;
import com.hushhush.model.EventRow;
import java.util.List;

/**
 * A reconstructed case. caseRow is the first Cases row for this id (null if the id is only in Event_Log);
 * extraCaseRows holds further Cases rows with the same id. steps are in time order (start, else complete),
 * ties by stepInstance, then source row. unpairable holds this case's events that cannot be keyed
 * (missing step_instance or timestamp, unknown lifecycle).
 */
public record BuiltCase(String caseId, CaseRow caseRow, List<CaseRow> extraCaseRows,
                        List<StepInstance> steps, List<EventRow> unpairable) {
    public BuiltCase {
        extraCaseRows = extraCaseRows == null ? List.of() : List.copyOf(extraCaseRows);
        steps = steps == null ? List.of() : List.copyOf(steps);
        unpairable = unpairable == null ? List.of() : List.copyOf(unpairable);
    }
}
