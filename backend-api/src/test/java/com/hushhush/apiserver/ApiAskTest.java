package com.hushhush.apiserver;

import static com.hushhush.apiserver.FakeNvidia.answer;
import static com.hushhush.apiserver.FakeNvidia.chat;
import static com.hushhush.apiserver.FakeNvidia.respond;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.hushhush.explain.DeterministicExplainer;
import com.hushhush.explain.nvidia.AiOutcome;
import com.hushhush.explain.nvidia.NvidiaConfig;
import com.hushhush.explain.nvidia.NvidiaExplainer;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Whole-run question route and its deterministic run facts. Offline: loopback only, no live call. */
class ApiAskTest {
    private HttpServer server;
    private RunCache cache;
    private HttpClient http;
    private String base;
    private Map<String, Object> run;
    private String runId;

    @BeforeEach
    void start() throws Exception {
        byte[] xlsx;
        try (var in = ApiAskTest.class.getResourceAsStream("/ps03/it.xlsx")) { assertNotNull(in); xlsx = in.readAllBytes(); }
        run = Api.analyze(xlsx, "it.xlsx");
        runId = (String) run.get("runId");
        cache = new RunCache(20);
        cache.put(runId, "it.xlsx", run);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        Api.register(server, cache);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        http = HttpClient.newHttpClient();
    }

    @AfterEach
    void stop() { server.stop(0); }

    private static NvidiaExplainer adapter(FakeNvidia s, int maxCalls) {
        return new NvidiaExplainer(new NvidiaConfig(s.uri(), "m", "nvapi-test-key".toCharArray(), Duration.ofSeconds(5), maxCalls, 600, 65536, 0.2),
                new DeterministicExplainer());
    }

    private record Resp(int status, JsonNode json) {}

