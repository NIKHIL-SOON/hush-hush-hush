package com.hushhush.engine;

/** Finding kind codes published by the Conformance stage. Codes name rule types, never workbook activities. */
public final class ConformanceKinds {
    private ConformanceKinds() {}
    public static final String STAGE = "CONFORMANCE";
    /** A SOP step of a permitted route is absent from a Completed case. */
    public static final String MISSING_STEP = "MISSING_STEP";
    /** A step is not part of the chosen route (other permitted route, or unknown to the SOP). */
    public static final String FOREIGN_STEP = "FOREIGN_STEP";
    /** A step exists only in a route that route_authorization does not permit (P3). */
    public static final String UNAUTHORIZED_ROUTE = "UNAUTHORIZED_ROUTE";
    /** First occurrences of SOP steps appear in a different order than the SOP sequence. */
    public static final String ORDER_DEVIATION = "ORDER_DEVIATION";
    /** The same activity appears under more than one step_instance (P5: a lead, not a violation). */
    public static final String REPEATED_STEP = "REPEATED_STEP";
    /** route_authorization, the case row or the SOP route cannot be read, so no route can be judged. */
    public static final String ROUTE_UNKNOWN = "ROUTE_UNKNOWN";
    /** The case is not Completed, so missing steps are not judged (P4). */
    public static final String INCOMPLETE_CASE = "INCOMPLETE_CASE";
    /** Pairing problems make part of the check unreliable. */
    public static final String PAIRING_UNRELIABLE = "PAIRING_UNRELIABLE";
    /** Cases.status is neither Completed nor In progress. */
    public static final String STATUS_UNRECOGNISED = "STATUS_UNRECOGNISED";
}
