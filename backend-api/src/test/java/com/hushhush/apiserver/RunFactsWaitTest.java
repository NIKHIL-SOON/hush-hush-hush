package com.hushhush.apiserver;

import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.model.WaitKind;
import com.hushhush.model.WaitStats;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Synthetic runs for the per-activity wait facts, which the PS-03 fixtures do not exercise. */
class RunFactsWaitTest {
    private static WaitStats ws(String kind, String group, WaitKind k, int n, double median) {
        return new WaitStats(kind, group, k, n, median, median, (long) median + 5, 1, (long) median + 50, 0);
    }

    private static Map<String, Object> run(List<WaitStats> stats) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("waitStats", stats);
        return r;
    }

    @Test
    void rankedByMedianDescendingWithThresholdLabelAndCap() {
        List<WaitStats> l = new ArrayList<>();
        l.add(ws("FILE", "", WaitKind.LATER_WAIT, 500, 60));
        l.add(ws("ACTIVITY", "Slow", WaitKind.LATER_WAIT, 12, 300));
        l.add(ws("ACTIVITY", "Slower", WaitKind.LATER_WAIT, 10, 400));      // exactly 10 qualifies
        l.add(ws("ACTIVITY", "TooFew", WaitKind.LATER_WAIT, 9, 9999));      // below threshold, never listed
        l.add(ws("ACTIVITY", "FirstOnly", WaitKind.FIRST_WAIT, 50, 9000));  // FIRST_WAIT is not used for activities
        l.add(ws("ACTOR", "Someone", WaitKind.LATER_WAIT, 50, 8000));       // actors are never listed
        l.add(ws("DEPARTMENT", "Dept", WaitKind.LATER_WAIT, 50, 7000));     // departments are never listed
        for (int i = 0; i < 6; i++) l.add(ws("ACTIVITY", "A" + i, WaitKind.LATER_WAIT, 20, 100 + i));
        l.add(ws("ACTIVITY", "x".repeat(81), WaitKind.LATER_WAIT, 20, 5000)); // over-long name skipped
        Map<String, String> f = RunFacts.build(run(l));
        assertTrue(f.get("wa_1").startsWith("Waits before activity 'Slower' (LATER_WAIT), in minutes: n = 10, median = 400"), f.get("wa_1"));
        assertTrue(f.get("wa_2").contains("'Slow'"), f.get("wa_2"));
        assertTrue(f.get("wa_3").contains("'A5'"), f.get("wa_3"));
        assertTrue(f.containsKey("wa_5"));
        assertFalse(f.containsKey("wa_6"), "capped at 5");
        String all = String.join("|", f.values());
        for (String hidden : new String[]{"TooFew", "FirstOnly", "Someone", "Dept"}) assertFalse(all.contains(hidden), hidden);
        assertFalse(all.contains("x".repeat(81)));
        assertTrue(f.get("c_lists2").contains("(8 qualify)"), f.get("c_lists2"));   // Slow, Slower, A0..A5; the over-long name is skipped before counting
    }

    @Test
    void everyFactStaysWithinTheAdapterLimits() {
        List<WaitStats> l = new ArrayList<>();
        for (int i = 0; i < 20; i++) l.add(ws("ACTIVITY", "Activity number " + i, WaitKind.LATER_WAIT, 30, i * 10));
        for (var e : RunFacts.build(run(l)).entrySet()) {
            assertTrue(e.getKey().matches("[A-Za-z0-9_.-]{1,40}"), e.getKey());
            assertTrue(e.getValue().codePointCount(0, e.getValue().length()) <= 300, e.getKey());
        }
    }
}
