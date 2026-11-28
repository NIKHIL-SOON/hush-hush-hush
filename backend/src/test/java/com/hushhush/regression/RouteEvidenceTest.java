package com.hushhush.regression;

import static com.hushhush.regression.support.Rows.*;
import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.ConformanceChecker;
import com.hushhush.engine.ConformanceKinds;
import com.hushhush.engine.ConformanceResult;
import com.hushhush.engine.RouteAssessment;
import com.hushhush.engine.RouteAssessment.MissingStep;
import com.hushhush.engine.RouteAssessment.OrderPair;
import com.hushhush.engine.RouteEvidence;
import com.hushhush.engine.TimingKinds;
import com.hushhush.explain.DeterministicExplainer;
import com.hushhush.explain.ExplainInput;
import com.hushhush.explain.Explanation;
import com.hushhush.explain.FindingMapper;
import com.hushhush.model.CaseRow;
import com.hushhush.model.EventRow;
import com.hushhush.model.EvidenceItem;
import com.hushhush.model.Finding;
import com.hushhush.model.RawWorkbook;
import com.hushhush.model.SopRow;
import com.hushhush.model.SourceRef;
import com.hushhush.model.Verdict;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * RouteEvidence bridge (Conformance route comparison -> ordinary evidence) through its public API only, with real
 * ConformanceChecker output as the main fixture and hand-built Findings/assessments for guard cases.
 *
 * SOP used: Standard = A(Required), B(Mandatory), C(Required); "Approved alternative" = A(Required), X(Mandatory).
 * route_authorization "Approved" permits both (Standard listed first). Every expected number below is worked out from
 * those rows and the scoring rule score = missing + foreign + (1 if any order inversion); none is read from output.
 * The exact text of the comparison items is a drift guard on the helper's chosen wording, not a spec of the SOP.
 * Written against the v3 source and RouteEvidence v2 (f09cf544): preferred enrich(ConformanceResult), explicit
 * pairing overloads (same-workbook requirement is a caller duty and is NOT asserted as protected), stage guard, exact-item
 * idempotence. Not compiled, not run when written.
 */
class RouteEvidenceTest {

    // ---------------------------------------------------------------- fixtures

    private static final List<SopRow> SOP = List.of(
            sop("Standard", 1, "A", "Required", 2), sop("Standard", 2, "B", "Mandatory", 3), sop("Standard", 3, "C", "Required", 4),
            sop("Approved alternative", 1, "A", "Required", 5), sop("Approved alternative", 2, "X", "Mandatory", 6));

    private static int row = 100;

    private static List<EventRow> seq(String caseId, String... acts) {
        List<EventRow> out = new ArrayList<>();
        for (int i = 0; i < acts.length; i++) {
            int s = 600 + i * 20;
            out.add(ev("s" + caseId + i, caseId, acts[i], "Start", hhmm(s), i + 1, row++));
            out.add(ev("e" + caseId + i, caseId, acts[i], "Complete", hhmm(s + 10), i + 1, row++));
        }
        return out;
    }

    private static String hhmm(int m) {
        return String.format("%02d:%02d", m / 60, m % 60);
    }

    private static ConformanceResult check(List<CaseRow> cases, List<EventRow> events, List<SopRow> sop) {
        RawWorkbook wb = wb("w", cases, events, sop);
        return ConformanceChecker.check(wb, CaseBuilder.build(wb));
    }

    private static ConformanceResult approved(String... acts) {
        return check(List.of(cs("C1", "Completed", "Approved", "09:00", 2)), seq("C1", acts), SOP);
    }

    private static List<Finding> routeBased(ConformanceResult r) {
        return r.findings().stream().filter(f -> Set.of(ConformanceKinds.MISSING_STEP, ConformanceKinds.FOREIGN_STEP,
                ConformanceKinds.ORDER_DEVIATION).contains(f.kind())).toList();
    }

