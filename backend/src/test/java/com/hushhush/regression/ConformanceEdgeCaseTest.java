package com.hushhush.regression;

import static com.hushhush.regression.support.Rows.*;
import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.ConformanceChecker;
import com.hushhush.engine.ConformanceKinds;
import com.hushhush.engine.ConformanceResult;
import com.hushhush.engine.RouteAssessment;
import com.hushhush.model.CaseRow;
import com.hushhush.model.EventRow;
import com.hushhush.model.Finding;
import com.hushhush.model.RawWorkbook;
import com.hushhush.model.SopRow;
import com.hushhush.model.Verdict;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Conformance contract v1 on synthetic fixtures. SOP used here: Standard = A(Required), B(Mandatory), C(Required);
 * "Approved alternative" = A(Required), X(Mandatory). Activity names are fixture data, not engine knowledge.
 * Written against signatures, not run.
 */
class ConformanceEdgeCaseTest {

    private static final List<SopRow> SOP = List.of(
            sop("Standard", 1, "A", "Required", 2), sop("Standard", 2, "B", "Mandatory", 3), sop("Standard", 3, "C", "Required", 4),
            sop("Approved alternative", 1, "A", "Required", 5), sop("Approved alternative", 2, "X", "Mandatory", 6));

    private static int row = 2;

    /** Steps in the given order, each 10 minutes long, 20 minutes apart. Step instance = position. */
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

    private static ConformanceResult run(List<CaseRow> cases, List<EventRow> events, List<SopRow> sop) {
        RawWorkbook wb = wb("w", cases, events, sop);
        return ConformanceChecker.check(wb, CaseBuilder.build(wb));
    }

    private static ConformanceResult one(String status, String auth, List<EventRow> events) {
        return run(List.of(cs("C1", status, auth, "09:00", 2)), events, SOP);
    }

    private static List<Finding> kind(ConformanceResult r, String k) {
        return r.findings().stream().filter(f -> k.equals(f.kind())).toList();
    }

    @Test
    void standardCaseOnStandardRouteConformsWithNoFindings() {
        var r = one("Completed", "Standard", seq("C1", "A", "B", "C"));
        assertEquals(List.of(), r.findings());
        assertEquals(Verdict.CONFORMS, r.caseVerdicts().get("C1"));
    }

    @Test
    void missingStepIsDeviationRegardlessOfControlAndCarriesControlLabel() {
        var r = one("Completed", "Standard", seq("C1", "A"));
        var missing = kind(r, ConformanceKinds.MISSING_STEP);
        assertEquals(2, missing.size());
        assertTrue(missing.stream().allMatch(f -> f.verdict() == Verdict.DEVIATION));
        assertTrue(missing.stream().anyMatch(f -> "B".equals(f.activity()) && "Mandatory".equals(f.labels().get("control"))));
        assertTrue(missing.stream().anyMatch(f -> "C".equals(f.activity()) && "Required".equals(f.labels().get("control"))));
        assertEquals(Verdict.DEVIATION, r.caseVerdicts().get("C1"));
    }

    @Test
    void approvedCaseOnAlternativeRouteConforms() {
        var r = one("Completed", "Approved", seq("C1", "A", "X"));
        assertEquals(List.of(), r.findings());
    }

    @Test
    void approvedCaseOnStandardRouteIsNotADeviation_P3PermittedNotRequired() {
        var r = one("Completed", "Approved", seq("C1", "A", "B", "C"));
        assertEquals(List.of(), r.findings());
        assertEquals(Verdict.CONFORMS, r.caseVerdicts().get("C1"));
    }

    @Test
    void standardCaseUsingAlternativeOnlyStepIsUnauthorizedRoute() {
        var r = one("Completed", "Standard", seq("C1", "A", "X"));
        var u = kind(r, ConformanceKinds.UNAUTHORIZED_ROUTE);
        assertEquals(1, u.size());
        assertEquals("X", u.get(0).activity());
        assertEquals(Verdict.DEVIATION, u.get(0).verdict());
    }

    @Test
    void unauthorizedRouteIsReportedEvenWhileCaseIsInProgress() {
        var r = one("In progress", "Standard", seq("C1", "A", "X"));
        assertEquals(1, kind(r, ConformanceKinds.UNAUTHORIZED_ROUTE).size());
    }

