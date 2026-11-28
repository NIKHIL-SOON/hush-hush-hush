package com.hushhush.engine;

import com.hushhush.model.CaseRow;
import com.hushhush.model.CaseStatus;
import com.hushhush.model.EvidenceItem;
import com.hushhush.model.Finding;
import com.hushhush.model.FindingIds;
import com.hushhush.model.RawWorkbook;
import com.hushhush.model.Severity;
import com.hushhush.model.SopRow;
import com.hushhush.model.SourceRef;
import com.hushhush.model.Verdict;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Compares each reconstructed case with the SOP of its own workbook. Pure: no I/O, no shared state.
 *
 * Rules (sources: Policies P1 to P5 and the SOP sheet):
 *  - Permitted routes come from Cases.route_authorization (P3): Approved permits the Standard route and the
 *    Approved alternative route; Standard permits the Standard route only. Any other value gives ROUTE_UNKNOWN.
 *    The two names are the workbook's own route and authorization values, held in one table (AUTH_TO_ROUTES).
 *  - No followed route is inferred. A case is evaluated against each permitted route. A case that exactly matches
 *    any permitted route has no route finding. Otherwise it is a DEVIATION and the findings name the closest route
 *    (fewest gaps: missing + foreign + one for an order problem) as a heuristic only; a tie names the first permitted
 *    route and says so. When there is more than one permitted route, every route's gaps (missing with SOP control,
 *    foreign, order pairs, score) are in ConformanceResult.routeAssessments.
 *  - Missing steps are judged for Completed cases only (P4). In progress cases get INCOMPLETE_CASE. A missing step
 *    is a DEVIATION whatever its SOP control (Required or Mandatory); the control is carried as a label.
 *  - A step that exists only in a route the case may not use is UNAUTHORIZED_ROUTE (DEVIATION, P3).
 *  - Repeats are INVESTIGATE (P5). Repeats are the same activity under different step_instance values; duplicate
 *    Start/Complete events under one step_instance are a pairing matter and are never counted as repeats.
 *  - Order uses the first occurrence of each activity in CaseBuilder's time order, compared with SOP sequence.
 *  - Case verdict: worst of DEVIATION, UNKNOWN, INVESTIGATE, INCOMPLETE, CONFORMS.
 * No activity name appears in this class. Evidence never contains actor ids or names. Nothing is guessed:
 * what the workbook cannot tell is listed in each finding's unknowns.
 */
public final class ConformanceChecker {
    /** Cases.route_authorization value (lower case) to the SOP route names it permits, Standard first. */
    private static final Map<String, List<String>> AUTH_TO_ROUTES = Map.of(
            "standard", List.of("Standard"),
            "approved", List.of("Standard", "Approved alternative"));

    private static final int MAX_PAIRS_SHOWN = 5;

    private ConformanceChecker() {}

    public static ConformanceResult check(RawWorkbook wb, BuildResult built) {
        FindingIds ids = new FindingIds();
        List<Finding> findings = new ArrayList<>();
        Map<String, Verdict> verdicts = new LinkedHashMap<>();
        Map<String, List<RouteAssessment>> assessments = new LinkedHashMap<>();

        Map<String, List<SopRow>> sopByRoute = new LinkedHashMap<>();
        Map<String, String> routeName = new HashMap<>(); // lower-case key -> name as written in SOP
        for (SopRow r : wb.sop()) {
            if (r.route() == null || r.activity() == null) continue;
            String key = r.route().trim().toLowerCase(Locale.ROOT);
            routeName.putIfAbsent(key, r.route().trim());
            sopByRoute.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }
        for (List<SopRow> rows : sopByRoute.values()) {
            rows.sort(Comparator.comparing((SopRow r) -> r.sequence() == null ? Integer.MAX_VALUE : r.sequence())
                    .thenComparingInt(r -> r.ref() == null ? 0 : r.ref().row()));
        }

        Map<String, BuiltCase> builtById = new HashMap<>();
        for (BuiltCase bc : built.cases()) {
            if (bc.caseId() != null) builtById.putIfAbsent(bc.caseId(), bc);
        }

        // Cases that have events but no Cases row: no route or status to judge with.
        for (BuiltCase bc : built.cases()) {
            if (bc.caseId() != null && bc.caseRow() == null) {
                List<SourceRef> refs = new ArrayList<>();
                for (StepInstance s : bc.steps()) {
                    if (s.start() != null && s.start().ref() != null) refs.add(s.start().ref());
                    else if (s.complete() != null && s.complete().ref() != null) refs.add(s.complete().ref());
                }
                findings.add(new Finding(ids.next(ConformanceKinds.STAGE, ConformanceKinds.ROUTE_UNKNOWN),
                        ConformanceKinds.STAGE, bc.caseId(), ConformanceKinds.ROUTE_UNKNOWN, Verdict.UNKNOWN, null,
                        List.of(new EvidenceItem("Case row", "no row for this case in the Cases sheet", List.of())),
                        List.of("route authorization and status are unknown without a Cases row"),
                        Map.of(), refs));
            }
        }

        Set<String> seen = new LinkedHashSet<>();
        for (CaseRow cr : wb.cases()) {
            if (cr.caseId() == null || !seen.add(cr.caseId())) continue;
            BuiltCase bc = builtById.get(cr.caseId());
            List<Finding> caseFindings = new ArrayList<>();
            checkCase(cr, bc, sopByRoute, routeName, ids, caseFindings, assessments);
            verdicts.put(cr.caseId(), aggregate(caseFindings));
            findings.addAll(caseFindings);
        }
        return new ConformanceResult(findings, verdicts, assessments);
    }

