package com.hushhush.engine;

import com.hushhush.model.Finding;
import com.hushhush.model.Verdict;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * findings: only non-conforming, unknown, incomplete or lead findings. A conforming case has no finding.
 * caseVerdicts: one entry per Cases row that has a case_id, in Cases-sheet order. Aggregation, worst first:
 * DEVIATION, UNKNOWN, INVESTIGATE, INCOMPLETE, CONFORMS. Nothing else is derived from the findings.
 * routeAssessments: by case_id, the comparison with every permitted route, present only for a Completed case that
 * has more than one permitted route and matches none of them exactly. Absent for every other case. The map, its
 * lists and each RouteAssessment are copied on construction and unmodifiable; insertion order is kept.
 */
public record ConformanceResult(List<Finding> findings, Map<String, Verdict> caseVerdicts,
                                Map<String, List<RouteAssessment>> routeAssessments) {
    public ConformanceResult {
        findings = findings == null ? List.of() : List.copyOf(findings);
        caseVerdicts = caseVerdicts == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(caseVerdicts));
        if (routeAssessments == null) {
            routeAssessments = Map.of();
        } else {
            Map<String, List<RouteAssessment>> copy = new LinkedHashMap<>();
            for (Map.Entry<String, List<RouteAssessment>> e : routeAssessments.entrySet()) {
                copy.put(e.getKey(), e.getValue() == null ? List.of() : List.copyOf(e.getValue()));
            }
            routeAssessments = java.util.Collections.unmodifiableMap(copy);
        }
    }

    public ConformanceResult(List<Finding> findings, Map<String, Verdict> caseVerdicts) {
        this(findings, caseVerdicts, Map.of());
    }
}