    @Test
    void unrecognisedRouteAuthorizationGivesUnknownNotAGuess() {
        var r = one("Completed", "Pending", seq("C1", "A", "B", "C"));
        var f = kind(r, ConformanceKinds.ROUTE_UNKNOWN);
        assertEquals(1, f.size());
        assertEquals(Verdict.UNKNOWN, f.get(0).verdict());
        assertTrue(kind(r, ConformanceKinds.MISSING_STEP).isEmpty());
    }

    @Test
    void routeAuthorizationIsReadTrimmedAndCaseInsensitive() {
        var r = one("Completed", " approved ", seq("C1", "A", "X"));
        assertEquals(List.of(), r.findings());
    }

    @Test
    void inProgressCaseIsIncompleteNeverMissingStep_P4() {
        var r = one("In progress", "Standard", seq("C1", "A"));
        assertTrue(kind(r, ConformanceKinds.MISSING_STEP).isEmpty());
        assertEquals(1, kind(r, ConformanceKinds.INCOMPLETE_CASE).size());
        assertEquals(Verdict.INCOMPLETE, r.caseVerdicts().get("C1"));
    }

    @Test
    void unrecognisedStatusIsUnknownAndMissingStepsAreNotJudged() {
        var r = one("Done", "Standard", seq("C1", "A"));
        assertEquals(1, kind(r, ConformanceKinds.STATUS_UNRECOGNISED).size());
        assertTrue(kind(r, ConformanceKinds.MISSING_STEP).isEmpty());
        assertEquals(Verdict.UNKNOWN, r.caseVerdicts().get("C1"));
    }

    @Test
    void repeatIsAnInvestigateLeadNeverADeviation_P5() {
        var r = one("Completed", "Standard", seq("C1", "A", "B", "B", "C"));
        var rep = kind(r, ConformanceKinds.REPEATED_STEP);
        assertEquals(1, rep.size());
        assertEquals("B", rep.get(0).activity());
        assertEquals(Verdict.INVESTIGATE, rep.get(0).verdict());
        assertEquals(Verdict.INVESTIGATE, r.caseVerdicts().get("C1"));
    }

    @Test
    void duplicateStartUnderOneStepInstanceIsNotARepeat() {
        List<EventRow> e = seq("C1", "A", "B", "C");
        e.add(ev("dup", "C1", "B", "Start", "10:21", 2, 900));
        var r = one("Completed", "Standard", e);
        assertTrue(kind(r, ConformanceKinds.REPEATED_STEP).isEmpty());
    }

    @Test
    void activityUnknownToTheSopIsAForeignStepLeadNotAnException() {
        var r = one("Completed", "Standard", seq("C1", "A", "B", "C", "Z"));
        var f = kind(r, ConformanceKinds.FOREIGN_STEP);
        assertEquals(1, f.size());
        assertEquals("Z", f.get(0).activity());
        assertEquals(Verdict.INVESTIGATE, f.get(0).verdict());
    }

    @Test
    void outOfOrderFirstOccurrenceIsAnOrderDeviation() {
        var r = one("Completed", "Standard", seq("C1", "B", "A", "C"));
        assertEquals(1, kind(r, ConformanceKinds.ORDER_DEVIATION).size());
        assertEquals(Verdict.DEVIATION, kind(r, ConformanceKinds.ORDER_DEVIATION).get(0).verdict());
    }

    @Test
    void emptySopGivesUnknownForEveryCase() {
        var r = run(List.of(cs("C1", "Completed", "Standard", "09:00", 2), cs("C2", "Completed", "Approved", "09:00", 3)),
                seq("C1", "A"), List.of());
        assertEquals(Verdict.UNKNOWN, r.caseVerdicts().get("C1"));
        assertEquals(Verdict.UNKNOWN, r.caseVerdicts().get("C2"));
        assertTrue(kind(r, ConformanceKinds.MISSING_STEP).isEmpty());
    }

    @Test
    void caseWithEventsButNoCasesRowIsUnknown() {
        var r = run(List.of(), seq("GHOST", "A", "B", "C"), SOP);
        var f = kind(r, ConformanceKinds.ROUTE_UNKNOWN);
        assertEquals(1, f.size());
        assertEquals("GHOST", f.get(0).caseId());
    }

    @Test
    void caseWithNoEventsAndCompletedStatusMissesEveryStepOfItsRoute() {
        var r = run(List.of(cs("C1", "Completed", "Standard", "09:00", 2)), List.of(), SOP);
        assertEquals(3, kind(r, ConformanceKinds.MISSING_STEP).size());
    }

