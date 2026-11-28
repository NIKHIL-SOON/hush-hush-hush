package com.hushhush.engine;

import com.hushhush.model.CaseStatus;
import com.hushhush.model.CaseTiming;
import com.hushhush.model.EventRow;
import com.hushhush.model.EvidenceItem;
import com.hushhush.model.ExcludedWait;
import com.hushhush.model.ExclusionReason;
import com.hushhush.model.Finding;
import com.hushhush.model.FindingIds;
import com.hushhush.model.SourceRef;
import com.hushhush.model.Verdict;
import com.hushhush.model.Wait;
import com.hushhush.model.WaitFlag;
import com.hushhush.model.WaitFromKind;
import com.hushhush.model.WaitKind;
import com.hushhush.model.WaitStats;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;

/**
 * Pure timing analysis of ONE workbook (case ids repeat across files: never merge datasets).
 * P2: wait = Start minus the Complete of the IMMEDIATELY previous step in CaseBuilder order; the first step
 * uses Cases.opened_at. If that previous step has no Complete the wait is excluded (PREVIOUS_MISSING_COMPLETE),
 * nothing is borrowed from an older step. No activity names, no SOP knowledge, no I/O, no clamping or repair.
 * Percentile: nearest-rank. Minutes truncate toward zero from exact seconds.
 */
public final class TimingAnalyzer {
    private TimingAnalyzer() {}

    /** longWaitThresholdMinutes null = no LONG_WAIT findings (default; no SLA exists in the workbooks). */
    public record Options(boolean includeOpenCases, Long longWaitThresholdMinutes, String longWaitBasis) {
        public static final Options DEFAULT = new Options(false, null, null);
    }

    public static TimingResult analyze(String sourceName, BuildResult built) {
        return analyze(sourceName, built, Options.DEFAULT);
    }

    public static TimingResult analyze(String sourceName, BuildResult built, Options opt) {
        List<CaseTiming> cases = new ArrayList<>();
        List<Finding> findings = new ArrayList<>();
        FindingIds ids = new FindingIds();
        record Row(Wait w, EventRow start) {}
        List<Row> rows = new ArrayList<>();
        int excluded = 0, statsCases = 0;
        for (BuiltCase bc : built.cases()) {
            if (bc.caseId() == null) continue;
            CaseTiming ct = timeCase(bc);
            cases.add(ct);
            excluded += ct.excluded().size();
            for (ExcludedWait x : ct.excluded()) findings.add(excludedFinding(ids, x, activityOf(bc, x.stepInstance())));
            for (Wait w : ct.waits()) {
                if (w.flags().contains(WaitFlag.NEGATIVE)) findings.add(negativeFinding(ids, w));
                else if (opt.longWaitThresholdMinutes() != null && w.minutes() > opt.longWaitThresholdMinutes())
                    findings.add(longFinding(ids, w, opt));
            }
            if (ct.completedCase() || opt.includeOpenCases()) {
                statsCases++;
                Map<Integer, EventRow> startBy = new HashMap<>();
                for (StepInstance s : bc.steps()) if (s.start() != null) startBy.putIfAbsent(s.stepInstance(), s.start());
                for (Wait w : ct.waits()) rows.add(new Row(w, startBy.get(w.stepInstance())));
            }
        }
        List<WaitStats> stats = new ArrayList<>();
        stats.addAll(stats(rows, "FILE", r -> "", Row::w));
        stats.addAll(stats(rows, "ACTIVITY", r -> r.w().activity(), Row::w));
        stats.addAll(stats(rows, "DEPARTMENT", r -> r.start() == null ? null : r.start().department(), Row::w));
        stats.addAll(stats(rows, "ACTOR", r -> r.start() == null ? null : r.start().actorId(), Row::w));
        return new TimingResult(sourceName, cases, stats, excluded, statsCases, opt.includeOpenCases(), findings);
    }

