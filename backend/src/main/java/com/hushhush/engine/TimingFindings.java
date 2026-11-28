package com.hushhush.engine;

import com.hushhush.model.EvidenceItem;
import com.hushhush.model.ExcludedWait;
import com.hushhush.model.Finding;
import com.hushhush.model.FindingIds;
import com.hushhush.model.Verdict;
import com.hushhush.model.Wait;
import com.hushhush.model.WaitFlag;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Builds the Timing findings of ONE analysis run. One instance per analyze() call: it owns that run's FindingIds
 * counters (ids are "TIMING:KIND:00001" in creation order), so nothing is shared between runs. Not thread-safe.
 * The caller decides the order in which it asks for findings. Moved out of TimingAnalyzer unchanged.
 */
final class TimingFindings {
    private final FindingIds ids = new FindingIds();
    private final TimingAnalyzer.Options opt;

    TimingFindings(TimingAnalyzer.Options opt) {
        this.opt = opt;
    }

    /** A wait that could not be computed. */
    Finding excluded(ExcludedWait x, String activity) {
        List<EvidenceItem> ev = List.of(new EvidenceItem("Wait not computed", "reason " + x.reason()
                + "; this step is left out of wait numbers", x.refs()));
        return new Finding(ids.next(TimingKinds.STAGE, TimingKinds.UNPAIRED_STEP_EXCLUDED), TimingKinds.STAGE, x.caseId(),
                TimingKinds.UNPAIRED_STEP_EXCLUDED, Verdict.INFO, activity, ev,
                List.of("This is a data limit, not a finding about the process."), Map.of(), x.refs());
    }

    /**
     * NEGATIVE_WAIT for a negative wait; otherwise LONG_WAIT when a threshold is set and the wait is strictly
     * longer than it; otherwise nothing. A negative wait is never also a LONG_WAIT.
     */
    Optional<Finding> forWait(Wait w) {
        if (w.flags().contains(WaitFlag.NEGATIVE)) return Optional.of(negative(w));
        if (opt.longWaitThresholdMinutes() != null && w.minutes() > opt.longWaitThresholdMinutes())
            return Optional.of(tooLong(w));
        return Optional.empty();
    }

    private Finding negative(Wait w) {
        List<EvidenceItem> ev = List.of(
                new EvidenceItem("Wait (" + variant(w) + ", " + basisText(w) + ")",
                        w.minutes() + " min (" + w.from() + " to " + w.to() + ")", w.refs()),
                new EvidenceItem("Meaning", "Start is earlier than the point it is measured from, so the wait is negative.", w.refs()));
        return new Finding(ids.next(TimingKinds.STAGE, TimingKinds.NEGATIVE_WAIT), TimingKinds.STAGE, w.caseId(),
                TimingKinds.NEGATIVE_WAIT, Verdict.INFO, w.activity(), ev,
                List.of("The workbook does not say whether steps may overlap or whether a timestamp is wrong."),
                Map.of("waitVariant", variant(w)), w.refs());
    }

    private Finding tooLong(Wait w) {
        List<EvidenceItem> ev = List.of(
                new EvidenceItem("Wait (" + variant(w) + ", " + basisText(w) + ")", w.minutes() + " min", w.refs()),
                new EvidenceItem("Comparison basis", opt.longWaitBasis() == null
                        ? "threshold " + opt.longWaitThresholdMinutes() + " min"
                        : opt.longWaitBasis() + " (" + opt.longWaitThresholdMinutes() + " min)", List.of()));
        return new Finding(ids.next(TimingKinds.STAGE, TimingKinds.LONG_WAIT), TimingKinds.STAGE, w.caseId(),
                TimingKinds.LONG_WAIT, Verdict.INVESTIGATE, w.activity(), ev,
                List.of("The workbook defines no acceptable wait time."), Map.of("waitVariant", variant(w)), w.refs());
    }

    private static String variant(Wait w) {
        return w.firstWait() ? "FIRST" : "LATER";
    }

    private static String basisText(Wait w) {
        return w.firstWait() ? "case opened_at to first Start" : "previous step Complete to this step Start";
    }
}