    private static Finding finding(String id, String stage, String caseId, String kind, List<EvidenceItem> ev) {
        return new Finding(id, stage, caseId, kind, Verdict.DEVIATION, "A", ev, List.of("unknown 1"),
                Map.of("closestRoute", "Standard"), List.of(new SourceRef("Event_Log", 7)));
    }

    private static Finding conf(String id, String caseId, String kind) {
        return finding(id, ConformanceKinds.STAGE, caseId, kind, List.of(new EvidenceItem("SOP step", "x", List.of(new SourceRef("SOP", 3)))));
    }

    private static final String NOT_CLOSEST = "Not the closest permitted route by gap count. ";
    private static final String CLOSEST = "Closest permitted route by gap count. ";
    private static final String MID = " (missing steps + foreign steps + 1 if any order is reversed). ";
    private static final String TAIL = ". Calculated comparison, not proof of the route followed. "
            + "No source rows are attached to this item; see the finding's own evidence for rows.";

    private static String text(boolean closest, int score, String counts) {
        return (closest ? CLOSEST : NOT_CLOSEST) + "Score " + score + MID + counts + TAIL;
    }

    private static EvidenceItem item(Finding f, String route) {
        return f.evidence().stream().filter(e -> ("Route comparison: " + route).equals(e.label())).findFirst().orElseThrow();
    }

    private static ConformanceResult resultWith(String caseId, List<RouteAssessment> list) {
        return new ConformanceResult(List.of(), Map.of(), Map.of(caseId, list));
    }

    private static final RouteAssessment SAMPLE_R1 = new RouteAssessment("R1",
            List.of(new MissingStep("B", "Mandatory")), List.of("F1"), List.of(), 2, false);

    // ---------------------------------------------------------------- real checker output, every route item

    /** F1: case has only A. Standard misses B, C (score 2); the alternative misses X (score 1, closest). */
    @Test
    void ambiguousCaseGetsOneItemPerPermittedRouteWithTheCheckersNumbers() {
        var r = approved("A");
        var base = routeBased(r);
        assertEquals(1, base.size());
        assertEquals(ConformanceKinds.MISSING_STEP, base.get(0).kind());
        var f = RouteEvidence.enrich(base.get(0), r);
        assertNotSame(base.get(0), f);
        assertEquals(base.get(0).evidence().size() + 2, f.evidence().size());
        assertEquals(text(false, 2, "2 missing (B [control: Mandatory]; C [control: Required]), 0 foreign, 0 reversed order pair(s)"),
                item(f, "Standard").value());
        assertEquals(text(true, 1, "1 missing (X [control: Mandatory]), 0 foreign, 0 reversed order pair(s)"),
                item(f, "Approved alternative").value());
    }

    /** F2: A,B,C,X. Standard: X foreign, score 1, closest. Alternative: B,C foreign, score 2. */
    @Test
    void hybridCaseShowsForeignStepsPerRoute() {
        var r = approved("A", "B", "C", "X");
        var f = RouteEvidence.enrich(routeBased(r).stream().filter(x -> x.kind().equals(ConformanceKinds.FOREIGN_STEP)).findFirst().orElseThrow(), r);
        assertEquals(text(true, 1, "0 missing, 1 foreign (X), 0 reversed order pair(s)"), item(f, "Standard").value());
        assertEquals(text(false, 2, "0 missing, 2 foreign (B; C), 0 reversed order pair(s)"), item(f, "Approved alternative").value());
    }

    /** F3: A,C,B. Standard has one reversed pair (C before B), score 1. The alternative misses X and has C, B foreign: 3. */
    @Test
    void orderGapIsInTheComparisonItem() {
        var r = approved("A", "C", "B");
        var base = routeBased(r).stream().filter(x -> x.kind().equals(ConformanceKinds.ORDER_DEVIATION)).findFirst().orElseThrow();
        var f = RouteEvidence.enrich(base, r);
        assertEquals(text(true, 1, "0 missing, 0 foreign, 1 reversed order pair(s) (C before B in the case, reversed by this route)"),
                item(f, "Standard").value());
        assertTrue(item(f, "Approved alternative").value().startsWith(NOT_CLOSEST + "Score 3 ("), item(f, "Approved alternative").value());
    }

