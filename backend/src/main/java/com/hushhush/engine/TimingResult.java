package com.hushhush.engine;

import com.hushhush.model.CaseTiming;
import com.hushhush.model.Finding;
import com.hushhush.model.WaitStats;
import java.util.List;

/**
 * Timing of ONE workbook. stats cover completed cases only unless includedOpenCases (P4), non-negative waits only.
 * excludedWaitCount counts ExcludedWait entries over all cases. findings are INFO (or optional LONG_WAIT).
 */
public record TimingResult(String sourceName, List<CaseTiming> cases, List<WaitStats> stats,
                           int excludedWaitCount, int statsCaseCount, boolean includedOpenCases,
                           List<Finding> findings) {
    public TimingResult {
        cases = cases == null ? List.of() : List.copyOf(cases);
        stats = stats == null ? List.of() : List.copyOf(stats);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
