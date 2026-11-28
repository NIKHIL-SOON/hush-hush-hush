package com.hushhush.apiserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hushhush.engine.BuildResult;
import com.hushhush.engine.CaseBuilder;
import com.hushhush.engine.ConformanceChecker;
import com.hushhush.engine.ConformanceResult;
import com.hushhush.engine.RouteEvidence;
import com.hushhush.engine.TimingAnalyzer;
import com.hushhush.engine.TimingResult;
import com.hushhush.explain.DeterministicExplainer;
import com.hushhush.explain.ExplainInput;
import com.hushhush.explain.Explainer;
import com.hushhush.explain.Explanation;
import com.hushhush.explain.FindingMapper;
import com.hushhush.explain.nvidia.AiOutcome;
import com.hushhush.explain.nvidia.NvidiaConfig;
import com.hushhush.explain.nvidia.NvidiaExplainer;
import com.hushhush.intake.IntakeException;
import com.hushhush.intake.IntakeLimits;
import com.hushhush.intake.XlsxIntake;
import com.hushhush.model.Finding;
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
import java.util.List;
import java.util.Map;

/** HTTP routes: GET /health, POST /api/analyze, GET /api/runs/{runId}, POST /api/explain (on click, AI only here). */
public final class Api {
    static final ObjectMapper JSON = new ObjectMapper()
        .registerModule(new JavaTimeModule())
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    static final long MAX_BYTES = IntakeLimits.DEFAULT.maxFileBytes();
    static final int MAX_EXPLAIN_BODY = 4096;

    private static final Explainer DETERMINISTIC = new DeterministicExplainer();

    /**
     * One AI adapter for the whole app, so its call cap (20) and cache are shared and cannot be reset per request.
     * Built lazily. DEFAULT OFF: a key being present is not enough. The adapter is built only when the host sets
     * HUSHHUSH_AI_ENABLED=true (an explicit owner opt-in for cost and data disclosure). Otherwise, and if the config
     * is rejected, on-click requests return the deterministic text with status NOT_ATTEMPTED and reason
     * ai_disabled (opt-in missing) or ai_unavailable (config rejected). Key comes from NVIDIA_API_KEY in the process env only.
     */
    private static volatile NvidiaExplainer ai;
    private static volatile boolean aiBuilt;

    /** Breaker: a rejected key, billing or rate limit (HTTP 401/402/403/429) pauses model calls for 10 minutes. */
    private static volatile long pausedUntilMs;
    static final long PAUSE_MS = 10 * 60 * 1000L;

    static boolean aiPaused() { return System.currentTimeMillis() < pausedUntilMs; }

    static void noteOutcome(AiOutcome o) {
        if (o.status() == AiOutcome.Status.FALLBACK && o.reason() != null
                && o.reason().matches("http_(401|402|403|429)")) pausedUntilMs = System.currentTimeMillis() + PAUSE_MS;
    }

    static boolean aiEnabled() { return "true".equals(System.getenv("HUSHHUSH_AI_ENABLED")); }

    static NvidiaExplainer ai() {
        if (!aiEnabled()) return null;
        if (!aiBuilt) {
            synchronized (Api.class) {
                if (!aiBuilt) {
                    try { ai = new NvidiaExplainer(NvidiaConfig.fromEnvironment(), DETERMINISTIC); }
                    catch (RuntimeException e) { ai = null; }
                    aiBuilt = true;
                }
            }
        }
        return ai;
    }

    /** Test seam: analyse xlsx bytes into the JSON-ready map. No model call is ever made here. */
    public static Map<String, Object> analyze(byte[] xlsx, String sourceName) throws IntakeException, IOException {
        IntakeResult intake = XlsxIntake.read(new ByteArrayInputStream(xlsx), sourceName, IntakeLimits.DEFAULT);
        BuildResult built = CaseBuilder.build(intake.workbook());
        TimingResult timing = TimingAnalyzer.analyze(sourceName, built);
        ConformanceResult conf = ConformanceChecker.check(intake.workbook(), built);
        List<Finding> confFindings = RouteEvidence.enrich(conf);   // result-only overload: pairs evidence with this run's own assessments
        return ResultMapper.map(intake.contentSha256(), sourceName, intake, built, timing, conf, confFindings, DETERMINISTIC);
    }

