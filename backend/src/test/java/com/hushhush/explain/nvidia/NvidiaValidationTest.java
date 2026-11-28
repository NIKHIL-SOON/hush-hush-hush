package com.hushhush.explain.nvidia;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Direct tests of the static answer checks (package-private, v7). Facts are hand-written; uncompiled, unrun. */
class NvidiaValidationTest {

    private static FactBundle facts(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return new FactBundle("K", "K", m);
    }

    private static String codeOf(Runnable r) {
        var e = assertThrows(IllegalStateException.class, r::run);
        return e.getMessage();
    }

    @Test
    void numbersMustMatchWholeTokens() {
        var b = facts("e0", "Wait = 142 minutes", "e1", "Total = 1,234");
        assertDoesNotThrow(() -> NvidiaExplainer.checkNumbers("The wait was 142 minutes.", b));
        assertEquals("unsupported_number", codeOf(() -> NvidiaExplainer.checkNumbers("The wait was 14 minutes.", b)));
        assertEquals("unsupported_number", codeOf(() -> NvidiaExplainer.checkNumbers("The wait was 1420 minutes.", b)));
        assertDoesNotThrow(() -> NvidiaExplainer.checkNumbers("Total 1,234 and also 1234.", b), "thousands separator is normalised");
        assertEquals("unsupported_number", codeOf(() -> NvidiaExplainer.checkNumbers("Total 1,235.", b)));
        assertDoesNotThrow(() -> NvidiaExplainer.checkNumbers("No digits at all.", b));
    }

    @Test
    void idLikeTokensMustAppearInTheFacts() {
        // facts hold the bare number 1002 (so the number check passes) and the id C-1001, but not the id C-1002
        var b = facts("e0", "Step = Approval C-1001", "e1", "Count = 1002");
        assertDoesNotThrow(() -> NvidiaExplainer.checkNumbers("Step c-1001 is missing.", b), "case-insensitive");
        assertDoesNotThrow(() -> NvidiaExplainer.checkNumbers("There are 1002 items.", b));
        assertEquals("unsupported_id", codeOf(() -> NvidiaExplainer.checkNumbers("Step C-1002 is missing.", b)));
    }

    @Test
    void causalAndBlameWordingIsRejected() {
        var b = facts("l_verdict", "verdict = DEVIATION");
        for (String w : new String[]{"It happened because of this.", "Caused by the clerk.", "This is due to a gap.", "Who is to blame.",
                "Negligence is possible.", "An intentional skip.", "A deliberate skip."})
            assertEquals("causal_wording", codeOf(() -> NvidiaExplainer.checkWording(w, b)), w);
    }

    @Test
    void violationFaultAndNonComplianceAreRejectedForEveryVerdict() {
        for (String v : new String[]{"DEVIATION", "INVESTIGATE"}) {
            var b = facts("l_verdict", "verdict = " + v);
            for (String w : new String[]{"This is a violation.", "The step violates the SOP.", "It is at fault.", "This is non-compliant.", "A noncompliant case."})
                assertEquals("verdict_wording", codeOf(() -> NvidiaExplainer.checkWording(w, b)), v + ": " + w);
        }
    }

    @Test
    void investigateMayNotSayConfirmedUnlessNegated() {
        var b = facts("l_verdict", "verdict = INVESTIGATE");
        assertEquals("verdict_wording", codeOf(() -> NvidiaExplainer.checkWording("The gap is confirmed.", b)));
        assertDoesNotThrow(() -> NvidiaExplainer.checkWording("The gap is not confirmed.", b));
        assertDoesNotThrow(() -> NvidiaExplainer.checkWording("This is not a confirmed problem.", b));
    }

    @Test
    void threeSentencesPassAndFourFail() {
        var b = facts("l_verdict", "verdict = DEVIATION");
        assertDoesNotThrow(() -> NvidiaExplainer.checkWording("One. Two! Three?", b));
        assertEquals("too_many_sentences", codeOf(() -> NvidiaExplainer.checkWording("One. Two. Three. Four.", b)));
    }

    @Test
    void routeFollowedClaimsAreRejectedOnlyWhenARouteLabelExists() {
        var withRoute = facts("l_closestRoute", "closestRoute = Standard", "l_verdict", "verdict = DEVIATION");
        var without = facts("l_verdict", "verdict = DEVIATION");
        for (String w : new String[]{"The Standard route was followed.", "The case took the alternative.", "They used the Standard path.", "It went through Standard."})
            assertEquals("route_followed_claim", codeOf(() -> NvidiaExplainer.checkWording(w, withRoute)), w);
        assertDoesNotThrow(() -> NvidiaExplainer.checkWording("The Standard route was followed.", without));
    }
}