    /** Tie: S1,S2 vs T1,T2; case S1,T1. Both routes score 2 and both are shown as closest. */
    @Test
    void tiedRoutesAreBothShownAsClosest() {
        var sop = List.of(sop("Standard", 1, "S1", "Required", 2), sop("Standard", 2, "S2", "Mandatory", 3),
                sop("Approved alternative", 1, "T1", "Required", 4), sop("Approved alternative", 2, "T2", "Required", 5));
        var r = check(List.of(cs("C1", "Completed", "Approved", "09:00", 2)), seq("C1", "S1", "T1"), sop);
        var f = RouteEvidence.enrich(routeBased(r).get(0), r);
        assertEquals(text(true, 2, "1 missing (S2 [control: Mandatory]), 1 foreign (T1), 0 reversed order pair(s)"), item(f, "Standard").value());
        assertEquals(text(true, 2, "1 missing (T2 [control: Required]), 1 foreign (S1), 0 reversed order pair(s)"), item(f, "Approved alternative").value());
    }

    /** Every route-based finding of the case carries the full comparison, in the checker's route order. */
    @Test
    void everyRouteBasedFindingOfTheCaseGetsTheFullComparisonInRouteOrder() {
        var r = approved("A", "B", "C", "X");
        var out = RouteEvidence.enrich(r);
        assertEquals(r.findings().size(), out.size());
        int enriched = 0;
        for (int i = 0; i < out.size(); i++) {
            var before = r.findings().get(i);
            var after = out.get(i);
            assertEquals(before.findingId(), after.findingId(), "same order");
            if (routeBased(r).contains(before)) {
                enriched++;
                List<EvidenceItem> added = after.evidence().subList(before.evidence().size(), after.evidence().size());
                assertEquals(List.of("Route comparison: Standard", "Route comparison: Approved alternative"),
                        added.stream().map(EvidenceItem::label).toList());
                assertEquals(before.evidence(), after.evidence().subList(0, before.evidence().size()), "original evidence first, unchanged");
            } else {
                assertSame(before, after, before.kind() + " is not route based");
            }
        }
        assertTrue(enriched >= 1);
    }

    // ---------------------------------------------------------------- unchanged fields, refs, immutability

    @Test
    void enrichedFindingKeepsEveryOtherFieldAndInventsNoRefs() {
        var r = approved("A");
        var base = routeBased(r).get(0);
        var f = RouteEvidence.enrich(base, r);
        assertEquals(base.findingId(), f.findingId());
        assertEquals(base.stage(), f.stage());
        assertEquals(base.caseId(), f.caseId());
        assertEquals(base.kind(), f.kind());
        assertEquals(base.verdict(), f.verdict());
        assertEquals(base.activity(), f.activity());
        assertEquals(base.unknowns(), f.unknowns());
        assertEquals(base.labels(), f.labels());
        assertEquals(base.refs(), f.refs());
        for (int i = base.evidence().size(); i < f.evidence().size(); i++) {
            assertEquals(List.of(), f.evidence().get(i).refs(), "no source refs are invented for a calculated item");
        }
    }

    @Test
    void enrichDoesNotChangeItsInputsAndReturnsUnmodifiableResults() {
        var r = approved("A");
        var base = routeBased(r).get(0);
        int evBefore = base.evidence().size();
        var assessments = r.routeAssessments().get("C1");
        var copyOfAssessments = List.copyOf(assessments);
        var out = RouteEvidence.enrich(r);
        assertEquals(evBefore, base.evidence().size());
        assertEquals(copyOfAssessments, r.routeAssessments().get("C1"));
        assertThrows(UnsupportedOperationException.class, () -> out.add(null));
        assertThrows(UnsupportedOperationException.class, () -> out.get(0).evidence().add(null));
    }

    // ---------------------------------------------------------------- exact wording of the item (hand-built assessments)

