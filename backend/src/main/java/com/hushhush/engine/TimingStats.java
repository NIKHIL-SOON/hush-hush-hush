package com.hushhush.engine;

import com.hushhush.model.EventRow;
import com.hushhush.model.Wait;
import com.hushhush.model.WaitFlag;
import com.hushhush.model.WaitKind;
import com.hushhush.model.WaitStats;
import java.util.*;
import java.util.function.Function;

/**
 * Wait statistics for ONE workbook, one block per Dimension in enum order, groups in natural string order,
 * FIRST_WAIT before LATER_WAIT. Negative waits are left out of the numbers and counted in negativeExcluded.
 * Nearest-rank p90. Moved out of TimingAnalyzer unchanged.
 */
final class TimingStats {
    private TimingStats() {}

    /** A wait and the Start event of its step (the source of department and actor); start may be null. */
    record Row(Wait w, EventRow start) {}

    /** Grouping dimensions. The name() is the WaitStats.groupKind string. Order here is the output order. */
    enum Dimension {
        FILE(true, r -> ""),
        ACTIVITY(false, r -> r.w().activity()),
        DEPARTMENT(false, r -> r.start() == null ? null : r.start().department()),
        ACTOR(false, r -> r.start() == null ? null : r.start().actorId());

        private final boolean keepBlank;
        private final Function<Row, String> key;

        Dimension(boolean keepBlank, Function<Row, String> key) {
            this.keepBlank = keepBlank;
            this.key = key;
        }
    }

    static List<WaitStats> compute(List<Row> rows) {
        List<WaitStats> out = new ArrayList<>();
        for (Dimension d : Dimension.values()) out.addAll(forDimension(rows, d));
        return out;
    }

    private static List<WaitStats> forDimension(List<Row> rows, Dimension dim) {
        Map<String, List<Wait>> g = new TreeMap<>();
        for (Row r : rows) {
            String k = dim.key.apply(r);
            if (k == null) continue;
            if (!dim.keepBlank && k.isBlank()) continue;
            g.computeIfAbsent(k, x -> new ArrayList<>()).add(r.w());
        }
        List<WaitStats> out = new ArrayList<>();
        for (var e : g.entrySet()) {
            for (WaitKind kind : WaitKind.values()) {
                List<Wait> ws = e.getValue().stream().filter(w -> (kind == WaitKind.FIRST_WAIT) == w.firstWait()).toList();
                if (ws.isEmpty()) continue;
                int neg = (int) ws.stream().filter(w -> w.minutes() < 0 || w.flags().contains(WaitFlag.NEGATIVE)).count();
                long[] v = ws.stream().filter(w -> !w.flags().contains(WaitFlag.NEGATIVE)).mapToLong(Wait::minutes).sorted().toArray();
                if (v.length == 0) { out.add(new WaitStats(dim.name(), e.getKey(), kind, 0, 0, 0, 0, 0, 0, neg)); continue; }
                double mean = Arrays.stream(v).average().orElse(0);
                double median = v.length % 2 == 1 ? v[v.length / 2] : (v[v.length / 2 - 1] + v[v.length / 2]) / 2.0;
                int rank = (int) Math.ceil(0.9 * v.length);
                out.add(new WaitStats(dim.name(), e.getKey(), kind, v.length, mean, median, v[rank - 1], v[0], v[v.length - 1], neg));
            }
        }
        return out;
    }
}