    static CaseTiming timeCase(BuiltCase bc) {
        String status = bc.caseRow() == null ? null : bc.caseRow().status();
        boolean completed = CaseStatus.of(status) == CaseStatus.COMPLETED;
        LocalDateTime opened = bc.caseRow() == null ? null : bc.caseRow().openedAt();
        List<Wait> waits = new ArrayList<>();
        List<ExcludedWait> excl = new ArrayList<>();
        StepInstance prev = null;
        boolean first = true;
        for (StepInstance s : bc.steps()) {
            if (s.start() == null || s.start().timestamp() == null) {
                excl.add(new ExcludedWait(s.caseId(), s.stepInstance(), ExclusionReason.STEP_MISSING_START, refs(s)));
                prev = s; first = false; continue;
            }
            LocalDateTime from; WaitFromKind kind; ExclusionReason why = null;
            List<SourceRef> refs = new ArrayList<>();
            if (first) {
                kind = WaitFromKind.OPENED_AT;
                from = opened;
                if (bc.caseRow() == null) why = ExclusionReason.NO_CASE_ROW;
                else if (opened == null) why = ExclusionReason.NO_OPENED_AT;
                else if (bc.caseRow().ref() != null) refs.add(bc.caseRow().ref());
            } else {
                kind = WaitFromKind.PREV_COMPLETE;
                from = (prev.complete() == null) ? null : prev.complete().timestamp();
                if (from == null) why = ExclusionReason.PREVIOUS_MISSING_COMPLETE;
                else refs.add(prev.complete().ref());
            }
            refs.add(s.start().ref());
            if (why != null) {
                excl.add(new ExcludedWait(s.caseId(), s.stepInstance(), why, refs));
            } else {
                LocalDateTime to = s.start().timestamp();
                long sec = Duration.between(from, to).getSeconds();
                long min = Duration.between(from, to).toMinutes(); // truncates toward zero
                Set<WaitFlag> flags = EnumSet.noneOf(WaitFlag.class);
                if (to.isBefore(from)) flags.add(WaitFlag.NEGATIVE);
                else if (to.equals(from)) flags.add(WaitFlag.ZERO);
                waits.add(new Wait(s.caseId(), s.stepInstance(), s.activity(), kind, from, to, sec, min, first, flags, refs));
            }
            prev = s; first = false;
        }
        LocalDateTime firstStart = null, lastComplete = null;
        for (StepInstance s : bc.steps()) {
            if (s.start() != null && s.start().timestamp() != null
                    && (firstStart == null || s.start().timestamp().isBefore(firstStart))) firstStart = s.start().timestamp();
            if (s.complete() != null && s.complete().timestamp() != null
                    && (lastComplete == null || s.complete().timestamp().isAfter(lastComplete))) lastComplete = s.complete().timestamp();
        }
        Long e1 = (opened == null || lastComplete == null) ? null : Duration.between(opened, lastComplete).toMinutes();
        Long e2 = (firstStart == null || lastComplete == null) ? null : Duration.between(firstStart, lastComplete).toMinutes();
        Wait firstWait = waits.stream().filter(Wait::firstWait).findFirst().orElse(null);
        long totAll = waits.stream().mapToLong(Wait::minutes).sum();
        List<Wait> later = waits.stream().filter(w -> !w.firstWait()).toList();
        long totLater = later.stream().mapToLong(Wait::minutes).sum();
        Wait longAll = waits.stream().max(Comparator.comparingLong(Wait::seconds)).orElse(null);
        Wait longLater = later.stream().max(Comparator.comparingLong(Wait::seconds)).orElse(null);
        return new CaseTiming(bc.caseId(), status, completed, waits, excl, firstWait, e1, e2,
                totAll, totLater, longAll, longLater);
    }

    private static String activityOf(BuiltCase bc, int stepInstance) {
        for (StepInstance s : bc.steps()) if (s.stepInstance() == stepInstance) return s.activity();
        return null;
    }

    private static List<SourceRef> refs(StepInstance s) {
        List<SourceRef> r = new ArrayList<>();
        if (s.start() != null) r.add(s.start().ref());
        if (s.complete() != null) r.add(s.complete().ref());
        return r;
    }

    private static String variant(Wait w) {
        return w.firstWait() ? "FIRST" : "LATER";
    }

    private static String basisText(Wait w) {
        return w.firstWait() ? "case opened_at to first Start" : "previous step Complete to this step Start";
    }