    /** Numbers are copied, not recomputed: score 5 is kept although the lists would give 4. Blank control gets no bracket. */
    @Test
    void itemTextCopiesTheRecordAndBlankOrNullControlHasNoBracket() {
        var a = new RouteAssessment("R1",
                List.of(new MissingStep("B", "Mandatory"), new MissingStep("C", ""), new MissingStep("D", null)),
                List.of("F1", "F2"), List.of(new OrderPair("C", "B")), 5, false);
        var items = RouteEvidence.toEvidence(List.of(a));
        assertEquals(1, items.size());
        assertEquals("Route comparison: R1", items.get(0).label());
        assertEquals(List.of(), items.get(0).refs());
        assertEquals(text(false, 5, "3 missing (B [control: Mandatory]; C; D), 2 foreign (F1; F2), "
                + "1 reversed order pair(s) (C before B in the case, reversed by this route)"), items.get(0).value());
    }

    @Test
    void emptyListsReadAsZeroAndRouteOrderIsKept() {
        var a = new RouteAssessment("Z route", List.of(), List.of(), List.of(), 0, true);
        var b = new RouteAssessment("A route", List.of(), List.of(), List.of(), 0, true);
        var items = RouteEvidence.toEvidence(List.of(a, b));
        assertEquals(List.of("Route comparison: Z route", "Route comparison: A route"), items.stream().map(EvidenceItem::label).toList());
        assertEquals(text(true, 0, "0 missing, 0 foreign, 0 reversed order pair(s)"), items.get(0).value());
        assertEquals(List.of(), RouteEvidence.toEvidence(null));
        assertEquals(List.of(), RouteEvidence.toEvidence(List.of()));
    }

    // ---------------------------------------------------------------- when nothing applies the SAME instance comes back

    @Test
    void nonRouteBasedKindsAreReturnedUnchanged() {
        var res = resultWith("C1", List.of(SAMPLE_R1));
        for (String k : List.of(ConformanceKinds.REPEATED_STEP, ConformanceKinds.UNAUTHORIZED_ROUTE, ConformanceKinds.INCOMPLETE_CASE,
                ConformanceKinds.ROUTE_UNKNOWN, ConformanceKinds.PAIRING_UNRELIABLE, ConformanceKinds.STATUS_UNRECOGNISED)) {
            var f = conf("F-" + k, "C1", k);
            assertSame(f, RouteEvidence.enrich(f, res), k);
        }
    }

    @Test
    void noResultNoCaseIdNoAssessmentOrEmptyAssessmentReturnsTheSameFinding() {
        var f = conf("F1", "C1", ConformanceKinds.MISSING_STEP);
        assertSame(f, RouteEvidence.enrich(f, null));
        var noCase = conf("F2", null, ConformanceKinds.MISSING_STEP);
        assertSame(noCase, RouteEvidence.enrich(noCase, resultWith("C1", List.of(SAMPLE_R1))));
        assertSame(f, RouteEvidence.enrich(f, resultWith("C2", List.of(SAMPLE_R1))), "assessments belong to another case");
        assertSame(f, RouteEvidence.enrich(f, resultWith("C1", List.of())));
        assertSame(f, RouteEvidence.enrich(f, new ConformanceResult(List.of(), Map.of())));
    }

    @Test
    void enrichIsIdempotentAndASecondPassNeverDuplicatesTheItems() {
        var r = approved("A");
        var once = RouteEvidence.enrich(routeBased(r).get(0), r);
        var twice = RouteEvidence.enrich(once, r);
        assertSame(once, twice);
        assertEquals(once.evidence().size(), twice.evidence().size());
        var all1 = RouteEvidence.enrichAll(r.findings(), r);
        var all2 = RouteEvidence.enrichAll(all1, r);
        assertEquals(all1, all2);
    }