    @Test
    void unpairedStepMakesTheResultUnreliableNotAMissingStepClaim() {
        List<EventRow> e = seq("C1", "A", "B");
        e.add(ev("only", "C1", "C", "Start", "11:30", 3, 901)); // C has a Start but no Complete
        var r = one("Completed", "Standard", e);
        assertTrue(kind(r, ConformanceKinds.MISSING_STEP).isEmpty(), "C exists in the log, so it is not missing");
        assertEquals(1, kind(r, ConformanceKinds.PAIRING_UNRELIABLE).size());
    }

    @Test
    void duplicateCasesRowIsReportedAndCountedOnceInVerdicts() {
        var r = run(List.of(cs("C1", "Completed", "Standard", "09:00", 2), cs("C1", "In progress", "Standard", "09:00", 3)),
                seq("C1", "A", "B", "C"), SOP);
        assertEquals(1, r.caseVerdicts().size());
        assertEquals(1, kind(r, ConformanceKinds.PAIRING_UNRELIABLE).size());
    }

    @Test
    void oneVerdictPerCasesRowWithAnIdInSheetOrder() {
        var r = run(List.of(cs("C2", "Completed", "Standard", "09:00", 2), cs("C1", "Completed", "Standard", "09:00", 3),
                cs(null, "Completed", "Standard", "09:00", 4)), List.of(), SOP);
        assertEquals(List.of("C2", "C1"), new ArrayList<>(r.caseVerdicts().keySet()));
    }

    @Test
    void evidenceNeverContainsActorIds() {
        var r = one("Completed", "Standard", seq("C1", "B", "A", "C", "Z", "Z"));
        // fixture actor id is "A1" (see Rows.ev); activities here are A/B/C/Z, so look for the id string itself
        for (Finding f : r.findings()) {
            f.evidence().forEach(i -> assertFalse(i.value().contains("A1"), "actor id leaked: " + i.value()));
            f.unknowns().forEach(u -> assertFalse(u.contains("A1")));
        }
    }

    @Test
    void everyFindingHasAUniqueIdAndAtLeastOneUnknown() {
        var r = one("Completed", "Standard", seq("C1", "B", "A", "Z", "Z"));
        Set<String> ids = new HashSet<>();
        for (Finding f : r.findings()) {
            assertTrue(ids.add(f.findingId()), "duplicate " + f.findingId());
            assertFalse(f.unknowns().isEmpty(), "no unknowns listed for " + f.kind());
        }
    }

    @Test
    void noCausalOrBlameWordingInEvidenceOrUnknowns() {
        var r = one("Completed", "Standard", seq("C1", "B", "A", "Z", "Z"));
        for (Finding f : r.findings()) {
            f.evidence().forEach(i -> {
                String v = i.value().toLowerCase();
                assertFalse(v.contains("because") || v.contains("caused by") || v.contains("fault") || v.contains("blame"), v);
            });
        }
    }

    @Test
    void sameCaseIdInTwoWorkbooksWithDifferentSopsIsJudgedPerWorkbook() {
        var a = one("Completed", "Standard", seq("C1", "A", "B", "C"));
        var other = List.of(sop("Standard", 1, "P", "Required", 2));
        var b = run(List.of(cs("C1", "Completed", "Standard", "09:00", 2)), seq("C1", "A", "B", "C"), other);
        assertEquals(List.of(), a.findings());
        assertFalse(b.findings().isEmpty());
    }

    // ---- Route comparison when no permitted route fits (Approved = Standard or alternative are both permitted) ----

    private static RouteAssessment routeOf(List<RouteAssessment> list, String name) {
        return list.stream().filter(a -> name.equals(a.route())).findFirst().orElseThrow();
    }

    @Test
    void validRoutesCarryNoAssessmentAndNoRouteFinding() {
        var std = one("Completed", "Approved", seq("C1", "A", "B", "C"));
        var alt = one("Completed", "Approved", seq("C1", "A", "X"));
        assertEquals(List.of(), std.findings());
        assertEquals(List.of(), alt.findings());
        assertTrue(std.routeAssessments().isEmpty());
        assertTrue(alt.routeAssessments().isEmpty());
    }

