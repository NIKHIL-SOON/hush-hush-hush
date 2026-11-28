package com.hushhush.apiserver;

import com.hushhush.model.Finding;
import com.hushhush.model.WaitStats;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Deterministic facts about one cached run, for a question about the whole run. Every number is counted here from the
 * engine's own results; the model is never asked to calculate. Included: totals, verdict and finding counts, the top activities
 * behind missing-step findings, workbook-level wait statistics, and one coverage fact that says what is left out. Not included:
 * case ids, employee or department names, per-case details, workbook rows. Activity names are workbook text and do leave the process.
 */
final class RunFacts {
    static final int TOP_ACTIVITIES = 10;
    static final int MAX_ACTIVITY_NAME = 80;
    private static final List<String> VERDICTS = List.of("CONFORMS", "DEVIATION", "INVESTIGATE", "UNKNOWN", "INCOMPLETE");

    private RunFacts() {}

    @SuppressWarnings("unchecked")
    static Map<String, String> build(Map<String, Object> run) {
        Map<String, String> f = new LinkedHashMap<>();
        Object sm = run.get("summary");
        if (sm instanceof Map<?, ?> s) {
            put(f, "s_total", "Total cases in the workbook", s.get("totalCases"));
            put(f, "s_done", "Completed cases", s.get("completedCases"));
            put(f, "s_open", "Open (in progress) cases", s.get("openCases"));
            put(f, "s_caseless", "Events without a case id", s.get("caselessEvents"));
            put(f, "s_excluded", "Waits left out of the timing statistics", s.get("excludedWaits"));
        }
        // verdict counts per case
        Map<String, Integer> verdicts = new TreeMap<>();
        for (String v : VERDICTS) verdicts.put(v, 0);
        if (run.get("cases") instanceof List<?> cases)
            for (Object o : cases)
                if (o instanceof Map<?, ?> c && c.get("conformanceVerdict") != null) verdicts.merge(String.valueOf(c.get("conformanceVerdict")), 1, Integer::sum);
        int verdictSum = 0;
        for (int n : verdicts.values()) verdictSum += n;
        if (run.get("summary") instanceof Map<?, ?> sm2 && sm2.get("totalCases") instanceof Number tc)
            f.put("s_noverdict", "Cases without a conformance verdict = " + (tc.intValue() - verdictSum));
        for (var e : verdicts.entrySet()) f.put("v_" + e.getKey(), "Cases with conformance verdict " + e.getKey() + " = " + e.getValue());
        // conformance findings per kind
        Map<String, Integer> perKind = new TreeMap<>();
        Map<String, Set<String>> casesPerKind = new TreeMap<>();
        Map<String, Set<String>> missingByActivity = new TreeMap<>();
        Map<String, Set<String>> repeatedByActivity = new TreeMap<>();
        int conformanceFindings = 0;
        if (run.get("conformance") instanceof Map<?, ?> cm && cm.get("findings") instanceof List<?> l)
            for (Object o : l) {
                if (!(o instanceof Finding fd)) continue;
                conformanceFindings++;
                perKind.merge(fd.kind(), 1, Integer::sum);
                if (fd.caseId() != null) casesPerKind.computeIfAbsent(fd.kind(), k -> new HashSet<>()).add(fd.caseId());
                if ("MISSING_STEP".equals(fd.kind()) && fd.activity() != null && fd.caseId() != null)
                    missingByActivity.computeIfAbsent(fd.activity(), k -> new HashSet<>()).add(fd.caseId());
                if ("REPEATED_STEP".equals(fd.kind()) && fd.activity() != null && fd.caseId() != null)
                    repeatedByActivity.computeIfAbsent(fd.activity(), k -> new HashSet<>()).add(fd.caseId());
            }
        f.put("k_total", "Conformance findings in total = " + conformanceFindings);
        for (var e : perKind.entrySet())
            f.put("k_" + e.getKey(), "Conformance findings of kind " + e.getKey() + " = " + e.getValue() + ", in " + casesPerKind.getOrDefault(e.getKey(), Set.of()).size() + " distinct cases");
        int timing = run.get("findings") instanceof List<?> tl ? tl.size() : 0;
        f.put("t_findings", "Timing findings = " + timing);
        // top activities behind missing-step findings
        List<Map.Entry<String, Set<String>>> acts = new ArrayList<>();
        int skippedLong = 0;
        for (var e : missingByActivity.entrySet()) {
            if (e.getKey().codePointCount(0, e.getKey().length()) > MAX_ACTIVITY_NAME) { skippedLong++; continue; }
            acts.add(e);
        }
        acts.sort((a, b) -> a.getValue().size() != b.getValue().size() ? b.getValue().size() - a.getValue().size() : a.getKey().compareTo(b.getKey()));
        int shown = Math.min(TOP_ACTIVITIES, acts.size());
        for (int i = 0; i < shown; i++)
            f.put("a_" + (i + 1), "Activity '" + acts.get(i).getKey().replace('\'', '`') + "' is a missing step in " + acts.get(i).getValue().size() + " cases");
        // top activities behind repeated-step findings
        int repShown = topActivities(f, "rp_", "has a repeated step in", repeatedByActivity);
        // recorded route authorization per case (the workbook's own column, not which route a case followed)
        Map<String, Integer> auth = new TreeMap<>();
        if (run.get("cases") instanceof List<?> cs)
            for (Object o : cs)
                if (o instanceof Map<?, ?> c && c.get("routeAuthorization") != null) auth.merge(String.valueOf(c.get("routeAuthorization")), 1, Integer::sum);
        List<Map.Entry<String, Integer>> authList = new ArrayList<>();
        for (var e : auth.entrySet()) if (e.getKey().codePointCount(0, e.getKey().length()) <= MAX_ACTIVITY_NAME) authList.add(e);
        authList.sort((x, y) -> !x.getValue().equals(y.getValue()) ? y.getValue() - x.getValue() : x.getKey().compareTo(y.getKey()));
        int raShown = Math.min(5, authList.size());
        for (int i = 0; i < raShown; i++)
            f.put("ra_" + (i + 1), "Cases whose recorded route authorization is '" + authList.get(i).getKey().replace('\'', '`') + "' = " + authList.get(i).getValue());
        // per-activity wait statistics: the 5 activities with the highest median LATER_WAIT (at least 10 waits each)
        List<WaitStats> byAct = new ArrayList<>();
        if (run.get("waitStats") instanceof List<?> ws2)
            for (Object o : ws2)
                if (o instanceof WaitStats w && "ACTIVITY".equals(w.groupKind()) && w.kind().name().equals("LATER_WAIT") && w.n() >= 10
                        && w.group() != null && w.group().codePointCount(0, w.group().length()) <= MAX_ACTIVITY_NAME) byAct.add(w);
        byAct.sort((a, b) -> Double.compare(b.median(), a.median()) != 0 ? Double.compare(b.median(), a.median()) : a.group().compareTo(b.group()));
        int waQualify = byAct.size();
        for (int i = 0; i < Math.min(5, byAct.size()); i++) {
            WaitStats w = byAct.get(i);
            f.put("wa_" + (i + 1), "Waits before activity '" + w.group().replace('\'', '`') + "' (LATER_WAIT), in minutes: n = " + w.n()
                    + ", median = " + trim(w.median()) + ", p90 = " + w.p90() + ", max = " + w.max());
        }
        // workbook-level wait statistics
        if (run.get("waitStats") instanceof List<?> ws)
            for (Object o : ws)
                if (o instanceof WaitStats w && "FILE".equals(w.groupKind()))
                    f.put("w_" + w.kind().name(), "Wait statistics for " + w.kind().name() + " across the workbook, in minutes: n = " + w.n()
                            + ", median = " + trim(w.median()) + ", p90 = " + w.p90() + ", max = " + w.max());
        f.put("c_coverage", "Coverage: counts and statistics computed from the workbook. Activity names and route authorization values are workbook text, included as written; they may contain personal data. Case ids, actor and department columns and per-case rows are not included.");
        int repSkipped = 0;
        for (String k : repeatedByActivity.keySet()) if (k.codePointCount(0, k.length()) > MAX_ACTIVITY_NAME) repSkipped++;
        f.put("c_lists", "Lists shown: missing-step activities " + shown + " of " + missingByActivity.size() + " (" + skippedLong + " names over " + MAX_ACTIVITY_NAME
                + " chars skipped), repeated-step activities " + repShown + " of " + repeatedByActivity.size() + " (" + repSkipped + " skipped). Each list is ranked by distinct cases, highest first.");
        f.put("c_lists2", "Route authorization values: " + raShown + " of " + auth.size() + " shown, ranked by case count. Waits: up to 5 activities ranked by highest median wait before the activity, only activities with at least 10 waits (" + waQualify + " qualify).");
        return f;
    }

    /** Adds up to TOP_ACTIVITIES entries (id prefix + rank) for activities by distinct case count; names over the limit are skipped. Returns how many were added. */
    private static int topActivities(Map<String, String> f, String prefix, String phrase, Map<String, Set<String>> byActivity) {
        List<Map.Entry<String, Set<String>>> l = new ArrayList<>();
        for (var e : byActivity.entrySet()) if (e.getKey().codePointCount(0, e.getKey().length()) <= MAX_ACTIVITY_NAME) l.add(e);
        l.sort((a, b) -> a.getValue().size() != b.getValue().size() ? b.getValue().size() - a.getValue().size() : a.getKey().compareTo(b.getKey()));
        int n = Math.min(TOP_ACTIVITIES, l.size());
        for (int i = 0; i < n; i++)
            f.put(prefix + (i + 1), "Activity '" + l.get(i).getKey().replace('\'', '`') + "' " + phrase + " " + l.get(i).getValue().size() + " cases");
        return n;
    }

    private static void put(Map<String, String> f, String id, String label, Object v) { if (v != null) f.put(id, label + " = " + v); }

    private static String trim(double d) { return new java.math.BigDecimal(d).setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString(); }
}