    private static void checkCase(CaseRow cr, BuiltCase bc, Map<String, List<SopRow>> sopByRoute,
                                  Map<String, String> routeName, FindingIds ids, List<Finding> out,
                                  Map<String, List<RouteAssessment>> assessments) {
        String caseId = cr.caseId();
        List<StepInstance> steps = bc == null ? List.of() : bc.steps();
        SourceRef caseRef = cr.ref();
        List<SourceRef> caseRefs = caseRef == null ? List.of() : List.of(caseRef);

        CaseStatus status = CaseStatus.of(cr.status());
        boolean completed = status == CaseStatus.COMPLETED;
        if (status == CaseStatus.UNRECOGNISED) {
            out.add(f(ids, ConformanceKinds.STATUS_UNRECOGNISED, Verdict.UNKNOWN, caseId, null,
                    List.of(ev("Status", "Cases.status is '" + nz(cr.status()) + "', not Completed or In progress", caseRefs)),
                    List.of("whether the case is finished is unknown, so missing steps are not judged"),
                    Map.of(), caseRefs));
        }
        boolean duplicateCaseRows = bc != null && !bc.extraCaseRows().isEmpty();
        if (duplicateCaseRows) {
            List<SourceRef> refs = new ArrayList<>(caseRefs);
            for (CaseRow x : bc.extraCaseRows()) if (x.ref() != null) refs.add(x.ref());
            out.add(f(ids, ConformanceKinds.PAIRING_UNRELIABLE, Verdict.UNKNOWN, caseId, null,
                    List.of(ev("Cases rows", "the case id appears in more than one Cases row; the first row is used", refs)),
                    List.of("which Cases row is correct is not recorded"), Map.of(), refs));
        }

        // Permitted routes (P3).
        String auth = cr.routeAuthorization() == null ? "" : cr.routeAuthorization().trim().toLowerCase(Locale.ROOT);
        List<String> permittedKeys = new ArrayList<>();
        List<String> wanted = AUTH_TO_ROUTES.get(auth);
        boolean routeKnown = wanted != null;
        if (routeKnown) {
            for (String w : wanted) {
                String key = w.toLowerCase(Locale.ROOT);
                if (sopByRoute.containsKey(key)) permittedKeys.add(key);
            }
        }
        if (!routeKnown || permittedKeys.isEmpty() || !sopByRoute.containsKey(wanted.get(0).toLowerCase(Locale.ROOT))) {
            String why = !routeKnown
                    ? "route_authorization is '" + nz(cr.routeAuthorization()) + "', which is not a value the check can map to a SOP route"
                    : "the SOP sheet has no rows for the permitted route";
            out.add(f(ids, ConformanceKinds.ROUTE_UNKNOWN, Verdict.UNKNOWN, caseId, null,
                    List.of(ev("Route", why, caseRefs)),
                    List.of("which SOP route applies is unknown, so steps are not compared"), Map.of(), caseRefs));
            // Repeats do not depend on the route.
            addRepeats(ids, caseId, steps, out);
            if (!completed && status == CaseStatus.IN_PROGRESS) addIncomplete(ids, caseId, caseRefs, out);
            return;
        }

        // Observed activities in time order, first occurrence only. Steps without an activity are skipped.
        Map<String, List<StepInstance>> byActivity = new LinkedHashMap<>();
        boolean unreliable = bc != null && !bc.unpairable().isEmpty();
        List<SourceRef> unreliableRefs = new ArrayList<>();
        for (StepInstance s : steps) {
            if (s.issues().stream().anyMatch(i -> i.code().severity() != Severity.INFO) || s.start() == null || s.complete() == null) {
                unreliable = true;
                unreliableRefs.addAll(stepRefs(s));
            }
            if (s.activity() == null) continue;
            byActivity.computeIfAbsent(s.activity().trim(), k -> new ArrayList<>()).add(s);
        }
        if (bc != null) for (var e : bc.unpairable()) if (e.ref() != null) unreliableRefs.add(e.ref());
        List<String> observed = new ArrayList<>(byActivity.keySet());

        // Activities of every SOP route, to tell "other route" from "unknown to the SOP".
        Set<String> inPermitted = new LinkedHashSet<>();
        for (String k : permittedKeys) for (SopRow r : sopByRoute.get(k)) inPermitted.add(r.activity().trim());
        Set<String> inAnySop = new LinkedHashSet<>();
        for (List<SopRow> rows : sopByRoute.values()) for (SopRow r : rows) inAnySop.add(r.activity().trim());

        // Unauthorized route (P3): step only in a route the case may not use. Independent of status.
        for (String act : observed) {
            if (inAnySop.contains(act) && !inPermitted.contains(act)) {
                List<SourceRef> refs = refsOf(byActivity.get(act));
                out.add(f(ids, ConformanceKinds.UNAUTHORIZED_ROUTE, Verdict.DEVIATION, caseId, act,
                        List.of(ev("Route authorization", "'" + nz(cr.routeAuthorization()) + "' (Cases.route_authorization)", caseRefs),
                                ev("Step", "the step is only in a SOP route that this authorization does not permit", refs)),
                        List.of("why the route was used is not recorded"),
                        Map.of("routeAuthorization", nz(cr.routeAuthorization())), join(caseRefs, refs)));
            }
        }

        // Evaluate every permitted route; the one with the fewest gaps is the closest (a heuristic, not a finding
        // about which route was followed).
        String bestKey = null;
        RouteEval best = null;
        boolean tie = false;
        Map<String, RouteEval> evals = new LinkedHashMap<>();
        for (String k : permittedKeys) {
            RouteEval e = evaluate(sopByRoute.get(k), observed);
            evals.put(k, e);
            if (best == null || e.score() < best.score()) {
                best = e;
                bestKey = k;
                tie = false;
            } else if (e.score() == best.score()) {
                tie = true;
            }
        }
        String bestName = routeName.get(bestKey);
        boolean multiRoute = permittedKeys.size() > 1;
        Map<String, String> routeLabel = new LinkedHashMap<>();
        routeLabel.put("closestRoute", bestName);
        routeLabel.put("routeCount", String.valueOf(permittedKeys.size()));
        if (tie) routeLabel.put("routeTie", "true");
        String tieNote = tie ? " (tied with another permitted route; the first permitted route is named here)" : "";
        String basis = " (closest by gap count; not proof of the route followed"
                + (multiRoute && best.score() > 0 ? "; every permitted route is compared in the route assessment" : "") + ")";
        if (completed && multiRoute && best.score() > 0) {
            List<RouteAssessment> list = new ArrayList<>();
            for (var en : evals.entrySet()) {
                RouteEval e = en.getValue();
                List<RouteAssessment.MissingStep> ms = new ArrayList<>();
                for (SopRow r : e.missing()) ms.add(new RouteAssessment.MissingStep(r.activity().trim(), nz(r.control())));
                List<RouteAssessment.OrderPair> ps = new ArrayList<>();
                for (String[] p : e.inversions()) ps.add(new RouteAssessment.OrderPair(p[0], p[1]));
                list.add(new RouteAssessment(routeName.get(en.getKey()), ms, e.foreign(), ps, e.score(), e.score() == best.score()));
            }
            assessments.put(caseId, list);
        }

        if (!completed) {
            if (status == CaseStatus.IN_PROGRESS) addIncomplete(ids, caseId, caseRefs, out);
            addRepeats(ids, caseId, steps, out);
            return;
        }

        // Missing steps (Completed cases only).
        for (SopRow r : best.missing()) {
            Map<String, String> labels = new LinkedHashMap<>(routeLabel);
            labels.put("control", nz(r.control()));
            List<SourceRef> refs = new ArrayList<>(caseRefs);
            if (r.ref() != null) refs.add(r.ref());
            out.add(f(ids, ConformanceKinds.MISSING_STEP, Verdict.DEVIATION, caseId, r.activity().trim(),
                    List.of(ev("SOP step", "the SOP marks this step '" + nz(r.control()) + "' on the closest permitted route '" + bestName + "'" + basis + tieNote, refs),
                            ev("Case", "the case is Completed and the log has no step with this activity", caseRefs)),
                    List.of("the workbook does not show whether the step happened outside the log"),
                    labels, refs));
        }
        // Foreign steps relative to the chosen route, not already reported as unauthorized.
        for (String act : best.foreign()) {
            boolean unauthorized = inAnySop.contains(act) && !inPermitted.contains(act);
            if (unauthorized) continue;
            boolean otherPermitted = inPermitted.contains(act);
            Verdict v = otherPermitted ? Verdict.DEVIATION : Verdict.INVESTIGATE;
            List<SourceRef> refs = refsOf(byActivity.get(act));
            out.add(f(ids, ConformanceKinds.FOREIGN_STEP, v, caseId, act,
                    List.of(ev("Step", otherPermitted
                            ? "the step belongs to another permitted route, not to the closest permitted route '" + bestName + "'" + basis + tieNote
                            : "the step is not in any SOP route", refs)),
                    List.of(otherPermitted ? "why two routes were mixed is not recorded" : "why the step was done is not recorded"),
                    routeLabel, join(caseRefs, refs)));
        }
        // Order.
        if (!best.inversions().isEmpty()) {
            if (unreliable) {
                out.add(f(ids, ConformanceKinds.PAIRING_UNRELIABLE, Verdict.UNKNOWN, caseId, null,
                        List.of(ev("Order", "step order was not judged because some Start/Complete rows could not be paired cleanly", unreliableRefs)),
                        List.of("the true order of the affected steps is unknown"), routeLabel, unreliableRefs));
            } else {
                StringBuilder sb = new StringBuilder();
                int shown = Math.min(MAX_PAIRS_SHOWN, best.inversions().size());
                for (int i = 0; i < shown; i++) {
                    if (i > 0) sb.append("; ");
                    sb.append("'").append(best.inversions().get(i)[0]).append("' first appears before '")
                      .append(best.inversions().get(i)[1]).append("' but the SOP puts it after");
                }
                if (best.inversions().size() > shown) sb.append("; and ").append(best.inversions().size() - shown).append(" more");
                List<SourceRef> refs = new ArrayList<>(caseRefs);
                for (String[] p : best.inversions()) {
                    refs.addAll(refsOf(byActivity.get(p[0])));
                    refs.addAll(refsOf(byActivity.get(p[1])));
                }
                out.add(f(ids, ConformanceKinds.ORDER_DEVIATION, Verdict.DEVIATION, caseId, null,
                        List.of(ev("Order", sb + " (closest permitted route '" + bestName + "', first occurrence of each step)" + basis + tieNote, refs)),
                        List.of("the SOP gives a sequence; it does not say whether other orders are allowed"),
                        routeLabel, dedupe(refs)));
            }
        } else if (unreliable) {
            out.add(f(ids, ConformanceKinds.PAIRING_UNRELIABLE, Verdict.UNKNOWN, caseId, null,
                    List.of(ev("Pairing", "some Start/Complete rows could not be paired cleanly; the checks above use the steps that exist", unreliableRefs)),
                    List.of("the affected steps may be recorded incompletely"), routeLabel, unreliableRefs));
        }
        addRepeats(ids, caseId, steps, out);
    }

