package com.hushhush.explain;

import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.model.EvidenceItem;
import com.hushhush.model.Finding;
import com.hushhush.model.SourceRef;
import com.hushhush.model.Verdict;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DeterministicExplainerTest {
    private final DeterministicExplainer ex = new DeterministicExplainer();

    private static ExplainInput in(String run, String ds, String id, String kind, Map<String, String> labels,
                                   List<EvidenceItem> ev, List<String> unknowns) {
        return new ExplainInput(run, ds, id, kind, "C001", ev, labels, unknowns);
    }

    private static String all(Explanation e) {
        return e.summary() + "\n" + String.join("\n", e.evidenceLines()) + "\n" + String.join("\n", e.caveats());
    }

    @Test
    void everyEvidenceItemAndUnknownAppearsWithRefs() {
        var ev = List.of(new EvidenceItem("SOP step", "step X missing", List.of(new SourceRef("SOP", 4))),
                new EvidenceItem("Other", "value 7", List.of()));
        Explanation e = ex.explain(in("r", "d", "f1", "MISSING_STEP", Map.of("verdict", "DEVIATION"), ev, List.of("no approver matrix")));
        assertEquals(2, e.evidenceLines().size());
        assertTrue(e.evidenceLines().get(0).contains("SOP row 4"));
        assertTrue(e.caveats().contains("no approver matrix"));
        assertEquals(Explanation.Source.DETERMINISTIC, e.source());
    }

    @Test
    void emptyUnknownsStillGiveACaveat() {
        Explanation e = ex.explain(in("r", "d", "f", "MISSING_STEP", Map.of(), List.of(), List.of()));
        assertFalse(e.caveats().isEmpty());
    }

    @Test
    void wordViolationOrFaultNeverAppearsForAnyKindOrVerdict() {
        String[] kinds = {"MISSING_STEP", "FOREIGN_STEP", "UNAUTHORIZED_ROUTE", "ORDER_DEVIATION", "REPEATED_STEP",
                "ROUTE_UNKNOWN", "INCOMPLETE_CASE", "PAIRING_UNRELIABLE", "STATUS_UNRECOGNISED", "LONG_WAIT",
                "NEGATIVE_WAIT", "UNPAIRED_STEP_EXCLUDED", "SOMETHING_NEW"};
        String[] verdicts = {"", "CONFORMS", "DEVIATION", "INVESTIGATE", "UNKNOWN", "INCOMPLETE", "INFO"};
        for (String k : kinds) for (String v : verdicts) {
            Map<String, String> labels = v.isEmpty() ? Map.of() : Map.of("verdict", v);
            String text = all(ex.explain(in("r", "d", "f", k, labels, List.of(), List.of()))).toLowerCase();
            assertFalse(text.contains("violation"), k + "/" + v);
            assertFalse(text.contains("fault"), k + "/" + v);
        }
    }

    @Test
    void investigateAndIncompleteWordingIsFindingScoped() {
        String inv = ex.explain(in("r", "d", "f", "REPEATED_STEP", Map.of("verdict", "INVESTIGATE"), List.of(), List.of())).summary();
        assertTrue(inv.contains("does not establish wrongdoing"));
        String inc = ex.explain(in("r", "d", "f", "INCOMPLETE_CASE", Map.of("verdict", "INCOMPLETE"), List.of(), List.of())).summary();
        assertTrue(inc.contains("still in progress"));
        assertFalse(inc.contains("Nothing here"));
    }

    @Test
    void routeCaveatIsInlineInSummaryForRouteDependentKinds() {
        Map<String, String> labels = Map.of("verdict", "DEVIATION", "closestRoute", "R1", "routeCount", "2", "routeTie", "true");
        for (String k : List.of("MISSING_STEP", "FOREIGN_STEP", "ORDER_DEVIATION")) {
            Explanation e = ex.explain(in("r", "d", "f", k, labels, List.of(), List.of()));
            assertTrue(e.summary().contains("does not show which route was followed"), k);
            assertTrue(String.join(" ", e.evidenceLines()).contains("not proof of which route was followed"));
            assertTrue(String.join(" ", e.evidenceLines()).contains("tie"));
        }
        Explanation noRoute = ex.explain(in("r", "d", "f", "MISSING_STEP", Map.of("verdict", "DEVIATION"), List.of(), List.of()));
        assertFalse(noRoute.summary().contains("closest permitted route"));
    }

    @Test
    void missingStepMentionsMandatoryOnlyWhenControlSaysSo() {
        String m = ex.explain(in("r", "d", "f", "MISSING_STEP", Map.of("control", "Mandatory"), List.of(), List.of())).summary();
        String r = ex.explain(in("r", "d", "f", "MISSING_STEP", Map.of("control", "Required"), List.of(), List.of())).summary();
        assertTrue(m.contains("Mandatory"));
        assertFalse(r.contains("Mandatory"));
        assertTrue(r.contains("outside the log"));
    }

    @Test
    void longWaitIsGenericWithoutComparisonBasis() {
        String generic = ex.explain(in("r", "d", "f", "LONG_WAIT", Map.of(), List.of(new EvidenceItem("Wait", "120 min", List.of())), List.of())).summary();
        assertTrue(generic.contains("This is an observation"));
        assertFalse(generic.contains("comparison basis"));
        String based = ex.explain(in("r", "d", "f", "LONG_WAIT", Map.of(),
                List.of(new EvidenceItem("Comparison basis", "file p90 = 100 min", List.of())), List.of())).summary();
        assertTrue(based.contains("comparison basis"));
    }

    @Test
    void identityKeyIsolatesRunsAndDatasetsWhileContentKeyIgnoresIds() {
        var ev = List.of(new EvidenceItem("a", "1", List.of(new SourceRef("Event_Log", 2))));
        ExplainInput a = in("run1", "dsA", "F1", "K", Map.of("verdict", "INFO"), ev, List.of("u"));
        ExplainInput b = in("run2", "dsA", "F1", "K", Map.of("verdict", "INFO"), ev, List.of("u"));
        ExplainInput c = in("run1", "dsB", "F1", "K", Map.of("verdict", "INFO"), ev, List.of("u"));
        assertNotEquals(a.key(), b.key());
        assertNotEquals(a.key(), c.key());
        assertEquals(a.contentKey(), b.contentKey());
        assertEquals(64, a.contentKey().length());
        ExplainInput d = in("run1", "dsA", "F1", "K", Map.of("verdict", "DEVIATION"), ev, List.of("u"));
        assertNotEquals(a.contentKey(), d.contentKey());
    }

    @Test
    void nullListsAreToleratedAndRequiredIdsAreEnforced() {
        ExplainInput x = new ExplainInput("r", "d", "f", "K", null, null, null, null);
        assertTrue(x.evidence().isEmpty() && x.labels().isEmpty() && x.unknowns().isEmpty());
        assertThrows(NullPointerException.class, () -> new ExplainInput(null, "d", "f", "K", null, null, null, null));
        Explanation e = new Explanation("r", "d", "f", "s", null, null, Explanation.Source.MODEL);
        assertTrue(e.evidenceLines().isEmpty() && e.caveats().isEmpty());
        assertDoesNotThrow(() -> ex.explain(x));
    }

    @Test
    void mapperSetsVerdictFromFindingAndCannotBeOverridden() {
        Finding f = new Finding("id1", "conformance", "C1", "MISSING_STEP", Verdict.INVESTIGATE, "Act",
                List.of(), List.of("u"), Map.of("verdict", "DEVIATION", "control", "Required"), List.of());
        ExplainInput i = FindingMapper.toInput("run", "ds", f);
        assertEquals("INVESTIGATE", i.labels().get("verdict"));
        assertEquals("Required", i.labels().get("control"));
        assertEquals("Act", i.labels().get("activity"));
        assertEquals(i.key(), FindingMapper.toInput("run", "ds", f).key());
    }

    @Test
    void identityKeyHasNoDelimiterAmbiguity() {
        ExplainInput a = in("a::b", "c", "d", "K", null, null, null);
        ExplainInput b = in("a", "b::c", "d", "K", null, null, null);
        ExplainInput c = in("a", "b", "c::d", "K", null, null, null);
        assertNotEquals(a.key(), b.key());
        assertNotEquals(b.key(), c.key());
        assertNotEquals(a.key(), c.key());
        assertNotEquals(in("1", "23", "x", "K", null, null, null).key(), in("12", "3", "x", "K", null, null, null).key());
    }

    @Test
    void contentKeyIsUnambiguousAtFieldBoundaries() {
        // value containing the old separators must not equal two separate fields
        var one = List.of(new EvidenceItem("a", "b|c\nE|d|e", List.of()));
        var two = List.of(new EvidenceItem("a", "b", List.of()), new EvidenceItem("c", "d|e", List.of()));
        assertNotEquals(in("r", "d", "f", "K", null, one, null).contentKey(), in("r", "d", "f", "K", null, two, null).contentKey());
        // an unknown cannot imitate an evidence item
        var ev = List.of(new EvidenceItem("L", "V", List.of()));
        assertNotEquals(in("r", "d", "f", "K", null, ev, null).contentKey(),
                in("r", "d", "f", "K", null, null, List.of("E|L|V")).contentKey());
        // label/value boundary
        assertNotEquals(in("r", "d", "f", "K", Map.of("ab", "c"), null, null).contentKey(),
                in("r", "d", "f", "K", Map.of("a", "bc"), null, null).contentKey());
        // unknown boundary and multibyte text
        assertNotEquals(in("r", "d", "f", "K", null, null, List.of("x", "y")).contentKey(),
                in("r", "d", "f", "K", null, null, List.of("x\ny")).contentKey());
        assertNotEquals(in("r", "d", "f", "K", null, null, List.of("é")).contentKey(),
                in("r", "d", "f", "K", null, null, List.of("e")).contentKey());
        // null value differs from the string "null"; refs matter
        assertNotEquals(in("r", "d", "f", "K", null, List.of(new EvidenceItem("a", null, List.of())), null).contentKey(),
                in("r", "d", "f", "K", null, List.of(new EvidenceItem("a", "null", List.of())), null).contentKey());
        assertNotEquals(in("r", "d", "f", "K", null, List.of(new EvidenceItem("a", "v", List.of(new SourceRef("S", 1)))), null).contentKey(),
                in("r", "d", "f", "K", null, List.of(new EvidenceItem("a", "v", List.of(new SourceRef("S", 2)))), null).contentKey());
        // determinism and label-order independence
        assertEquals(in("r", "d", "f", "K", Map.of("x", "1", "y", "2"), null, null).contentKey(),
                in("r2", "d2", "f2", "K", Map.of("y", "2", "x", "1"), null, null).contentKey());
    }
}
