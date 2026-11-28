package com.hushhush.engine;

import com.hushhush.model.EvidenceItem;
import com.hushhush.model.Finding;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Pure bridge from the typed Conformance route comparison to ordinary evidence, so explain and any model adapter
 * see every compared route without engine types. No state, no I/O, no JSON, no score logic: every number is
 * copied from the RouteAssessment. Finding is not changed; enrich returns a copy.
 *
 * Only findings whose wording depends on the closest-route basis get the comparison (MISSING_STEP, FOREIGN_STEP,
 * ORDER_DEVIATION). Each such finding carries the full comparison, so each explanation stands alone.
 * RouteAssessment holds no SourceRefs, so the comparison items have empty refs. The finding's own refs and
 * evidence are kept as they were and stay the source of truth for rows.
 */
public final class RouteEvidence {
    private RouteEvidence() {}

    public static final String LABEL_PREFIX = "Route comparison: ";
    private static final Set<String> ROUTE_BASED_KINDS = Set.of(
            ConformanceKinds.MISSING_STEP, ConformanceKinds.FOREIGN_STEP, ConformanceKinds.ORDER_DEVIATION);

    /**
     * Preferred entry point. Enriched copies of result.findings(), same order. A finding is always paired with the
     * assessments of the same ConformanceResult (one workbook), so case ids that repeat across workbooks cannot mix.
     * A null result gives an empty list.
     */
    public static List<Finding> enrich(ConformanceResult result) {
        if (result == null) return List.of();
        return enrichAll(result.findings(), result);
    }

    /**
     * Explicit pairing. The caller must pass a result from the SAME workbook as the findings: this method matches
     * on caseId only and cannot detect another workbook's result. Prefer enrich(ConformanceResult).
     * A null findings list gives an empty list; a null result returns the findings unchanged.
     */
    public static List<Finding> enrichAll(List<Finding> findings, ConformanceResult result) {
        if (findings == null) return List.of();
        List<Finding> out = new ArrayList<>(findings.size());
        for (Finding f : findings) out.add(enrich(f, result));
        return List.copyOf(out);
    }

    /**
     * Explicit pairing, same-workbook requirement as enrichAll. Applies only to findings of stage CONFORMANCE
     * with a route-based kind and a caseId that has assessments. The original evidence is kept in order, and each
     * expected comparison item that is not already present (exact label, value and refs) is appended. Returns the
     * SAME instance when nothing applies or nothing is missing; otherwise a copy with all other fields unchanged.
     * A producer item that merely shares the label prefix does not count as the comparison.
     */
    public static Finding enrich(Finding f, ConformanceResult result) {
        if (f == null) throw new IllegalArgumentException("finding required");
        if (result == null || f.caseId() == null || !ConformanceKinds.STAGE.equals(f.stage())
                || !ROUTE_BASED_KINDS.contains(f.kind())) return f;
        List<RouteAssessment> assessments = result.routeAssessments().get(f.caseId());
        if (assessments == null || assessments.isEmpty()) return f;
        List<EvidenceItem> merged = new ArrayList<>(f.evidence());
        boolean added = false;
        for (EvidenceItem expected : toEvidence(assessments)) {
            if (!merged.contains(expected)) { merged.add(expected); added = true; }
        }
        if (!added) return f;
        return new Finding(f.findingId(), f.stage(), f.caseId(), f.kind(), f.verdict(), f.activity(),
                merged, f.unknowns(), f.labels(), f.refs());
    }

    /** One item per assessed route, in the given order. Empty refs: the assessment carries none. */
    public static List<EvidenceItem> toEvidence(List<RouteAssessment> assessments) {
        List<EvidenceItem> out = new ArrayList<>();
        if (assessments == null) return out;
        for (RouteAssessment a : assessments) out.add(new EvidenceItem(LABEL_PREFIX + a.route(), describe(a), List.of()));
        return out;
    }

    static String describe(RouteAssessment a) {
        StringBuilder sb = new StringBuilder();
        sb.append(a.closest() ? "Closest permitted route by gap count. " : "Not the closest permitted route by gap count. ");
        sb.append("Score ").append(a.score()).append(" (missing steps + foreign steps + 1 if any order is reversed). ");
        sb.append(a.missing().size()).append(" missing");
        if (!a.missing().isEmpty()) {
            sb.append(" (");
            for (int i = 0; i < a.missing().size(); i++) {
                RouteAssessment.MissingStep m = a.missing().get(i);
                if (i > 0) sb.append("; ");
                sb.append(m.activity());
                if (m.control() != null && !m.control().isBlank()) sb.append(" [control: ").append(m.control()).append(']');
            }
            sb.append(')');
        }
        sb.append(", ").append(a.foreign().size()).append(" foreign");
        if (!a.foreign().isEmpty()) sb.append(" (").append(String.join("; ", a.foreign())).append(')');
        sb.append(", ").append(a.inversions().size()).append(" reversed order pair(s)");
        if (!a.inversions().isEmpty()) {
            sb.append(" (");
            for (int i = 0; i < a.inversions().size(); i++) {
                RouteAssessment.OrderPair p = a.inversions().get(i);
                if (i > 0) sb.append("; ");
                sb.append(p.observedFirst()).append(" before ").append(p.observedSecond()).append(" in the case, reversed by this route");
            }
            sb.append(')');
        }
        sb.append(". Calculated comparison, not proof of the route followed. No source rows are attached to this item; see the finding's own evidence for rows.");
        return sb.toString();
    }
}
