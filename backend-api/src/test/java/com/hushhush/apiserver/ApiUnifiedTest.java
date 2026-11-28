package com.hushhush.apiserver;

import static com.hushhush.apiserver.FakeNvidia.answer;
import static com.hushhush.apiserver.FakeNvidia.chat;
import static com.hushhush.apiserver.FakeNvidia.respond;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.hushhush.explain.DeterministicExplainer;
import com.hushhush.explain.nvidia.NvidiaConfig;
import com.hushhush.explain.nvidia.NvidiaExplainer;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Single-submit flow: one multipart upload with optional insight text and allowAi. Loopback fake model only, no live call. */
class ApiUnifiedTest {
    private HttpServer server;
    private HttpClient http;
    private String base;
    private byte[] xlsx;

    @BeforeEach
    void start() throws Exception {
        try (var in = ApiUnifiedTest.class.getResourceAsStream("/ps03/it.xlsx")) { assertNotNull(in); xlsx = in.readAllBytes(); }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        Api.register(server, new RunCache(20));
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        http = HttpClient.newHttpClient();
    }

    @AfterEach
    void stop() { server.stop(0); Api.aiOverride = null; }

    private static NvidiaExplainer adapter(FakeNvidia s, int maxCalls) {
        return new NvidiaExplainer(new NvidiaConfig(s.uri(), "m", "nvapi-test-key".toCharArray(), Duration.ofSeconds(5), maxCalls, 600, 65536, 0.2),
                new DeterministicExplainer());
    }

