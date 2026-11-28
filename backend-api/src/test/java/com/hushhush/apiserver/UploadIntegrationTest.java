package com.hushhush.apiserver;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Offline: no key, no AI flag, loopback only. Uploads the four PS-03 workbooks through the real handlers. */
class UploadIntegrationTest {
    static final String[] NAMES = {"client-delivery", "it", "onboarding", "p2p"};
    HttpServer server; int port; final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach void up() throws Exception {
        assumeTrue(System.getenv("HUSHHUSH_AI_ENABLED") == null, "AI flag must be unset for this test");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        Api.register(server, new RunCache(10));
        server.start(); port = server.getAddress().getPort();
    }
    @AfterEach void down() { if (server != null) server.stop(0); }

    static byte[] book(String n) throws Exception {
        try (InputStream in = UploadIntegrationTest.class.getResourceAsStream("/ps03/" + n + ".xlsx")) {
            assertNotNull(in, n); return in.readAllBytes();
        }
    }

    @ParameterizedTest @ValueSource(strings = {"client-delivery", "it", "onboarding", "p2p"})
    void analyzeReturnsConformanceAndExplanationsAndKeepsTiming(String n) throws Exception {
        Map<String, Object> r = Api.analyze(book(n), n + ".xlsx");
        JsonNode j = Api.JSON.valueToTree(r);   // must serialise
        for (String k : new String[] {"runId", "sourceName", "headline", "summary", "cases", "waitStats", "findings", "conformance", "explanations", "issues"})
            assertTrue(j.has(k), "missing " + k);
        JsonNode c = j.get("conformance");
        assertEquals("ok", c.get("status").asText());
        assertTrue(c.has("caseVerdicts") && c.has("findings") && c.has("routeAssessments"));
        assertTrue(c.get("caseVerdicts").size() > 0);
        for (JsonNode f : j.get("findings")) assertEquals("TIMING", f.get("stage").asText());
        for (JsonNode f : c.get("findings")) assertEquals("CONFORMANCE", f.get("stage").asText());
        for (JsonNode f : c.get("findings")) assertTrue(j.get("explanations").has(f.get("findingId").asText()));
        for (JsonNode f : j.get("findings")) assertTrue(j.get("explanations").has(f.get("findingId").asText()));
        for (JsonNode e : j.get("explanations")) assertEquals("DETERMINISTIC", e.get("source").asText());
        for (JsonNode cs : j.get("cases")) assertTrue(cs.has("conformanceVerdict"));
        System.out.println("UPLOAD " + n + ": cases=" + j.get("cases").size() + " verdicts=" + c.get("caseVerdicts").size()
            + " confFindings=" + c.get("findings").size() + " timingFindings=" + j.get("findings").size());
    }

    HttpResponse<String> send(HttpRequest.Builder b) throws Exception { return http.send(b.build(), HttpResponse.BodyHandlers.ofString()); }

    @ParameterizedTest @ValueSource(strings = {"client-delivery", "it", "onboarding", "p2p"})
    void httpUploadThenCachedGetThenExplainGates(String n) throws Exception {
        String base = "http://127.0.0.1:" + port;
        var up = send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).header("X-Filename", n + ".xlsx")
            .POST(HttpRequest.BodyPublishers.ofByteArray(book(n))));
        assertEquals(200, up.statusCode());
        JsonNode j = Api.JSON.readTree(up.body());
        String runId = j.get("runId").asText();
        var get = send(HttpRequest.newBuilder(URI.create(base + "/api/runs/" + runId)).GET());
        assertEquals(200, get.statusCode());
        assertEquals(Api.JSON.readTree(up.body()), Api.JSON.readTree(get.body()), "cached GET must equal upload response");

        String fid = j.get("explanations").fieldNames().next();
        String body0 = "{\"runId\":\"" + runId + "\",\"findingId\":\"" + fid + "\"}";
        String body1 = "{\"runId\":\"" + runId + "\",\"findingId\":\"" + fid + "\",\"allowAi\":true}";
        var e0 = send(HttpRequest.newBuilder(URI.create(base + "/api/explain")).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body0)));
        assertEquals(200, e0.statusCode());
        assertEquals("NOT_ATTEMPTED", Api.JSON.readTree(e0.body()).get("status").asText());
        assertEquals("ai_not_requested", Api.JSON.readTree(e0.body()).get("reason").asText());
        var e1 = send(HttpRequest.newBuilder(URI.create(base + "/api/explain")).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body1)));
        assertEquals(200, e1.statusCode());
        assertEquals("ai_disabled", Api.JSON.readTree(e1.body()).get("reason").asText());
        assertEquals("DETERMINISTIC", Api.JSON.readTree(e1.body()).get("explanation").get("source").asText());
        var nf = send(HttpRequest.newBuilder(URI.create(base + "/api/explain")).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"runId\":\"" + runId + "\",\"findingId\":\"nope\"}")));
        assertEquals(404, nf.statusCode());
        var nr = send(HttpRequest.newBuilder(URI.create(base + "/api/explain")).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"runId\":\"zzz\",\"findingId\":\"" + fid + "\"}")));
        assertEquals(404, nr.statusCode());
        var ct = send(HttpRequest.newBuilder(URI.create(base + "/api/explain")).header("Content-Type", "text/plain").POST(HttpRequest.BodyPublishers.ofString(body0)));
        assertEquals(415, ct.statusCode());
        var bad = send(HttpRequest.newBuilder(URI.create(base + "/api/explain")).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{not json")));
        assertEquals(400, bad.statusCode());
        var m = send(HttpRequest.newBuilder(URI.create(base + "/api/explain")).GET());
        assertEquals(405, m.statusCode());
    }
}