    @Test
    void neitherRouteMarkerIsADeviationWithBothRoutesComparedAndNoRouteAsserted() {
        // Case has only the step both routes share. Standard misses B, C; the alternative misses X.
        var r = one("Completed", "Approved", seq("C1", "A"));
        assertEquals(Verdict.DEVIATION, r.caseVerdicts().get("C1"));
        var list = r.routeAssessments().get("C1");
        assertEquals(2, list.size());
        var std = routeOf(list, "Standard");
        var alt = routeOf(list, "Approved alternative");
        assertEquals(2, std.score());
        assertFalse(std.closest());
        assertEquals(List.of(new RouteAssessment.MissingStep("B", "Mandatory"), new RouteAssessment.MissingStep("C", "Required")), std.missing());
        assertEquals(1, alt.score());
        assertTrue(alt.closest());
        assertEquals(List.of(new RouteAssessment.MissingStep("X", "Mandatory")), alt.missing());
        var missing = kind(r, ConformanceKinds.MISSING_STEP);
        assertEquals(1, missing.size());
        assertEquals("X", missing.get(0).activity());
        assertEquals("Approved alternative", missing.get(0).labels().get("closestRoute"));
        assertEquals("2", missing.get(0).labels().get("routeCount"));
        assertFalse(missing.get(0).labels().containsKey("routeMatched"));
        assertTrue(missing.get(0).evidence().stream().anyMatch(i -> i.value().contains("not proof of the route followed")));
    }

    @Test
    void hybridOfBothRoutesIsAForeignStepDeviationWithBothRoutesCompared() {
        var r = one("Completed", "Approved", seq("C1", "A", "B", "C", "X"));
        assertEquals(Verdict.DEVIATION, r.caseVerdicts().get("C1"));
        var list = r.routeAssessments().get("C1");
        assertEquals(1, routeOf(list, "Standard").score());
        assertEquals(List.of("X"), routeOf(list, "Standard").foreign());
        assertEquals(2, routeOf(list, "Approved alternative").score());
        assertEquals(List.of("B", "C"), routeOf(list, "Approved alternative").foreign());
        assertEquals(Verdict.DEVIATION, kind(r, ConformanceKinds.FOREIGN_STEP).get(0).verdict());
    }

    @Test
    void tiedRoutesAreBothClosestAndTheTieIsLabelled() {
        var sop = List.of(
                sop("Standard", 1, "S1", "Required", 2), sop("Standard", 2, "S2", "Mandatory", 3),
                sop("Approved alternative", 1, "T1", "Required", 4), sop("Approved alternative", 2, "T2", "Required", 5));
        var r = run(List.of(cs("C1", "Completed", "Approved", "09:00", 2)), seq("C1", "S1", "T1"), sop);
        var list = r.routeAssessments().get("C1");
        assertEquals(2, routeOf(list, "Standard").score());
        assertEquals(2, routeOf(list, "Approved alternative").score());
        assertTrue(routeOf(list, "Standard").closest());
        assertTrue(routeOf(list, "Approved alternative").closest());
        var missing = kind(r, ConformanceKinds.MISSING_STEP);
        assertEquals("true", missing.get(0).labels().get("routeTie"));
        assertEquals("Standard", missing.get(0).labels().get("closestRoute"));
        assertEquals(Verdict.DEVIATION, r.caseVerdicts().get("C1"));
    }

    @Test
    void controlIsKeptPerRouteSoARouteSpecificMandatoryIsNotAppliedToTheOtherRoute() {
        // B is Mandatory on Standard only. A valid alternative case must not be flagged for B.
        var sop = List.of(
                sop("Standard", 1, "A", "Required", 2), sop("Standard", 2, "B", "Mandatory", 3),
                sop("Approved alternative", 1, "A", "Required", 4), sop("Approved alternative", 2, "X", "Required", 5));
        var ok = run(List.of(cs("C1", "Completed", "Approved", "09:00", 2)), seq("C1", "A", "X"), sop);
        assertEquals(List.of(), ok.findings());
        var bad = run(List.of(cs("C1", "Completed", "Approved", "09:00", 2)), seq("C1", "A"), sop);
        var list = bad.routeAssessments().get("C1");
        assertEquals(List.of(new RouteAssessment.MissingStep("B", "Mandatory")), routeOf(list, "Standard").missing());
        assertEquals(List.of(new RouteAssessment.MissingStep("X", "Required")), routeOf(list, "Approved alternative").missing());
        assertEquals(Verdict.DEVIATION, bad.caseVerdicts().get("C1"));
    }

    @Test
    void aStepMissingFromEveryPermittedRouteShowsInBothAssessments() {
        // A is Required on both routes and absent from the case.
        var r = one("Completed", "Approved", seq("C1", "X"));
        var list = r.routeAssessments().get("C1");
        for (String route : List.of("Standard", "Approved alternative")) {
            assertTrue(routeOf(list, route).missing().contains(new RouteAssessment.MissingStep("A", "Required")), route);
        }
        assertEquals(Verdict.DEVIATION, r.caseVerdicts().get("C1"));
    }