    /**
     * Test seam for on-click explanation. Looks the finding up in the cached result only (never in request data),
     * so a caller cannot make the model see anything the engine did not compute. Unknown id returns null.
     * Never throws for model problems: the adapter always returns a usable deterministic Explanation.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> explain(Map<String, Object> cachedRun, String findingId, NvidiaExplainer adapter, String noAiReason) {
        Finding f = findFinding(cachedRun, findingId);
        if (f == null) return null;
        String runId = (String) cachedRun.get("runId");
        String source = (String) cachedRun.get("sourceName");
        ExplainInput in = FindingMapper.toInput(runId, source, f);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("runId", runId);
        out.put("findingId", findingId);
        if (adapter == null) {
            out.put("status", AiOutcome.Status.NOT_ATTEMPTED);
            out.put("reason", noAiReason);
            out.put("explanation", DETERMINISTIC.explain(in));
        } else {
            AiOutcome o = adapter.explainWithStatus(in);
            out.put("status", o.status());
            out.put("reason", o.reason());
            noteOutcome(o);
            out.put("explanation", o.explanation());
        }
        out.put("deterministicExplanation", DETERMINISTIC.explain(in));
        return out;
    }

    @SuppressWarnings("unchecked")
    static Finding findFinding(Map<String, Object> run, String findingId) {
        if (findingId == null || findingId.isBlank()) return null;
        Object conf = run.get("conformance");
        if (conf instanceof Map<?, ?> cm && cm.get("findings") instanceof List<?> l) {
            for (Object o : l) if (o instanceof Finding f && f.findingId().equals(findingId)) return f;
        }
        if (run.get("findings") instanceof List<?> l) {
            for (Object o : l) if (o instanceof Finding f && f.findingId().equals(findingId)) return f;
        }
        return null;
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
                Multipart.Part p;
                try { p = Multipart.firstFile(body, ct); }
                catch (IllegalArgumentException e) { err(ex, 400, "BAD_MULTIPART", "Send a multipart form with one .xlsx file part."); return; }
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
        // On click only. Body (Content-Type application/json): {"runId","findingId","sourceName"?,"allowAi":true}. Without allowAi:true the reply is deterministic only.
        s.createContext("/api/explain", ex -> handle(ex, () -> {
            if (!ex.getRequestMethod().equals("POST")) { err(ex, 405, "METHOD_NOT_ALLOWED", "Use POST with JSON {runId, findingId}."); return; }
            String ct = ex.getRequestHeaders().getFirst("Content-Type");
            if (ct == null || !ct.toLowerCase().startsWith("application/json")) { err(ex, 415, "UNSUPPORTED_MEDIA_TYPE", "Content-Type must be application/json."); return; }
            byte[] body;
            try (InputStream in = ex.getRequestBody()) { body = in.readNBytes(MAX_EXPLAIN_BODY + 1); }
            if (body.length > MAX_EXPLAIN_BODY) { err(ex, 413, "BODY_TOO_LARGE", "Request body is too large."); return; }
            JsonNode n;
            try { n = JSON.readTree(body); } catch (IOException e) { err(ex, 400, "BAD_REQUEST", "Body must be JSON."); return; }
            if (n == null || !n.isObject() || !n.path("runId").isTextual() || !n.path("findingId").isTextual()) {
                err(ex, 400, "BAD_REQUEST", "Send JSON with text fields runId and findingId."); return;
            }
            String source = n.path("sourceName").isTextual() ? n.get("sourceName").asText() : null;
            var run = cache.get(n.get("runId").asText(), source);
            if (run.isEmpty()) { err(ex, 404, "RUN_NOT_FOUND", "No cached result for this runId. Upload the file again."); return; }
            // The model is used only when the host opted in, the request says allowAi:true, and the breaker is closed.
            boolean asked = n.path("allowAi").isBoolean() && n.get("allowAi").asBoolean();
            NvidiaExplainer adapter = null;
            String why = "ai_not_requested";
            if (asked) {
                if (!aiEnabled()) why = "ai_disabled";
                else if (aiPaused()) why = "ai_paused";
                else { adapter = ai(); why = "ai_unavailable"; }
            }
            Map<String, Object> res = explain(run.get(), n.get("findingId").asText(), adapter, why);
            if (res == null) { err(ex, 404, "FINDING_NOT_FOUND", "This run has no finding with that id."); return; }
            send(ex, 200, res);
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
