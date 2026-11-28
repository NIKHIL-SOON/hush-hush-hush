package com.hushhush.regression;

import static com.hushhush.explain.nvidia.FakeNvidia.answer;
import static com.hushhush.explain.nvidia.FakeNvidia.chat;
import static com.hushhush.explain.nvidia.FakeNvidia.respond;
import static com.hushhush.regression.support.Rows.*;
import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.ConformanceChecker;
import com.hushhush.engine.ConformanceKinds;
import com.hushhush.engine.RouteEvidence;
import com.hushhush.explain.DeterministicExplainer;
import com.hushhush.explain.FindingMapper;
import com.hushhush.explain.nvidia.AiOutcome;
import com.hushhush.explain.nvidia.FakeNvidia;
import com.hushhush.explain.nvidia.NvidiaConfig;
import com.hushhush.explain.nvidia.NvidiaExplainer;
import com.hushhush.model.EventRow;
import com.hushhush.model.RawWorkbook;
import com.hushhush.model.SopRow;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Real checker output -> RouteEvidence.enrich -> FindingMapper -> NvidiaExplainer (fake server). Uncompiled, unrun.
 * SOP: Standard = A,B,C; "Approved alternative" = A,X; "Approved" permits both. Case C1 logs only A, so both routes are
 * compared (Standard misses B,C score 2; alternative misses X score 1).
 */
class NvidiaRouteEndToEndTest {

    private static final List<SopRow> SOP = List.of(
            sop("Standard", 1, "A", "Required", 2), sop("Standard", 2, "B", "Mandatory", 3), sop("Standard", 3, "C", "Required", 4),
            sop("Approved alternative", 1, "A", "Required", 5), sop("Approved alternative", 2, "X", "Mandatory", 6));

    private static String hhmm(int m) { return String.format("%02d:%02d", m / 60, m % 60); }

    @Test
    void ambiguousRouteFindingStaysDeterministicWithItsComparisonAndCaveatIntact() throws Exception {
        List<EventRow> events = new ArrayList<>();
        events.add(ev("sA", "C1", "A", "Start", hhmm(600), 1, 100));
        events.add(ev("eA", "C1", "A", "Complete", hhmm(610), 1, 101));
        RawWorkbook wb = wb("w", List.of(cs("C1", "Completed", "Approved", "09:00", 2)), events, SOP);
        var r = ConformanceChecker.check(wb, CaseBuilder.build(wb));
        var enriched = RouteEvidence.enrich(r);
        var f = enriched.stream().filter(x -> x.kind().equals(ConformanceKinds.MISSING_STEP)).findFirst().orElseThrow();
        var input = FindingMapper.toInput("run-1", "ds-1", f);
        var det = new DeterministicExplainer();
        String reply = chat(answer("The log has no entry for a step the SOP lists.", "l_closestRoute"));
        try (var s = new FakeNvidia(x -> respond(x, 200, reply))) {
            var cfg = new NvidiaConfig(s.uri(), "m", "nvapi-k".toCharArray(), Duration.ofSeconds(5), 5, 600, 65536, 0.2);
            var e = new NvidiaExplainer(cfg, det);
            AiOutcome o = e.explainWithStatus(input);
            assertEquals(AiOutcome.Status.NOT_ATTEMPTED, o.status());
            assertEquals("route_comparison_deterministic_only", o.reason());
            assertEquals(0, s.hits.get());
            assertEquals(0, e.callsUsed());
            assertEquals(det.explain(input), o.explanation());
            var lines = o.explanation().evidenceLines();
            assertTrue(lines.stream().anyMatch(l -> l.startsWith("Route comparison: Standard")));
            assertTrue(lines.stream().anyMatch(l -> l.startsWith("Route comparison: Approved alternative")));
            assertTrue(o.explanation().summary().endsWith(DeterministicExplainer.routeCaveat(input)));
        }
    }
}
