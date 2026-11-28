package com.hushhush.apiserver;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hushhush.engine.BuildResult;
import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.TimingAnalyzer;
import com.hushhush.engine.TimingResult;
import com.hushhush.intake.IntakeException;
import com.hushhush.intake.IntakeLimits;
import com.hushhush.intake.XlsxIntake;
import com.hushhush.model.IntakeResult;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** HTTP routes: GET /health, POST /api/analyze, GET /api/runs/{runId}. */
public final class Api {
    static final ObjectMapper JSON = new ObjectMapper()
        .registerModule(new JavaTimeModule())
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    static final long MAX_BYTES = IntakeLimits.DEFAULT.maxFileBytes();

    /** Test seam: analyse xlsx bytes into the JSON-ready map. */
    public static Map<String, Object> analyze(byte[] xlsx, String sourceName) throws IntakeException, IOException {
        IntakeResult intake = XlsxIntake.read(new ByteArrayInputStream(xlsx), sourceName, IntakeLimits.DEFAULT);
        BuildResult built = CaseBuilder.build(intake.workbook());
        TimingResult timing = TimingAnalyzer.analyze(sourceName, built);
        return ResultMapper.map(intake.contentSha256(), sourceName, intake, built, timing);
    }

    static void register(HttpServer s, RunCache cache) {
        s.createContext("/health", ex -> handle(ex, () -> send(ex, 200, Map.of("status", "ok"))));
        s.createContext("/api/analyze", ex -> handle(ex, () -> {
            if (!ex.getRequestMethod().equals("POST")) { err(ex, 405, "METHOD_NOT_ALLOWED", "Use POST with an .xlsx file."); return; }
            String len = ex.getRequestHeaders().getFirst("Content-Length");
            if (len != null && Long.parseLong(len) > MAX_BYTES + 4096) { err(ex, 413, "FILE_TOO_LARGE", "File is larger than 10 MB."); return; }
            byte[] body;
            try (InputStream in = ex.getRequestBody()) { body = in.readNBytes((int) MAX_BYTES + 4097); }
            if (body.length > MAX_BYTES + 4096) { err(ex, 413, "FILE_TOO_LARGE", "File is larger than 10 MB."); return; }
            String ct = ex.getRequestHeaders().getFirst("Content-Type");
            byte[] xlsx; String name;
            if (ct != null && ct.toLowerCase().startsWith("multipart/")) {
                Multipart.Part p = Multipart.firstFile(body, ct);
                xlsx = p.bytes(); name = p.filename();
            } else {
                xlsx = body;
                String h = ex.getRequestHeaders().getFirst("X-Filename");
                name = h == null || h.isBlank() ? "upload.xlsx" : h;
            }
            if (xlsx.length == 0) { err(ex, 400, "EMPTY_FILE", "No file received. Send multipart form field with an .xlsx file."); return; }
            try {
                Map<String, Object> res = analyze(xlsx, name);
                cache.put((String) res.get("runId"), name, res);
                send(ex, 200, res);
            } catch (IntakeException e) {
                err(ex, 400, e.code(), e.getMessage());
            }
        }));
        s.createContext("/api/runs/", ex -> handle(ex, () -> {
            String path = ex.getRequestURI().getPath();
            String runId = path.substring("/api/runs/".length());
            String q = ex.getRequestURI().getRawQuery();
            String source = null;
            if (q != null) for (String kv : q.split("&")) if (kv.startsWith("sourceName=")) source = URLDecoder.decode(kv.substring(11), StandardCharsets.UTF_8);
            var r = cache.get(runId, source);
            if (r.isPresent()) send(ex, 200, r.get());
            else err(ex, 404, "RUN_NOT_FOUND", "No cached result for this runId. Upload the file again.");
        }));
    }

    interface Action { void run() throws Exception; }

    static void handle(HttpExchange ex, Action a) throws IOException {
        try {
            ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
            ex.getResponseHeaders().set("Access-Control-Allow-Headers", "*");
            ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET,POST,OPTIONS");
            if (ex.getRequestMethod().equals("OPTIONS")) { ex.sendResponseHeaders(204, -1); ex.close(); return; }
            a.run();
        } catch (Exception e) {
            e.printStackTrace();
            err(ex, 500, "INTERNAL_ERROR", "Could not analyse the file: " + e.getClass().getSimpleName());
        }
    }

    static void err(HttpExchange ex, int status, String code, String message) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("error", Map.of("code", code, "message", message));
        send(ex, status, m);
    }

    static void send(HttpExchange ex, int status, Object body) throws IOException {
        byte[] b = JSON.writeValueAsBytes(body);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(b); }
    }
}
