package com.hushhush.apiserver;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Offline browser-style multipart uploads and size/malformed boundaries, real handlers on loopback. */
class MultipartBoundaryTest {
    HttpServer server; String base; final HttpClient http = HttpClient.newHttpClient();
    static final String B = "----hhBoundary7MA4YWxkTrZu0gW";

    @BeforeEach void up() throws Exception {
        assumeTrue(System.getenv("HUSHHUSH_AI_ENABLED") == null);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        Api.register(server, new RunCache(10));
        server.start(); base = "http://127.0.0.1:" + server.getAddress().getPort();
    }
    @AfterEach void down() { server.stop(0); }

    static byte[] book(String n) throws Exception {
        try (InputStream in = MultipartBoundaryTest.class.getResourceAsStream("/ps03/" + n + ".xlsx")) { return in.readAllBytes(); }
    }
    static byte[] multipart(String field, String filename, byte[] data, String extraField) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        if (extraField != null) o.write(("--" + B + "\r\nContent-Disposition: form-data; name=\"context\"\r\n\r\n" + extraField + "\r\n").getBytes(StandardCharsets.UTF_8));
        o.write(("--" + B + "\r\nContent-Disposition: form-data; name=\"" + field + "\"; filename=\"" + filename + "\"\r\nContent-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        o.write(data);
        o.write(("\r\n--" + B + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return o.toByteArray();
    }
    HttpResponse<String> post(byte[] body, String ct) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(base + "/api/analyze")).POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (ct != null) b.header("Content-Type", ct);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @ParameterizedTest @ValueSource(strings = {"client-delivery", "it", "onboarding", "p2p"})
    void multipartUploadOfFixture(String n) throws Exception {
        var r = post(multipart("file", n + ".xlsx", book(n), null), "multipart/form-data; boundary=" + B);
        assertEquals(200, r.statusCode(), r.body());
        JsonNode j = Api.JSON.readTree(r.body());
        assertEquals(n + ".xlsx", j.get("sourceName").asText());
        assertEquals("ok", j.get("conformance").get("status").asText());
        // any field name works; a stray text field is ignored and does not change the result
        var r2 = post(multipart("anything", n + ".xlsx", book(n), "please focus on deviations"), "multipart/form-data; boundary=" + B);
        assertEquals(200, r2.statusCode(), r2.body());
        JsonNode j2 = Api.JSON.readTree(r2.body());
        // a context field adds only the insight object (gates closed here) and does not change the analysis
        assertEquals("NOT_ATTEMPTED", j2.get("insight").get("status").asText());
        ((com.fasterxml.jackson.databind.node.ObjectNode) j2).remove("insight");
        assertEquals(j, j2, "context field must not change the analysis");
    }

    @Test void boundaries() throws Exception {
        String mp = "multipart/form-data; boundary=" + B;
        var empty = post(multipart("file", "a.xlsx", new byte[0], null), mp);
        System.out.println("BOUNDARY emptyFilePart=" + empty.statusCode() + " " + empty.body());
        var notx = post(multipart("file", "a.xlsx", "this is not a workbook".getBytes(), null), mp);
        System.out.println("BOUNDARY notXlsx=" + notx.statusCode() + " " + notx.body());
        var nopart = post(("--" + B + "\r\nContent-Disposition: form-data; name=\"x\"\r\n\r\nhello\r\n--" + B + "--\r\n").getBytes(), mp);
        System.out.println("BOUNDARY noFilePart=" + nopart.statusCode() + " " + nopart.body());
        var nob = post(multipart("file", "a.xlsx", book("it"), null), "multipart/form-data");
        System.out.println("BOUNDARY noBoundaryParam=" + nob.statusCode() + " " + nob.body());
        var trunc = post(("--" + B + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.xlsx\"\r\n\r\nPK").getBytes(), mp);
        System.out.println("BOUNDARY truncated=" + trunc.statusCode() + " " + trunc.body());
        var zero = post(new byte[0], null);
        System.out.println("BOUNDARY emptyBody=" + zero.statusCode() + " " + zero.body());
        var big = post(new byte[(int) Api.MAX_BYTES + 4097], "application/octet-stream");
        System.out.println("BOUNDARY overLimitRaw=" + big.statusCode() + " " + big.body());
        var justUnder = post(new byte[1024], "application/octet-stream");
        System.out.println("BOUNDARY junkRaw=" + justUnder.statusCode() + " " + justUnder.body());
        var get = http.send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).GET().build(), HttpResponse.BodyHandlers.ofString());
        System.out.println("BOUNDARY getAnalyze=" + get.statusCode());
        // required behaviour: never a 200 for bad input, never leak a stack trace
        for (var r : new HttpResponse[] {empty, notx, nopart, nob, trunc, zero, big, justUnder}) {
            assertNotEquals(200, r.statusCode());
            assertFalse(r.body().toString().contains("\tat "));
        }
        assertEquals(413, big.statusCode());
        assertEquals(400, notx.statusCode());
        assertEquals(400, nopart.statusCode());
        assertEquals("BAD_MULTIPART", Api.JSON.readTree(nopart.body()).get("error").get("code").asText());
        assertEquals(400, nob.statusCode());
        assertEquals(400, trunc.statusCode());
    }

    @Test void chunkedBodyOverLimitIsRejected() throws Exception {
        // no Content-Length header: sent chunked, so only the read bound can stop it
        var b = HttpRequest.newBuilder(URI.create(base + "/api/analyze")).header("Content-Type", "application/octet-stream")
            .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(new byte[(int) Api.MAX_BYTES + 5000])));
        var r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(413, r.statusCode(), r.body());
        var ok = http.send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).header("Content-Type", "application/octet-stream")
            .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(new byte[2048]))).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(400, ok.statusCode());
        assertEquals("NOT_XLSX", Api.JSON.readTree(ok.body()).get("error").get("code").asText());
    }
}
