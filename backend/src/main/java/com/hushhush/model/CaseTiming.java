package com.hushhush.model;

import java.util.List;

/**
 * Per-case timing. Every variant is kept and labelled; none of the elapsed variants is "processing vs waiting".
 * statusText is Cases.status as read (null if no Cases row); completedCase = CaseStatus.of(statusText) == COMPLETED.
 * Elapsed values are minutes (null when not computable). longest waits are whole Wait objects so refs survive;
 * null when the case has no (included) wait of that kind.
 */
public record CaseTiming(String caseId, String statusText, boolean completedCase,
                         List<Wait> waits, List<ExcludedWait> excluded,
                         Wait firstWait,
                         Long elapsedOpenedToLastComplete, Long elapsedFirstStartToLastComplete,
                         long totalWaitAllMinutes, long totalWaitLaterOnlyMinutes,
                         Wait longestWaitIncludingFirst, Wait longestWaitExcludingFirst) {
    public CaseTiming {
        waits = waits == null ? List.of() : List.copyOf(waits);
        excluded = excluded == null ? List.of() : List.copyOf(excluded);
    }
}
