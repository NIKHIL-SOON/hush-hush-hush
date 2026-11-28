package com.hushhush.engine;

/** Finding kind codes published by the Timing stage. */
public final class TimingKinds {
    private TimingKinds() {}
    public static final String STAGE = "TIMING";
    /** Optional, off unless Options.longWaitThresholdMinutes is set. Evidence carries "Comparison basis". */
    public static final String LONG_WAIT = "LONG_WAIT";
    /** Start earlier than the previous step's Complete (or than opened_at). Sequence anomaly, not a verdict of fault. */
    public static final String NEGATIVE_WAIT = "NEGATIVE_WAIT";
    /** A wait could not be computed; the step is left out of wait numbers. */
    public static final String UNPAIRED_STEP_EXCLUDED = "UNPAIRED_STEP_EXCLUDED";
}