    private static Finding negativeFinding(FindingIds ids, Wait w) {
        List<EvidenceItem> ev = List.of(
                new EvidenceItem("Wait (" + variant(w) + ", " + basisText(w) + ")",
                        w.minutes() + " min (" + w.from() + " to " + w.to() + ")", w.refs()),
                new EvidenceItem("Meaning", "Start is earlier than the point it is measured from, so the wait is negative.", w.refs()));
        return new Finding(ids.next(TimingKinds.STAGE, TimingKinds.NEGATIVE_WAIT), TimingKinds.STAGE, w.caseId(),
                TimingKinds.NEGATIVE_WAIT, Verdict.INFO, w.activity(), ev,
                List.of("The workbook does not say whether steps may overlap or whether a timestamp is wrong."),
                Map.of("waitVariant", variant(w)), w.refs());
    }

    private static Finding excludedFinding(FindingIds ids, ExcludedWait x, String activity) {
        List<EvidenceItem> ev = List.of(new EvidenceItem("Wait not computed", "reason " + x.reason()
                + "; this step is left out of wait numbers", x.refs()));
        return new Finding(ids.next(TimingKinds.STAGE, TimingKinds.UNPAIRED_STEP_EXCLUDED), TimingKinds.STAGE, x.caseId(),
                TimingKinds.UNPAIRED_STEP_EXCLUDED, Verdict.INFO, activity, ev,
                List.of("This is a data limit, not a finding about the process."), Map.of(), x.refs());
    }

    private static Finding longFinding(FindingIds ids, Wait w, Options opt) {
        List<EvidenceItem> ev = List.of(
                new EvidenceItem("Wait (" + variant(w) + ", " + basisText(w) + ")", w.minutes() + " min", w.refs()),
                new EvidenceItem("Comparison basis", opt.longWaitBasis() == null
                        ? "threshold " + opt.longWaitThresholdMinutes() + " min"
                        : opt.longWaitBasis() + " (" + opt.longWaitThresholdMinutes() + " min)", List.of()));
        return new Finding(ids.next(TimingKinds.STAGE, TimingKinds.LONG_WAIT), TimingKinds.STAGE, w.caseId(),
                TimingKinds.LONG_WAIT, Verdict.INVESTIGATE, w.activity(), ev,
                List.of("The workbook defines no acceptable wait time."), Map.of("waitVariant", variant(w)), w.refs());
    }

    private static <R> List<WaitStats> stats(List<R> rows, String groupKind, Function<R, String> group, Function<R, Wait> wait) {
        Map<String, List<Wait>> g = new TreeMap<>();
        for (R r : rows) {
            String k = group.apply(r);
            if (k == null) continue;
            if (!groupKind.equals("FILE") && k.isBlank()) continue;
            g.computeIfAbsent(k, x -> new ArrayList<>()).add(wait.apply(r));
        }
        List<WaitStats> out = new ArrayList<>();
        for (var e : g.entrySet()) {
            for (WaitKind kind : WaitKind.values()) {
                List<Wait> ws = e.getValue().stream().filter(w -> (kind == WaitKind.FIRST_WAIT) == w.firstWait()).toList();
                if (ws.isEmpty()) continue;
                int neg = (int) ws.stream().filter(w -> w.minutes() < 0 || w.flags().contains(WaitFlag.NEGATIVE)).count();
                long[] v = ws.stream().filter(w -> !w.flags().contains(WaitFlag.NEGATIVE)).mapToLong(Wait::minutes).sorted().toArray();
                if (v.length == 0) { out.add(new WaitStats(groupKind, e.getKey(), kind, 0, 0, 0, 0, 0, 0, neg)); continue; }
                double mean = Arrays.stream(v).average().orElse(0);
                double median = v.length % 2 == 1 ? v[v.length / 2] : (v[v.length / 2 - 1] + v[v.length / 2]) / 2.0;
                int rank = (int) Math.ceil(0.9 * v.length);
                out.add(new WaitStats(groupKind, e.getKey(), kind, v.length, mean, median, v[rank - 1], v[0], v[v.length - 1], neg));
            }
        }
        return out;
    }
}