    private static void addIncomplete(FindingIds ids, String caseId, List<SourceRef> caseRefs, List<Finding> out) {
        out.add(f(ids, ConformanceKinds.INCOMPLETE_CASE, Verdict.INCOMPLETE, caseId, null,
                List.of(ev("Status", "the case is In progress, so missing steps are not judged (P4)", caseRefs)),
                List.of("whether later steps will happen is unknown"), Map.of(), caseRefs));
    }

    private static void addRepeats(FindingIds ids, String caseId, List<StepInstance> steps, List<Finding> out) {
        Map<String, List<StepInstance>> by = new LinkedHashMap<>();
        for (StepInstance s : steps) {
            if (s.activity() == null) continue;
            by.computeIfAbsent(s.activity().trim(), k -> new ArrayList<>()).add(s);
        }
        for (var e : by.entrySet()) {
            Set<Integer> instances = new LinkedHashSet<>();
            for (StepInstance s : e.getValue()) instances.add(s.stepInstance());
            if (instances.size() < 2) continue;
            List<SourceRef> refs = refsOf(e.getValue());
            out.add(f(ids, ConformanceKinds.REPEATED_STEP, Verdict.INVESTIGATE, caseId, e.getKey(),
                    List.of(ev("Repeats", "the activity occurs under " + instances.size() + " step instances: " + instances, refs)),
                    List.of("the reason for the repeat (rework, retry, error) is not recorded",
                            "no approver authority matrix is in the workbook"),
                    Map.of("occurrences", String.valueOf(instances.size())), refs));
        }
    }