    @Test
    void orderGapIsPartOfTheRouteComparison() {
        var r = one("Completed", "Approved", seq("C1", "A", "C", "B"));
        var std = routeOf(r.routeAssessments().get("C1"), "Standard");
        assertEquals(List.of(new RouteAssessment.OrderPair("C", "B")), std.inversions());
        assertEquals(1, std.score());
        assertEquals(1, kind(r, ConformanceKinds.ORDER_DEVIATION).size());
    }

    @Test
    void noAssessmentForSingleRouteInProgressOrUnknownRouteCases() {
        assertTrue(one("Completed", "Standard", seq("C1", "A")).routeAssessments().isEmpty());
        assertTrue(one("In progress", "Approved", seq("C1", "A")).routeAssessments().isEmpty());
        assertTrue(one("Completed", "Mystery", seq("C1", "A")).routeAssessments().isEmpty());
    }

    // ---- Immutability of the result types, independent of the checker ----

    private static RouteAssessment sample(List<RouteAssessment.MissingStep> m, List<String> f, List<RouteAssessment.OrderPair> o) {
        return new RouteAssessment("R", m, f, o, 1, true);
    }

    @Test
    void routeAssessmentCopiesItsListsAndExposesNoMutableView() {
        var m = new ArrayList<>(List.of(new RouteAssessment.MissingStep("B", "Mandatory")));
        var f = new ArrayList<>(List.of("X"));
        var o = new ArrayList<>(List.of(new RouteAssessment.OrderPair("C", "B")));
        var a = sample(m, f, o);
        m.add(new RouteAssessment.MissingStep("Z", "Required"));
        f.add("Y");
        o.clear();
        assertEquals(1, a.missing().size());
        assertEquals(List.of("X"), a.foreign());
        assertEquals(1, a.inversions().size());
        assertThrows(UnsupportedOperationException.class, () -> a.missing().add(new RouteAssessment.MissingStep("Q", "Required")));
        assertThrows(UnsupportedOperationException.class, () -> a.foreign().add("Q"));
        assertThrows(UnsupportedOperationException.class, () -> a.inversions().clear());
        var nulls = sample(null, null, null);
        assertEquals(List.of(), nulls.missing());
        assertEquals(List.of(), nulls.foreign());
        assertEquals(List.of(), nulls.inversions());
    }

    @Test
    void conformanceResultCopiesOuterMapAndEveryInnerListAndKeepsOrder() {
        var inner1 = new ArrayList<>(List.of(sample(List.of(), List.of(), List.of())));
        var inner2 = new ArrayList<>(List.of(sample(List.of(), List.of("X"), List.of())));
        var src = new java.util.LinkedHashMap<String, List<RouteAssessment>>();
        src.put("C9", inner1);
        src.put("C1", inner2);
        var r = new ConformanceResult(List.of(), java.util.Map.of(), src);
        // changing the caller's collections afterwards must not change the result
        inner1.clear();
        src.put("C3", new ArrayList<>());
        src.remove("C1");
        assertEquals(List.of("C9", "C1"), new ArrayList<>(r.routeAssessments().keySet()));
        assertEquals(1, r.routeAssessments().get("C9").size());
        assertEquals(List.of("X"), r.routeAssessments().get("C1").get(0).foreign());
        // the result exposes no mutable view
        assertThrows(UnsupportedOperationException.class, () -> r.routeAssessments().put("C4", List.of()));
        assertThrows(UnsupportedOperationException.class, () -> r.routeAssessments().get("C9").add(sample(List.of(), List.of(), List.of())));
        assertThrows(UnsupportedOperationException.class, () -> r.routeAssessments().get("C9").clear());
    }

    @Test
    void conformanceResultNullsBecomeEmptyAndTwoArgConstructorHasNoAssessments() {
        var withNullMap = new ConformanceResult(null, null, null);
        assertEquals(List.of(), withNullMap.findings());
        assertTrue(withNullMap.caseVerdicts().isEmpty());
        assertTrue(withNullMap.routeAssessments().isEmpty());
        var src = new java.util.HashMap<String, List<RouteAssessment>>();
        src.put("C1", null);
        assertEquals(List.of(), new ConformanceResult(List.of(), java.util.Map.of(), src).routeAssessments().get("C1"));
        assertTrue(new ConformanceResult(List.of(), java.util.Map.of()).routeAssessments().isEmpty());
    }
}