    /**
     * v2 idempotence is by EXACT item (label, value and refs), never by label prefix. Original evidence stays first,
     * in order; only missing expected items are appended, in assessment order.
     */
    @Test
    void idempotenceIsByExactItemAndPartialPresenceKeepsTheOtherRoutes() {
        var r2 = new RouteAssessment("R2", List.of(), List.of("F2"), List.of(), 1, false);
        var res = resultWith("C1", List.of(SAMPLE_R1, r2));
        var expected = RouteEvidence.toEvidence(List.of(SAMPLE_R1, r2));
        var orig = new EvidenceItem("SOP step", "x", List.of());

        // nothing present: both appended after the original
        var none = finding("F0", ConformanceKinds.STAGE, "C1", ConformanceKinds.MISSING_STEP, List.of(orig));
        assertEquals(List.of(orig, expected.get(0), expected.get(1)), RouteEvidence.enrich(none, res).evidence());

        // all exact items already present: same instance
        var full = finding("F1", ConformanceKinds.STAGE, "C1", ConformanceKinds.MISSING_STEP, List.of(orig, expected.get(0), expected.get(1)));
        assertSame(full, RouteEvidence.enrich(full, res));

        // only the SECOND route is present: the first is appended after it, the second is not duplicated
        var part = finding("F2", ConformanceKinds.STAGE, "C1", ConformanceKinds.MISSING_STEP, List.of(orig, expected.get(1)));
        var partOut = RouteEvidence.enrich(part, res);
        assertEquals(List.of(orig, expected.get(1), expected.get(0)), partOut.evidence());
        assertSame(partOut, RouteEvidence.enrich(partOut, res), "a second pass finds nothing missing");

        // same label, different value: not the comparison, so the exact item is still added and the other item is kept
        var other = new EvidenceItem(expected.get(0).label(), "something else", List.of());
        var clash = finding("F3", ConformanceKinds.STAGE, "C1", ConformanceKinds.MISSING_STEP, List.of(other));
        assertEquals(List.of(other, expected.get(0), expected.get(1)), RouteEvidence.enrich(clash, res).evidence());

        // same label and value but with refs: not equal to the expected item (refs differ), so it is added too
        var withRefs = new EvidenceItem(expected.get(0).label(), expected.get(0).value(), List.of(new SourceRef("SOP", 3)));
        var refsClash = finding("F4", ConformanceKinds.STAGE, "C1", ConformanceKinds.MISSING_STEP, List.of(withRefs));
        assertEquals(List.of(withRefs, expected.get(0), expected.get(1)), RouteEvidence.enrich(refsClash, res).evidence());

        // other labels with similar text, and a null label, never throw and never suppress
        var odd = finding("F5", ConformanceKinds.STAGE, "C1", ConformanceKinds.MISSING_STEP,
                List.of(new EvidenceItem("route comparison: R1", "v", List.of()), new EvidenceItem("Route comparison", "v", List.of()),
                        new EvidenceItem(null, "v", List.of())));
        assertEquals(5, RouteEvidence.enrich(odd, res).evidence().size());
    }

    /** All other fields are copied unchanged when items are added (partial presence included). */
    @Test
    void everyOtherFieldIsKeptWhenAnItemIsAddedToAPartialFinding() {
        var res = resultWith("C1", List.of(SAMPLE_R1));
        var base = finding("F9", ConformanceKinds.STAGE, "C1", ConformanceKinds.ORDER_DEVIATION, List.of());
        var out = RouteEvidence.enrich(base, res);
        assertEquals(List.of(RouteEvidence.toEvidence(List.of(SAMPLE_R1)).get(0)), out.evidence());
        assertEquals(base.findingId(), out.findingId());
        assertEquals(base.stage(), out.stage());
        assertEquals(base.caseId(), out.caseId());
        assertEquals(base.kind(), out.kind());
        assertEquals(base.verdict(), out.verdict());
        assertEquals(base.activity(), out.activity());
        assertEquals(base.unknowns(), out.unknowns());
        assertEquals(base.labels(), out.labels());
        assertEquals(base.refs(), out.refs());
    }

    // ---------------------------------------------------------------- null handling and list API