    private JsonNode upload(String context, String allowAi) throws Exception {
        String b = "UU";
        var o = new ByteArrayOutputStream();
        if (context != null) o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"context\"\r\n\r\n" + context + "\r\n").getBytes(StandardCharsets.UTF_8));
        if (allowAi != null) o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"allowAi\"\r\n\r\n" + allowAi + "\r\n").getBytes(StandardCharsets.UTF_8));
        o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"it.xlsx\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        o.write(xlsx);
        o.write(("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var r = http.send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).header("Content-Type", "multipart/form-data; boundary=" + b)
                .POST(HttpRequest.BodyPublishers.ofByteArray(o.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, r.statusCode(), r.body());
        return Api.JSON.readTree(r.body());
    }

    private static String ok() { return chat(answer("The workbook has 125 cases.", "s_total")); }

    @Test
    void contextWithAllowAiRunsOneCallAndKeepsEngineResultsIntact() throws Exception {
        JsonNode plain = upload(null, null);
        assertFalse(plain.has("insight"));
        try (var s = new FakeNvidia(x -> respond(x, 200, ok()))) {
            Api.aiOverride = adapter(s, 5);
            JsonNode j = upload("How many cases are there?", "true");
            assertEquals("AI_OK", j.path("insight").path("status").asText());
            assertEquals("The workbook has 125 cases.", j.path("insight").path("answer").asText());
            assertEquals("generated_with_context_unverified", j.path("insight").path("contextStatus").asText());
            assertTrue(j.path("insight").path("label").asText().contains("not verified"));
            assertEquals(1, s.hits.get());
            var rest = j.deepCopy(); ((com.fasterxml.jackson.databind.node.ObjectNode) rest).remove("insight");
            assertEquals(plain, rest);   // verdicts and findings are the engine's, untouched
            String body = s.requests.get(0).body();
            assertFalse(body.contains(j.path("runId").asText()));
            assertFalse(body.contains("it.xlsx"));
            // not stored: GET /api/runs has no insight or typed text
            var get = http.send(HttpRequest.newBuilder(URI.create(base + "/api/runs/" + j.path("runId").asText())).build(), HttpResponse.BodyHandlers.ofString());
            assertFalse(get.body().contains("insight"));
            assertFalse(get.body().contains("How many cases"));
            // the same file and request again is a cache hit inside the adapter, no new call
            assertEquals("AI_CACHED", upload("How many cases are there?", "true").path("insight").path("status").asText());
            assertEquals(1, s.hits.get());
        }
    }

    @Test
    void blankContextWithAllowAiAsksTheDefaultOverviewAndWithoutItLegacyUploadsAreUnchanged() throws Exception {
        try (var s = new FakeNvidia(x -> respond(x, 200, ok()))) {
            Api.aiOverride = adapter(s, 5);
            assertFalse(upload(null, null).has("insight"));
            assertFalse(upload("   ", null).has("insight"));
            assertFalse(upload(null, "false").has("insight"));
            assertEquals(0, s.hits.get());
            JsonNode j = upload(null, "true");
            assertEquals("AI_OK", j.path("insight").path("status").asText());
            assertEquals("default_overview", j.path("insight").path("request").asText());
            assertEquals("generated_default_overview_unverified", j.path("insight").path("contextStatus").asText());
            assertTrue(j.path("insight").path("coverage").path("notAnswerable").asText().contains("Per-case"));
            assertEquals(1, s.hits.get());
            assertTrue(s.requests.get(0).body().contains("overview of the most notable patterns"));
            assertEquals("AI_CACHED", upload("   ", "true").path("insight").path("status").asText());
            assertEquals("custom", upload("How many cases are open?", "true").path("insight").path("request").asText());
            assertEquals(2, s.hits.get());
        }
    }

    @Test
    void withoutAllowAiNothingIsSent() throws Exception {
        try (var s = new FakeNvidia(x -> respond(x, 200, ok()))) {
            Api.aiOverride = adapter(s, 5);
            JsonNode j = upload("How many cases?", null);
            assertEquals("NOT_ATTEMPTED", j.path("insight").path("status").asText());
            assertEquals("ai_not_requested", j.path("insight").path("reason").asText());
            assertTrue(j.path("insight").path("answer").isNull());
            assertEquals("not_generated", j.path("insight").path("contextStatus").asText());
            assertEquals("NOT_ATTEMPTED", upload("How many cases?", "false").path("insight").path("status").asText());
            assertEquals(0, s.hits.get());
        }
    }

    @Test
    void modelFailureKeepsTheAnalysisAt200() throws Exception {
        try (var s = new FakeNvidia(x -> respond(x, 500, "{}"))) {
            Api.aiOverride = adapter(s, 5);
            JsonNode j = upload("How many cases?", "true");
            assertEquals("FALLBACK", j.path("insight").path("status").asText());
            assertTrue(j.path("insight").path("answer").isNull());
            assertEquals("not_generated", j.path("insight").path("contextStatus").asText());
            assertEquals(125, j.path("summary").path("totalCases").asInt());
        }
    }

    @Test
    void serverFlagOffClosesTheGateEvenWithAllowAi() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(Api.aiEnabled(), "HUSHHUSH_AI_ENABLED is set in this JVM");
        JsonNode j = upload("How many cases?", "true");
        assertEquals("ai_disabled", j.path("insight").path("reason").asText());
    }

    @Test
    void malformedInputIs400Not500() throws Exception {
        // repeated context fields: the first one wins, no error; truncated multipart: 400
        String b = "UU";
        var o = new ByteArrayOutputStream();
        for (String c : new String[]{"first", "second"})
            o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"context\"\r\n\r\n" + c + "\r\n").getBytes(StandardCharsets.UTF_8));
        o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"it.xlsx\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        o.write(xlsx);
        o.write(("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var ok = http.send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).header("Content-Type", "multipart/form-data; boundary=" + b)
                .POST(HttpRequest.BodyPublishers.ofByteArray(o.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, ok.statusCode());
        assertEquals("ai_not_requested", Api.JSON.readTree(ok.body()).path("insight").path("reason").asText());
        var trunc = http.send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).header("Content-Type", "multipart/form-data; boundary=" + b)
                .POST(HttpRequest.BodyPublishers.ofString("--UU\r\nContent-Disposition: form-data; name=\"context\"\r\n")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(400, trunc.statusCode());
    }

    @Test
    void malformedFilenameQuoteIs400() throws Exception {
        String b = "UU";
        byte[] body = ("--" + b + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"it.xlsx\r\n\r\nxx\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8);
        var r = http.send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).header("Content-Type", "multipart/form-data; boundary=" + b)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(400, r.statusCode());
        assertEquals("BAD_MULTIPART", Api.JSON.readTree(r.body()).path("error").path("code").asText());
    }
}
