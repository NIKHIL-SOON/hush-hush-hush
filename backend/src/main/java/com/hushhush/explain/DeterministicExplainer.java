package com.hushhush.explain;

import com.hushhush.model.EvidenceItem;
import com.hushhush.model.SourceRef;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Template-based, no model, never throws on missing optional input. States only what the evidence shows.
 * Never names a cause or a person at fault. Activity names and numbers come from input, none are hardcoded.
 * Wording depends on labels["verdict"] first, then on kind. Unknown kinds get a neutral generic sentence.
 */
public final class DeterministicExplainer implements Explainer {

    @Override
    public Explanation explain(ExplainInput in) {
        String subject = in.caseId() == null || in.caseId().isBlank() ? "this item" : "case " + in.caseId();
        String verdict = in.labels().getOrDefault("verdict", "");
        String summary = summarise(in, subject, verdict);
        String routeCaveat = routeCaveat(in);
        if (routeCaveat != null) summary += " " + routeCaveat;

        List<String> lines = new ArrayList<>();
        for (EvidenceItem e : in.evidence()) {
            lines.add(e.label() + ": " + e.value() + refs(e.refs()));
        }
        // Route basis: a gap count against the closest permitted route, never a claim about the route followed.
        String closest = in.labels().get("closestRoute");
        if (closest != null) {
            String count = in.labels().get("routeCount");
            lines.add("Closest permitted route by gap count: " + closest
                    + ("true".equals(in.labels().get("routeTie")) ? " (tie with another permitted route; the first permitted route is shown)" : "")
                    + (count != null ? " [" + count + " permitted routes compared]" : "")
                    + ". This is a comparison, not proof of which route was followed.");
        }
        String basis = in.labels().get("basis");
        if (basis != null && !basis.isBlank()) lines.add("Basis: " + basis);
        String variant = in.labels().get("waitVariant");
        if (variant != null) lines.add("Wait definition used: " + variant
                + ("true".equals(in.labels().get("longestIncludesFirst")) ? " (first wait included)"
                : "false".equals(in.labels().get("longestIncludesFirst")) ? " (first wait not included)" : ""));

        List<String> caveats = new ArrayList<>(in.unknowns());
        if (caveats.isEmpty()) caveats.add("The workbook does not record why this happened.");
        return new Explanation(in.runId(), in.datasetId(), in.findingId(), summary, lines, caveats,
                Explanation.Source.DETERMINISTIC);
    }

    /**
     * The inline route-basis sentence for route-dependent kinds when a closest permitted route is labelled, else null.
     * Public so any other Explainer (e.g. the model adapter) can keep the same caveat in its own summary.
     */
    public static String routeCaveat(ExplainInput in) {
        if (in.labels().containsKey("closestRoute")
                && (in.kind().equals("MISSING_STEP") || in.kind().equals("FOREIGN_STEP") || in.kind().equals("ORDER_DEVIATION"))) {
            return "This is measured against the closest permitted route by gap count, which does not show which route was followed.";
        }
        return null;
    }

    private static String summarise(ExplainInput in, String subject, String verdict) {
        // Verdict decides how strong the sentence may be.
        switch (verdict) {
            case "INVESTIGATE":
                return "For " + subject + ", the data shows a pattern worth reviewing (" + in.kind()
                        + "). The evidence deserves review; it does not establish wrongdoing.";
            case "INCOMPLETE":
                return "The data shows " + subject + " is still in progress; missing later steps are not judged as completed-case deviations ("
                        + in.kind() + ").";
            case "UNKNOWN":
                return "For " + subject + ", the workbook does not contain enough to decide (" + in.kind()
                        + "). No conclusion is drawn.";
            case "CONFORMS":
                return "For " + subject + ", the logged steps match a route the SOP permits for its authorization (" + in.kind() + ").";
            case "INFO":
                return "Note for " + subject + " (" + in.kind() + "): informational only.";
            default:
                break;
        }
        switch (in.kind()) {
            case "MISSING_STEP":
                return "For " + subject + ", the log has no entry for a step the SOP lists"
                        + (mandatory(in) ? " as Mandatory" : "") + ". The workbook does not show whether it happened outside the log.";
            case "UNAUTHORIZED_ROUTE":
                return "For " + subject + ", the steps follow a route that does not match its recorded route authorization."
                        + " The workbook has no approver authority matrix, so who may approve is not checked.";
            case "ORDER_DEVIATION":
                return "For " + subject + ", the logged step order differs from the SOP sequence.";
            case "FOREIGN_STEP":
                return "For " + subject + ", the log contains a step that is not in the SOP route.";
            case "LONG_WAIT":
                if (in.evidence().stream().noneMatch(e -> "Comparison basis".equals(e.label())))
                    return "The data flags " + subject + " (" + in.kind() + "). This is an observation from the workbook, not a judgment.";
                return "For " + subject + ", one wait is longer than the stated comparison basis. A long wait is a measurement, not a reason.";
            case "REPEATED_STEP":
                return "For " + subject + ", the same activity appears more than once under different step instances. The workbook does not say whether the repeat was justified.";
            case "PAIRING_UNRELIABLE":
                return "For " + subject + ", some Start/Complete rows could not be paired cleanly, so checks that depend on them are not reliable here.";
            case "ROUTE_UNKNOWN":
            case "STATUS_UNRECOGNISED":
                return "For " + subject + ", a recorded value is not one the analysis recognises, so no conclusion is drawn (" + in.kind() + ").";
            case "NEGATIVE_WAIT":
                return "For " + subject + ", the timestamps give a negative wait, so the logged order or times need checking.";
            case "UNPAIRED_STEP_EXCLUDED":
                return "For " + subject + ", a step without both a Start and a Complete is left out of the timing statistics.";
            default:
                return "The data flags " + subject + " (" + in.kind() + "). This is an observation from the workbook, not a judgment.";
        }
    }

    private static boolean mandatory(ExplainInput in) {
        return "Mandatory".equalsIgnoreCase(in.labels().get("control"));
    }

    private static String refs(List<SourceRef> refs) {
        if (refs.isEmpty()) return "";
        return " [" + refs.stream().map(r -> r.sheet() + " row " + r.row()).collect(Collectors.joining(", ")) + "]";
    }
}