    @Test
    void nullFindingThrowsAndListFormsHandleNull() {
        assertThrows(IllegalArgumentException.class, () -> RouteEvidence.enrich(null, null));
        var res = resultWith("C1", List.of(SAMPLE_R1));
        assertEquals(List.of(), RouteEvidence.enrichAll(null, res));
        assertEquals(List.of(), RouteEvidence.enrichAll(List.of(), res));
        var a = conf("F1", "C1", ConformanceKinds.MISSING_STEP);
        var b = conf("F2", "C1", ConformanceKinds.REPEATED_STEP);
        var out = RouteEvidence.enrichAll(List.of(a, b), null);
        assertSame(a, out.get(0));
        assertSame(b, out.get(1));
        var withNull = new ArrayList<Finding>();
        withNull.add(a);
        withNull.add(null);
        assertThrows(IllegalArgumentException.class, () -> RouteEvidence.enrichAll(withNull, res));
        assertEquals(List.of(), RouteEvidence.enrich((ConformanceResult) null), "preferred form: null result gives an empty list");
        assertEquals(List.of(), RouteEvidence.enrich(new ConformanceResult(List.of(), Map.of())));
    }

    // ---------------------------------------------------------------- stage and dataset scoping

    /** A Timing finding on the same case is never touched (its kind is not route based). */
    @Test
    void timingFindingOnTheSameCaseIdIsUnchanged() {
        var res = resultWith("C1", List.of(SAMPLE_R1));
        var t = finding("TIMING:NEGATIVE_WAIT:00001", TimingKinds.STAGE, "C1", TimingKinds.NEGATIVE_WAIT, List.of());
        assertSame(t, RouteEvidence.enrich(t, res));
        var u = finding("TIMING:UNPAIRED_STEP_EXCLUDED:00001", TimingKinds.STAGE, "C1", TimingKinds.UNPAIRED_STEP_EXCLUDED, List.of());
        assertSame(u, RouteEvidence.enrich(u, res));
    }

    /** v2 stage guard: a route-based kind code from another stage on the same case id is not enriched. */
    @Test
    void sameKindFromAnotherStageIsNotEnriched() {
        var res = resultWith("C1", List.of(SAMPLE_R1));
        var other = finding("OTHER:MISSING_STEP:00001", "TIMING", "C1", ConformanceKinds.MISSING_STEP, List.of());
        assertSame(other, RouteEvidence.enrich(other, res));
        var same = finding("CONFORMANCE:MISSING_STEP:00001", ConformanceKinds.STAGE, "C1", ConformanceKinds.MISSING_STEP, List.of());
        assertEquals(1, RouteEvidence.enrich(same, res).evidence().size(), "same kind and case id in the CONFORMANCE stage is enriched");
    }

    /** Case ids repeat across workbooks. Each workbook's findings enriched with its OWN result carry its own routes. */
    @Test
    void sameCaseIdInTwoWorkbooksGetsEachWorkbooksOwnComparison() {
        var sopB = List.of(sop("Standard", 1, "A", "Required", 2), sop("Standard", 2, "B", "Mandatory", 3), sop("Standard", 3, "C", "Required", 4),
                sop("Approved alternative", 1, "A", "Required", 5), sop("Approved alternative", 2, "Y", "Mandatory", 6));
        var ra = approved("A");
        var rb = check(List.of(cs("C1", "Completed", "Approved", "09:00", 2)), seq("C1", "A"), sopB);
        var fa = RouteEvidence.enrich(ra).stream().filter(f -> f.kind().equals(ConformanceKinds.MISSING_STEP)).findFirst().orElseThrow();
        var fb = RouteEvidence.enrich(rb).stream().filter(f -> f.kind().equals(ConformanceKinds.MISSING_STEP)).findFirst().orElseThrow();
        assertTrue(item(fa, "Approved alternative").value().contains("X [control: Mandatory]"));
        assertTrue(item(fb, "Approved alternative").value().contains("Y [control: Mandatory]"));
        assertFalse(item(fb, "Approved alternative").value().contains("X ["));
    }

