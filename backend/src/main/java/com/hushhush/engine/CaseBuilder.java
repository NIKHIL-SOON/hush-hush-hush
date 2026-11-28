package com.hushhush.engine;

import com.hushhush.engine.PairingIssue.Code;
import com.hushhush.model.CaseRow;
import com.hushhush.model.EventRow;
import com.hushhush.model.Lifecycle;
import com.hushhush.model.RawWorkbook;
import com.hushhush.model.SourceRef;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Rebuilds cases from ONE workbook (case ids repeat across files, so never mix workbooks).
 * Pairing key: case_id + step_instance. For one key:
 *   Start    = earliest Start.
 *   Complete = earliest Complete at or after that Start; if none, the earliest Complete plus COMPLETE_BEFORE_START.
 *   Every other Start/Complete goes to extraEvents with DUPLICATE_START / DUPLICATE_COMPLETE.
 * This is a flagged convention, not a source rule. Nothing is dropped or guessed. Case ids and activities are
 * compared exactly (intake already trims). Lifecycle uses model.Lifecycle. Timestamps are timezone-naive.
 * Step order (per case): start time, else complete time; ties by stepInstance, then source row.
 * "Previous step" for Timing means the previous step in this order.
 * Pure and deterministic; no activity names are used.
 */
public final class CaseBuilder {
    private CaseBuilder() {}

    public static BuildResult build(RawWorkbook wb) {
        List<PairingIssue> issues = new ArrayList<>();

        // --- Cases rows: first row per id is the case row; nothing is dropped.
        Map<String, CaseRow> caseRows = new LinkedHashMap<>();
        Map<String, List<CaseRow>> extraCaseRows = new HashMap<>();
        List<CaseRow> unkeyed = new ArrayList<>();
        for (CaseRow c : wb.cases()) {
            if (c.caseId() == null) {
                unkeyed.add(c);
                issues.add(new PairingIssue(Code.UNKEYED_CASE_ROW, null, null, List.of(c.ref()), "Cases row has no case_id"));
            } else if (caseRows.containsKey(c.caseId())) {
                extraCaseRows.computeIfAbsent(c.caseId(), k -> new ArrayList<>()).add(c);
                issues.add(new PairingIssue(Code.DUPLICATE_CASE, c.caseId(), null,
                        List.of(caseRows.get(c.caseId()).ref(), c.ref()),
                        "case_id appears on several Cases rows; first row used, others kept"));
            } else {
                caseRows.put(c.caseId(), c);
            }
        }

        // --- Events: route each to caseless, unpairable, or a (case, step) group.
        Map<String, Map<Integer, List<EventRow>>> grouped = new LinkedHashMap<>();
        Map<String, List<EventRow>> unpairable = new LinkedHashMap<>();
        List<EventRow> caseless = new ArrayList<>();
        for (EventRow e : wb.events()) {
            if (e.caseId() == null) {
                caseless.add(e);
                issues.add(issue(Code.MISSING_KEY, null, e.stepInstance(), List.of(e), "case_id missing"));
                continue;
            }
            String why = null;
            Code code = Code.MISSING_KEY;
            if (e.stepInstance() == null) why = "step_instance missing or invalid";
            else if (e.timestamp() == null) why = "timestamp missing or invalid";
            else if (Lifecycle.of(e.lifecycle()) == Lifecycle.UNKNOWN) {
                code = Code.UNKNOWN_LIFECYCLE;
                why = "lifecycle '" + e.lifecycle() + "' is not Start or Complete";
            }
            if (why != null) {
                unpairable.computeIfAbsent(e.caseId(), k -> new ArrayList<>()).add(e);
                issues.add(issue(code, e.caseId(), e.stepInstance(), List.of(e), why));
            } else {
                grouped.computeIfAbsent(e.caseId(), k -> new LinkedHashMap<>())
                        .computeIfAbsent(e.stepInstance(), k -> new ArrayList<>()).add(e);
            }
        }

        // --- Case order: Cases sheet first, then ids only seen in events.
        LinkedHashSet<String> order = new LinkedHashSet<>(caseRows.keySet());
        order.addAll(grouped.keySet());
        order.addAll(unpairable.keySet());

        Map<String, String> lowerIndex = new HashMap<>();
        for (String id : caseRows.keySet()) lowerIndex.putIfAbsent(id.toLowerCase(Locale.ROOT), id);

        List<BuiltCase> out = new ArrayList<>();
        for (String id : order) {
            CaseRow cr = caseRows.get(id);
            List<EventRow> unp = unpairable.getOrDefault(id, List.of());
            if (cr == null) {
                List<EventRow> all = new ArrayList<>(unp);
                grouped.getOrDefault(id, Map.of()).values().forEach(all::addAll);
                String near = lowerIndex.get(id.toLowerCase(Locale.ROOT));
                issues.add(issue(Code.EVENT_UNKNOWN_CASE, id, null, all, near == null
                        ? "case_id not in Cases sheet"
                        : "case_id not in Cases sheet; differs only by letter case from '" + near + "' (not merged)"));
            }
            List<StepInstance> steps = new ArrayList<>();
            for (Map.Entry<Integer, List<EventRow>> en : grouped.getOrDefault(id, Map.of()).entrySet()) {
                steps.add(pair(id, en.getKey(), en.getValue(), issues));
            }
            steps.sort(Comparator.comparing(CaseBuilder::sortTime)
                    .thenComparingInt(StepInstance::stepInstance)
                    .thenComparingInt(CaseBuilder::firstRow));
            checkOrder(id, steps, issues);
            out.add(new BuiltCase(id, cr, extraCaseRows.getOrDefault(id, List.of()), steps, unp));
        }
        return new BuildResult(out, caseless, unkeyed, issues);
    }