    private record RouteEval(List<SopRow> missing, List<String> foreign, List<String[]> inversions) {
        int score() { return missing.size() + foreign.size() + (inversions.isEmpty() ? 0 : 1); }
    }

    private static RouteEval evaluate(List<SopRow> route, List<String> observedFirstOrder) {
        Map<String, Integer> pos = new LinkedHashMap<>();
        Map<String, SopRow> rowOf = new LinkedHashMap<>();
        for (SopRow r : route) {
            String a = r.activity().trim();
            if (!pos.containsKey(a)) {
                pos.put(a, pos.size());
                rowOf.put(a, r);
            }
        }
        List<SopRow> missing = new ArrayList<>();
        for (var e : rowOf.entrySet()) if (!observedFirstOrder.contains(e.getKey())) missing.add(e.getValue());
        List<String> foreign = new ArrayList<>();
        List<String> inSop = new ArrayList<>();
        for (String a : observedFirstOrder) {
            if (pos.containsKey(a)) inSop.add(a); else foreign.add(a);
        }
        List<String[]> inv = new ArrayList<>();
        for (int i = 0; i < inSop.size(); i++)
            for (int j = i + 1; j < inSop.size(); j++)
                if (pos.get(inSop.get(i)) > pos.get(inSop.get(j))) inv.add(new String[]{inSop.get(i), inSop.get(j)});
        return new RouteEval(missing, foreign, inv);
    }