    /** Two cases in one workbook: each finding gets only its own case's comparison. */
    @Test
    void findingsGetOnlyTheirOwnCasesComparison() {
        var cases = List.of(cs("C1", "Completed", "Approved", "09:00", 2), cs("C2", "Completed", "Approved", "09:00", 3));
        var events = new ArrayList<EventRow>();
        events.addAll(seq("C1", "A"));
        events.addAll(seq("C2", "A", "B", "C", "X"));
        var r = check(cases, events, SOP);
        var out = RouteEvidence.enrich(r);
        var c1 = out.stream().filter(f -> "C1".equals(f.caseId()) && f.kind().equals(ConformanceKinds.MISSING_STEP)).findFirst().orElseThrow();
        var c2 = out.stream().filter(f -> "C2".equals(f.caseId()) && f.kind().equals(ConformanceKinds.FOREIGN_STEP)).findFirst().orElseThrow();
        assertTrue(item(c1, "Standard").value().contains("2 missing (B [control: Mandatory]; C [control: Required])"));
        assertTrue(item(c2, "Standard").value().contains("1 foreign (X)"));
        assertFalse(item(c2, "Standard").value().contains("missing ("), "C2's comparison has no missing steps");
    }

    /**
     * Preferred entry point: enrich(result) pairs each finding with ITS OWN result. Two workbooks with the same case id
     * and different SOPs each keep their own comparison, and enriching one does not touch the other.
     */
    @Test
    void preferredEntryPointKeepsTwoResultsWithTheSameCaseIdIsolated() {
        var sopB = List.of(sop("Standard", 1, "A", "Required", 2), sop("Standard", 2, "B", "Mandatory", 3), sop("Standard", 3, "C", "Required", 4),
                sop("Approved alternative", 1, "A", "Required", 5), sop("Approved alternative", 2, "Y", "Mandatory", 6));
        var ra = approved("A");
        var rb = check(List.of(cs("C1", "Completed", "Approved", "09:00", 2)), seq("C1", "A"), sopB);
        var outA = RouteEvidence.enrich(ra);
        var outB = RouteEvidence.enrich(rb);
        var fa = outA.stream().filter(f -> f.kind().equals(ConformanceKinds.MISSING_STEP)).findFirst().orElseThrow();
        var fb = outB.stream().filter(f -> f.kind().equals(ConformanceKinds.MISSING_STEP)).findFirst().orElseThrow();
        assertEquals(text(true, 1, "1 missing (X [control: Mandatory]), 0 foreign, 0 reversed order pair(s)"), item(fa, "Approved alternative").value());
        assertEquals(text(true, 1, "1 missing (Y [control: Mandatory]), 0 foreign, 0 reversed order pair(s)"), item(fb, "Approved alternative").value());
        assertEquals(ra.findings().size(), outA.size());
        assertEquals(rb.findings().size(), outB.size());
        // enriching B again after A changes nothing about A
        assertEquals(outA, RouteEvidence.enrich(ra));
    }

    /** enrich(result) equals enrichAll(result.findings(), result) and leaves non-route findings as the same instances. */
    @Test
    void preferredEntryPointMatchesExplicitPairingOfTheSameResult() {
        var cases = List.of(cs("C1", "Completed", "Approved", "09:00", 2), cs("C2", "In progress", "Approved", "09:00", 3));
        var events = new ArrayList<EventRow>();
        events.addAll(seq("C1", "A", "B", "C", "X"));
        events.addAll(seq("C2", "A"));
        var r = check(cases, events, SOP);
        var viaPreferred = RouteEvidence.enrich(r);
        assertEquals(RouteEvidence.enrichAll(r.findings(), r), viaPreferred);
        for (int i = 0; i < viaPreferred.size(); i++) {
            var before = r.findings().get(i);
            if (!routeBased(r).contains(before)) assertSame(before, viaPreferred.get(i), before.kind());
        }
    }