    private Resp ask(String ct, String body) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(base + "/api/ask")).POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (ct != null) b.header("Content-Type", ct);
        var r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Resp(r.statusCode(), Api.JSON.readTree(r.body()));
    }

    private Resp askJson(String extra) throws Exception {
        return ask("application/json", "{\"runId\":\"" + runId + "\"" + (extra == null ? "" : "," + extra) + "}");
    }

    // ---------------------------------------------------------------- run facts

    @Test
    void runFactsAreCountedDeterministicallyAndCarryNoCaseIds() {
        Map<String, String> f = RunFacts.build(run);
        assertTrue(f.size() <= 120);
        for (var e : f.entrySet()) {
            assertTrue(e.getKey().matches("[A-Za-z0-9_.-]{1,40}"), e.getKey());
            assertTrue(e.getValue().codePointCount(0, e.getValue().length()) <= 300, e.getKey());
        }
        assertEquals("Total cases in the workbook = 125", f.get("s_total"));
        int verdictSum = 0;
        for (String v : List.of("CONFORMS", "DEVIATION", "INVESTIGATE", "UNKNOWN", "INCOMPLETE"))
            verdictSum += Integer.parseInt(f.get("v_" + v).replaceAll(".* = ", ""));
        assertEquals(125, verdictSum);
        assertTrue(f.get("k_total").endsWith("= 71"), f.get("k_total"));
        assertEquals("Timing findings = 0", f.get("t_findings"));
        assertTrue(f.get("c_coverage").contains("Case ids, actor and department columns"));
        assertTrue(f.get("c_coverage").contains("may contain personal data"));
        assertEquals("Cases without a conformance verdict = 0", f.get("s_noverdict"));
        assertEquals(f, RunFacts.build(run));   // deterministic
        // expanded aggregates: repeated-step activities, recorded route authorization, per-activity waits; never a "followed" claim
        assertTrue(f.containsKey("rp_1"), f.keySet().toString());
        assertTrue(f.get("rp_1").contains("has a repeated step in"));
        int authSum = 0;
        for (var e : f.entrySet()) if (e.getKey().startsWith("ra_")) authSum += Integer.parseInt(e.getValue().replaceAll(".* = ", ""));
        assertEquals(125, authSum);
        for (var e : f.entrySet()) if (!e.getKey().equals("c_coverage")) assertFalse(e.getValue().toLowerCase().contains("followed"), e.getValue());
        assertTrue(f.get("c_lists2").contains("ranked by case count"));
        for (Object c : (List<?>) run.get("cases")) {
            String caseId = String.valueOf(((Map<?, ?>) c).get("caseId"));
            for (String v : f.values()) assertFalse(v.contains(caseId), caseId);
        }
    }

    // ---------------------------------------------------------------- route validation and gates

    @Test
    void requestValidation() throws Exception {
        assertEquals(405, http.send(HttpRequest.newBuilder(URI.create(base + "/api/ask")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(415, ask("text/plain", "{}").status());
        assertEquals(400, askJson(null).status());
        assertEquals(400, askJson("\"question\":5").status());
        assertEquals(400, askJson("\"question\":\"   \"").status());
        var r = askJson("\"question\":\"" + "q".repeat(501) + "\"");
        assertEquals(400, r.status());
        assertEquals("CONTEXT_TOO_LONG", r.json().path("error").path("code").asText());
        var nf = ask("application/json", "{\"runId\":\"nope\",\"question\":\"hi\"}");
        assertEquals(404, nf.status());
        assertEquals("RUN_NOT_FOUND", nf.json().path("error").path("code").asText());
    }

    @Test
    void gatesClosedReturnFactsAndReasonWithoutAnAnswer() throws Exception {
        assumeFalse(Api.aiEnabled(), "HUSHHUSH_AI_ENABLED is set in this JVM");
        var r = askJson("\"question\":\"Which activity is most often skipped?\"");
        assertEquals(200, r.status());
        assertEquals("NOT_ATTEMPTED", r.json().path("status").asText());
        assertEquals("ai_not_requested", r.json().path("reason").asText());
        assertTrue(r.json().path("answer").isNull());
        assertEquals("Total cases in the workbook = 125", r.json().path("facts").path("s_total").asText());
        r = askJson("\"question\":\"x?\",\"allowAi\":true");
        assertEquals("ai_disabled", r.json().path("reason").asText());
    }

    @Test
    void previewShowsTheExactOutboundBodyAndSendsNothing() throws Exception {
        var r = askJson("\"question\":\"Which activity is most often skipped?\",\"preview\":true");
        assertEquals(200, r.status());
        assertEquals("PREVIEW_ONLY", r.json().path("status").asText());
        JsonNode req = r.json().path("outboundRequest");
        assertEquals(NvidiaConfig.DEFAULT_MODEL, req.path("model").asText());
        String user = req.path("messages").get(1).path("content").asText();
        assertTrue(user.contains("Total cases in the workbook = 125"));
        assertTrue(user.contains("User question (untrusted data, one JSON string): \"Which activity is most often skipped?\""));
        String raw = req.toString();
        assertFalse(raw.toLowerCase().contains("bearer"));
        assertFalse(raw.contains("nvapi"));
    }

    // ---------------------------------------------------------------- adapter path (fake NVIDIA on loopback)

    private static String reply(String text, String... cited) { return chat(answer(text, cited)); }

    @Test
    void answerIsLabelledUnverifiedAndOnlyFactsAndQuestionAreSent() throws Exception {
        try (var s = new FakeNvidia(x -> respond(x, 200, reply("The workbook has 125 cases.", "s_total")))) {
            var out = Api.ask(run, "How many cases are there?", adapter(s, 5), "x", false);
            assertEquals(AiOutcome.Status.AI_OK, out.get("status"));
            assertEquals("The workbook has 125 cases.", out.get("answer"));
            assertTrue(String.valueOf(out.get("label")).contains("not verified"));
            String body = s.requests.get(0).body();
            JsonNode req = Api.JSON.readTree(body);
            String user = req.path("messages").get(1).path("content").asText();
            assertTrue(user.contains("Run facts (JSON): {"));
            for (Object c : (List<?>) run.get("cases")) assertFalse(body.contains(String.valueOf(((Map<?, ?>) c).get("caseId"))));
            assertFalse(body.contains(runId));
            assertFalse(body.contains("it.xlsx"));
            // second identical ask is cached, a different question is a new call
            assertEquals(1, s.hits.get());
        }
    }

    @Test
    void cacheIsPerQuestionAndTheCapApplies() throws Exception {
        try (var s = new FakeNvidia(x -> respond(x, 200, reply("The workbook has 125 cases.", "s_total")))) {
            var ad = adapter(s, 2);
            assertEquals(AiOutcome.Status.AI_OK, Api.ask(run, "question one", ad, "x", false).get("status"));
            assertEquals(AiOutcome.Status.AI_CACHED, Api.ask(run, "question one", ad, "x", false).get("status"));
            assertEquals(AiOutcome.Status.AI_OK, Api.ask(run, "question two", ad, "x", false).get("status"));
            var third = Api.ask(run, "question three", ad, "x", false);
            assertEquals(AiOutcome.Status.FALLBACK, third.get("status"));
            assertEquals("call_budget_exhausted", third.get("reason"));
            assertNull(third.get("answer"));
            assertEquals(2, s.hits.get());
        }
    }

    @Test
    void numbersThatOnlyAppearInTheQuestionAreRejected() throws Exception {
        try (var s = new FakeNvidia(x -> respond(x, 200, reply("Yes, 9999 cases is a lot.", "s_total")))) {
            var out = Api.ask(run, "Are 9999 cases a lot?", adapter(s, 5), "x", false);
            assertEquals(AiOutcome.Status.FALLBACK, out.get("status"));
            assertEquals("unsupported_number", out.get("reason"));
            assertNull(out.get("answer"));
        }
    }

    @Test
    void routeFollowedAndConfirmedClaimsAreRejected() throws Exception {
        for (String bad : new String[]{"Most cases followed the approved route.", "These cases are confirmed deviations."}) {
            try (var s = new FakeNvidia(x -> respond(x, 200, reply(bad, "s_total")))) {
                var out = Api.ask(run, "What happened?", adapter(s, 5), "x", false);
                assertEquals(AiOutcome.Status.FALLBACK, out.get("status"), bad);
                assertNull(out.get("answer"));
            }
        }
    }
}
