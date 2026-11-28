package com.hushhush.model;

/**
 * Statistics over one workbook only. Negative waits are left out of the numbers and counted in negativeExcluded.
 * median and mean are double (an even count can end in .5). p90 is nearest-rank (a value that exists in the data).
 * groupKind is FILE, ACTIVITY, DEPARTMENT or ACTOR; group is the value ("" for FILE).
 */
public record WaitStats(String groupKind, String group, WaitKind kind, int n, double mean, double median,
                        long p90, long min, long max, int negativeExcluded) {}
