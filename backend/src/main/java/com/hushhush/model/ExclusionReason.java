package com.hushhush.model;

/** Why a wait could not be computed. Such a step has an ExcludedWait, never a Wait with a null value. */
public enum ExclusionReason { NO_CASE_ROW, NO_OPENED_AT, STEP_MISSING_START, PREVIOUS_MISSING_COMPLETE }