    private static StepInstance pair(String caseId, int step, List<EventRow> evs, List<PairingIssue> issues) {
        List<EventRow> sorted = new ArrayList<>(evs);
        sorted.sort(Comparator.comparing(EventRow::timestamp).thenComparingInt(e -> e.ref().row()));
        List<EventRow> starts = new ArrayList<>(), completes = new ArrayList<>();
        for (EventRow e : sorted) {
            if (Lifecycle.of(e.lifecycle()) == Lifecycle.START) starts.add(e); else completes.add(e);
        }
        List<PairingIssue> local = new ArrayList<>();
        EventRow s = starts.isEmpty() ? null : starts.get(0);
        EventRow c = null;
        if (!completes.isEmpty()) {
            c = completes.get(0); // fallback: earliest Complete
            if (s != null) {
                for (EventRow x : completes) {
                    if (!x.timestamp().isBefore(s.timestamp())) { c = x; break; }
                }
            }
        }
        List<EventRow> extra = new ArrayList<>();
        for (EventRow x : starts) if (x != s) extra.add(x);
        for (EventRow x : completes) if (x != c) extra.add(x);
        if (starts.size() > 1)
            local.add(issue(Code.DUPLICATE_START, caseId, step, starts, "several Start events; earliest paired, others kept unpaired"));
        if (completes.size() > 1)
            local.add(issue(Code.DUPLICATE_COMPLETE, caseId, step, completes, "several Complete events; earliest at or after the Start paired, others kept unpaired"));
        if (s == null) local.add(issue(Code.MISSING_START, caseId, step, completes, "Complete without Start"));
        if (c == null) local.add(issue(Code.MISSING_COMPLETE, caseId, step, starts, "Start without Complete"));
        if (s != null && c != null) {
            if (c.timestamp().isBefore(s.timestamp()))
                local.add(issue(Code.COMPLETE_BEFORE_START, caseId, step, List.of(s, c), "every Complete is earlier than the Start"));
            if (!Objects.equals(trim(s.activity()), trim(c.activity())))
                local.add(issue(Code.ACTIVITY_MISMATCH, caseId, step, List.of(s, c),
                        "Start activity '" + s.activity() + "' differs from Complete activity '" + c.activity() + "'"));
        }
        issues.addAll(local);
        String act = s != null ? s.activity() : c != null ? c.activity() : null;
        return new StepInstance(caseId, step, act, s, c, extra, local);
    }

    private static void checkOrder(String caseId, List<StepInstance> steps, List<PairingIssue> issues) {
        for (int i = 1; i < steps.size(); i++) {
            StepInstance a = steps.get(i - 1), b = steps.get(i);
            if (b.stepInstance() < a.stepInstance()) {
                List<SourceRef> refs = new ArrayList<>();
                refs.add(anchor(a).ref());
                refs.add(anchor(b).ref());
                issues.add(new PairingIssue(Code.STEP_ORDER_MISMATCH, caseId, b.stepInstance(), refs,
                        "step_instance " + b.stepInstance() + " occurs after step_instance " + a.stepInstance() + " in time order"));
                return; // one issue per case
            }
        }
    }

    private static EventRow anchor(StepInstance si) { return si.start() != null ? si.start() : si.complete(); }
    private static LocalDateTime sortTime(StepInstance si) { return anchor(si).timestamp(); }
    private static int firstRow(StepInstance si) { return anchor(si).ref().row(); }
    private static String trim(String s) { return s == null ? null : s.trim(); }

    private static PairingIssue issue(Code code, String caseId, Integer step, List<EventRow> evs, String msg) {
        return new PairingIssue(code, caseId, step, evs.stream().map(EventRow::ref).toList(), msg);
    }
}
