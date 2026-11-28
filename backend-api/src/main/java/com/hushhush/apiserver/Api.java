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
        return explain(cachedRun, findingId, adapter, noAiReason, null);
    }

    /**
     * context: optional validated user note (see cleanContext). It is used only on the AI path and is never stored or cached with the run.
     * contextStatus: not_provided | generated_with_context_unverified (AI-written text came back with the note in the request or cache identity; nothing checks that it answers the note) | not_generated (no AI text; see contextReason). These say nothing about what was transmitted.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> explain(Map<String, Object> cachedRun, String findingId, NvidiaExplainer adapter, String noAiReason, String context) {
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
            if (context != null) { out.put("contextStatus", "not_generated"); out.put("contextReason", noAiReason); }
        } else {
            AiOutcome o = adapter.explainWithContext(in, context);
            if (context != null) {
                boolean gen = o.status() == AiOutcome.Status.AI_OK || o.status() == AiOutcome.Status.AI_CACHED;
                out.put("contextStatus", gen ? "generated_with_context_unverified" : "not_generated");
                if (!gen) out.put("contextReason", o.reason());
            }
            out.put("status", o.status());
            out.put("reason", o.reason());
            noteOutcome(o);
            out.put("explanation", o.explanation());
        }
        if (context == null) out.put("contextStatus", "not_provided");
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

    static final int MAX_CONTEXT_CHARS = NvidiaExplainer.MAX_CONTEXT_CODE_POINTS;

    /** Returns the cleaned note, or null when absent or blank. Control characters become spaces, whitespace is collapsed, then trimmed. Throws IllegalArgumentException("CONTEXT_TOO_LONG") above the limit. */
    static String cleanContext(String raw) {
        try { return NvidiaExplainer.normalizeContext(raw); }   // one shared rule with the adapter
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("CONTEXT_TOO_LONG"); }
    }

    static final String ASK_LABEL = "AI-generated answer to your question, not verified. It is limited to the listed run facts (counts and workbook-level statistics); it does not simulate process changes.";

    /**
     * Question about the whole cached run. Facts are computed here (RunFacts); the model only restates them. adapter null means the AI
     * gates are closed (noAiReason says which). preview true returns the exact outbound body and sends nothing.
     * Never stores the question: it is not added to the run or to any cache by the API.
     */
    static Map<String, Object> ask(Map<String, Object> run, String question, NvidiaExplainer adapter, String noAiReason, boolean preview) {
        Map<String, String> facts = RunFacts.build(run);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("runId", run.get("runId"));
        out.put("sourceName", run.get("sourceName"));
        out.put("facts", new java.util.TreeMap<>(facts));
        if (preview) {
            String body = new NvidiaExplainer(NvidiaConfig.fromEnvironment(), DETERMINISTIC).previewRunRequest(facts, question);
            out.put("status", "PREVIEW_ONLY");
            out.put("outboundRequest", body == null ? null : Api.JSON.valueToTree(readTreeOrNull(body)));
            out.put("note", "Nothing was sent. This is the exact request body that would be sent when AI is enabled.");
            return out;
        }
        if (adapter == null) {
            out.put("status", AiOutcome.Status.NOT_ATTEMPTED);
            out.put("reason", noAiReason);
            out.put("answer", null);
            return out;
        }
        var a = adapter.askAboutRun(facts, question);
        noteOutcome(new AiOutcome(null, a.status(), a.reason()));
        out.put("status", a.status());
        out.put("reason", a.reason());
        out.put("answer", a.answer());
        if (a.answer() != null) out.put("label", ASK_LABEL);
        return out;
    }

    private static JsonNode readTreeOrNull(String s) { try { return JSON.readTree(s); } catch (IOException e) { return null; } }

    /** Test seam only: when set, replaces the env-built adapter and the HUSHHUSH_AI_ENABLED gate. Never set in production code. */
    static volatile NvidiaExplainer aiOverride;

    /**
     * Single-submit insight. No context -> the fixed default overview question (only reached when allowAi is true). Gates in order:
     * per-request allowAi, server flag, circuit breaker. Any model problem is a FALLBACK entry, never an error: the analysis is always returned.
     * The insight request text is used for this call only and is not stored.
     */
    static final String DEFAULT_INSIGHT_QUESTION = "Give a short overview of the most notable patterns in this workbook, using only the listed facts. Say what the facts do not cover.";

    static Map<String, Object> insight(Map<String, Object> run, String ctx, boolean allowAi) {
        Map<String, Object> in = new LinkedHashMap<>();
        boolean dflt = ctx == null;
        if (dflt) ctx = DEFAULT_INSIGHT_QUESTION;
        NvidiaExplainer adapter = null; String why = "ai_not_requested";
        if (allowAi) {
            NvidiaExplainer ov = aiOverride;
            if (ov != null) { adapter = ov; why = null; }
            else if (!aiEnabled()) why = "ai_disabled";
            else if (aiPaused()) why = "ai_paused";
            else { adapter = ai(); why = "ai_unavailable"; }
        }
        Map<String, Object> a = ask(run, ctx, adapter, why, false);
        in.put("status", a.get("status")); in.put("reason", a.get("reason")); in.put("answer", a.get("answer"));
        if (a.get("label") != null) in.put("label", a.get("label"));
        in.put("contextStatus", a.get("answer") == null ? "not_generated" : dflt ? "generated_default_overview_unverified" : "generated_with_context_unverified");
        in.put("request", dflt ? "default_overview" : "custom");
        in.put("coverage", Map.of(
            "answerableFrom", "Counts and statistics only: totals, cases per conformance verdict, findings per kind with distinct cases, missing-step and repeated-step activities (up to 10 each, ranked by cases), recorded route authorization counts (top 5), waits for the whole workbook and for up to 5 activities (waits before the activity, highest median, at least 10 waits). Activity and route labels are workbook text and may contain personal data.",
            "notAnswerable", "Per-case or per-person detail, departments, causes or reasons, trends over time, which route a case followed, route speed comparisons, what-if changes, and anything else not in the listed facts. For such requests the answer should say the facts do not cover it."));
        in.put("note", "Verdicts and findings above are computed by the engine. The insight is an unverified AI reading of those counts for your request; it adds no verdicts or labels.");
        return in;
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
            byte[] xlsx; String name; String ctxRaw = null; boolean allowAi = false;
            if (ct != null && ct.toLowerCase().startsWith("multipart/")) {
                Multipart.Part p;
                try { p = Multipart.firstFile(body, ct); }
                catch (IllegalArgumentException e) { err(ex, 400, "BAD_MULTIPART", "Send a multipart form with one .xlsx file part."); return; }
                xlsx = p.bytes(); name = p.filename();
                ctxRaw = Multipart.textField(body, ct, "context");
                String aa = Multipart.textField(body, ct, "allowAi");
                allowAi = aa != null && aa.trim().equalsIgnoreCase("true");
            } else {
                xlsx = body;
                String h = ex.getRequestHeaders().getFirst("X-Filename");
                name = h == null || h.isBlank() ? "upload.xlsx" : h;
                String q = ex.getRequestURI().getRawQuery();
                try {
                    if (q != null) for (String kv : q.split("&")) { if (kv.startsWith("context=")) ctxRaw = URLDecoder.decode(kv.substring(8), StandardCharsets.UTF_8); else if (kv.equals("allowAi=true")) allowAi = true; }
                } catch (IllegalArgumentException e) { err(ex, 400, "BAD_REQUEST", "Malformed query string."); return; }
            }
            String ctx;
            try { ctx = cleanContext(ctxRaw); } catch (IllegalArgumentException e) { err(ex, 400, "CONTEXT_TOO_LONG", "Context must be at most " + MAX_CONTEXT_CHARS + " characters."); return; }
            if (xlsx.length == 0) { err(ex, 400, "EMPTY_FILE", "No file received. Send multipart form field with an .xlsx file."); return; }
            try {
                Map<String, Object> res = analyze(xlsx, name);
                cache.put((String) res.get("runId"), name, res);
                // Per response only: the insight text and answer are added to this copy, never to the cached run, GET /api/runs or another upload.
                if (ctx != null || allowAi) {
                    Map<String, Object> cached = res;
                    res = new LinkedHashMap<>(res);
                    res.put("insight", insight(cached, ctx, allowAi));
                }   // no context and no allowAi (legacy client): response is exactly the previous contract, no insight key. allowAi alone asks for the default overview.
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
            String ctx;
            if (n.has("context") && !n.get("context").isNull() && !n.get("context").isTextual()) { err(ex, 400, "BAD_REQUEST", "context must be a string."); return; }
            try { ctx = cleanContext(n.path("context").isTextual() ? n.get("context").asText() : null); }
            catch (IllegalArgumentException e) { err(ex, 400, "CONTEXT_TOO_LONG", "Context must be at most " + MAX_CONTEXT_CHARS + " characters."); return; }
            boolean asked = n.path("allowAi").isBoolean() && n.get("allowAi").asBoolean();
            NvidiaExplainer adapter = null;
            String why = "ai_not_requested";
            if (asked) {
                if (!aiEnabled()) why = "ai_disabled";
                else if (aiPaused()) why = "ai_paused";
                else { adapter = ai(); why = "ai_unavailable"; }
            }
            Map<String, Object> res = explain(run.get(), n.get("findingId").asText(), adapter, why, ctx);
            if (res == null) { err(ex, 404, "FINDING_NOT_FOUND", "This run has no finding with that id."); return; }
            send(ex, 200, res);
        }));
        // Whole-run question. Body (application/json): {"runId","question","sourceName"?,"allowAi"?,"preview"?}.
        s.createContext("/api/ask", ex -> handle(ex, () -> {
            if (!ex.getRequestMethod().equals("POST")) { err(ex, 405, "METHOD_NOT_ALLOWED", "Use POST with JSON {runId, question}."); return; }
            String ct = ex.getRequestHeaders().getFirst("Content-Type");
            if (ct == null || !ct.toLowerCase().startsWith("application/json")) { err(ex, 415, "UNSUPPORTED_MEDIA_TYPE", "Content-Type must be application/json."); return; }
            byte[] body;
            try (InputStream in = ex.getRequestBody()) { body = in.readNBytes(MAX_EXPLAIN_BODY + 1); }
            if (body.length > MAX_EXPLAIN_BODY) { err(ex, 413, "BODY_TOO_LARGE", "Request body is too large."); return; }
            JsonNode n;
            try { n = JSON.readTree(body); } catch (IOException e) { err(ex, 400, "BAD_REQUEST", "Body must be JSON."); return; }
            if (n == null || !n.isObject() || !n.path("runId").isTextual() || !n.path("question").isTextual()) {
                err(ex, 400, "BAD_REQUEST", "Send JSON with text fields runId and question."); return;
            }
            String q;
            try { q = cleanContext(n.get("question").asText()); }
            catch (IllegalArgumentException e) { err(ex, 400, "CONTEXT_TOO_LONG", "The question must be at most " + MAX_CONTEXT_CHARS + " characters."); return; }
            if (q == null) { err(ex, 400, "BAD_REQUEST", "The question is empty."); return; }
            String source = n.path("sourceName").isTextual() ? n.get("sourceName").asText() : null;
            var run = cache.get(n.get("runId").asText(), source);
            if (run.isEmpty()) { err(ex, 404, "RUN_NOT_FOUND", "No cached result for this runId. Upload the file again."); return; }
            boolean preview = n.path("preview").isBoolean() && n.get("preview").asBoolean();
            boolean asked = n.path("allowAi").isBoolean() && n.get("allowAi").asBoolean();
            NvidiaExplainer adapter = null;
            String why = "ai_not_requested";
            if (asked && !preview) {
                if (!aiEnabled()) why = "ai_disabled";
                else if (aiPaused()) why = "ai_paused";
                else { adapter = ai(); why = "ai_unavailable"; }
            }
            send(ex, 200, ask(run.get(), q, adapter, why, preview));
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