    private static Verdict aggregate(List<Finding> fs) {
        boolean dev = false, unk = false, inv = false, inc = false;
        for (Finding x : fs) {
            switch (x.verdict()) {
                case DEVIATION -> dev = true;
                case UNKNOWN -> unk = true;
                case INVESTIGATE -> inv = true;
                case INCOMPLETE -> inc = true;
                default -> { }
            }
        }
        if (dev) return Verdict.DEVIATION;
        if (unk) return Verdict.UNKNOWN;
        if (inv) return Verdict.INVESTIGATE;
        if (inc) return Verdict.INCOMPLETE;
        return Verdict.CONFORMS;
    }

    private static Finding f(FindingIds ids, String kind, Verdict v, String caseId, String activity,
                             List<EvidenceItem> evidence, List<String> unknowns, Map<String, String> labels,
                             List<SourceRef> refs) {
        return new Finding(ids.next(ConformanceKinds.STAGE, kind), ConformanceKinds.STAGE, caseId, kind, v,
                activity, evidence, unknowns, labels, refs);
    }

    private static EvidenceItem ev(String label, String value, List<SourceRef> refs) {
        return new EvidenceItem(label, value, refs);
    }

    private static List<SourceRef> stepRefs(StepInstance s) {
        List<SourceRef> r = new ArrayList<>();
        if (s.start() != null && s.start().ref() != null) r.add(s.start().ref());
        if (s.complete() != null && s.complete().ref() != null) r.add(s.complete().ref());
        for (var e : s.extraEvents()) if (e.ref() != null) r.add(e.ref());
        return r;
    }

    private static List<SourceRef> refsOf(List<StepInstance> steps) {
        List<SourceRef> r = new ArrayList<>();
        if (steps != null) for (StepInstance s : steps) r.addAll(stepRefs(s));
        return r;
    }

    private static List<SourceRef> join(List<SourceRef> a, List<SourceRef> b) {
        List<SourceRef> r = new ArrayList<>(a);
        r.addAll(b);
        return dedupe(r);
    }

    private static List<SourceRef> dedupe(List<SourceRef> in) {
        return new ArrayList<>(new LinkedHashSet<>(in));
    }

    private static String nz(String s) { return s == null ? "" : s.trim(); }
}