    // ---------------------------------------------------------------- end to end: checker -> enrich -> mapper -> explainer

    @Test
    void checkerToEnrichToMapperToDeterministicExplanationKeepsEvidenceAndBasis() {
        var r = approved("A");
        var base = routeBased(r).get(0);
        var f = RouteEvidence.enrich(r).stream().filter(x -> x.findingId().equals(base.findingId())).findFirst().orElseThrow();
        ExplainInput in = FindingMapper.toInput("run-1", "ds-a", f);
        assertEquals("DEVIATION", in.labels().get("verdict"));
        assertEquals("Approved alternative", in.labels().get("closestRoute"));
        assertEquals("2", in.labels().get("routeCount"));
        assertEquals(f.evidence(), in.evidence());
        Explanation e = new DeterministicExplainer().explain(in);
        assertEquals(Explanation.Source.DETERMINISTIC, e.source());
        assertEquals("run-1", e.runId());
        assertEquals("ds-a", e.datasetId());
        assertEquals(base.findingId(), e.findingId());
        // every evidence item, original and added, is shown as a line "label: value"
        for (EvidenceItem it : f.evidence()) {
            assertTrue(e.evidenceLines().stream().anyMatch(l -> l.startsWith(it.label() + ": " + it.value())), it.label());
        }
        assertTrue(e.evidenceLines().stream().anyMatch(l -> l.startsWith("Route comparison: Standard: " + NOT_CLOSEST + "Score 2")));
        assertTrue(e.evidenceLines().stream().anyMatch(l -> l.startsWith("Route comparison: Approved alternative: " + CLOSEST + "Score 1")));
        assertTrue(e.evidenceLines().stream().anyMatch(l -> l.startsWith("Closest permitted route by gap count: Approved alternative")));
        assertTrue(e.summary().contains("closest permitted route by gap count, which does not show which route was followed"), e.summary());
        assertFalse(e.summary().toLowerCase().contains("violation"));
        assertFalse(e.summary().toLowerCase().contains("fault"));
        assertEquals(f.unknowns(), e.caveats());
        // the route items change the content key; run and dataset identity change the key but not the content key
        var plain = FindingMapper.toInput("run-1", "ds-a", base);
        assertNotEquals(plain.contentKey(), in.contentKey());
        var other = FindingMapper.toInput("run-2", "ds-b", f);
        assertNotEquals(in.key(), other.key());
        assertEquals(in.contentKey(), other.contentKey());
    }

    @Test
    void tieIsStatedInTheExplanationAndTheComparisonStillListsBothRoutes() {
        var sop = List.of(sop("Standard", 1, "S1", "Required", 2), sop("Standard", 2, "S2", "Mandatory", 3),
                sop("Approved alternative", 1, "T1", "Required", 4), sop("Approved alternative", 2, "T2", "Required", 5));
        var r = check(List.of(cs("C1", "Completed", "Approved", "09:00", 2)), seq("C1", "S1", "T1"), sop);
        var f = RouteEvidence.enrich(routeBased(r).get(0), r);
        var e = new DeterministicExplainer().explain(FindingMapper.toInput("run-1", "ds-a", f));
        assertTrue(e.evidenceLines().stream().anyMatch(l -> l.contains("tie with another permitted route")));
        assertEquals(2, e.evidenceLines().stream().filter(l -> l.startsWith("Route comparison: ")).count());
    }

    @Test
    void aFindingThatWasNotEnrichedExplainsWithoutRouteLinesAndDoesNotFail() {
        var r = check(List.of(cs("C1", "Completed", "Standard", "09:00", 2)), seq("C1", "A"), SOP);
        var f = RouteEvidence.enrich(r).get(0);
        assertTrue(r.routeAssessments().isEmpty(), "one permitted route: no assessment");
        var e = new DeterministicExplainer().explain(FindingMapper.toInput("run-1", "ds-a", f));
        assertTrue(e.evidenceLines().stream().noneMatch(l -> l.startsWith("Route comparison: ")));
    }
}
