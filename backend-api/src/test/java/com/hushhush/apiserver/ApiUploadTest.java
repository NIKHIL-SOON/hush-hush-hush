package com.hushhush.apiserver;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Upload of the 4 supplied workbooks through the real HTTP routes, offline, no model call (the key and HUSHHUSH_AI_ENABLED stay unset).
 * Oracles, none of them Java output: the golden per-case timing CSVs and Exp statistics from the Python/openpyxl oracle
 * (backend/src/test/resources/ps03-golden, same values AllDatasetsTimingTest uses) and the conformance counts and id lists in
 * golden-oracle.txt (openpyxl on the same files). runId is recomputed here as SHA-256 of the file bytes.
 * Resources: backend-api/src/test/resources, else ../backend/src/test/resources, else the test classpath (the ps03-golden CSVs must be reachable by one of these).
 * Contract assumption (v3, marked below): missing step in a Completed case -> DEVIATION, repeat only -> INVESTIGATE, in progress -> INCOMPLETE.
 * Uncompiled, unrun.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiUploadTest {

    record Spec(String name, int completed, int open, List<String> missing, List<String> inProgress, int repeatCases, double[] first, double[] later) {
        @Override public String toString() { return name; }
    }

    static Stream<Spec> specs() {
        return Stream.of(
                new Spec("client-delivery", 119, 6, List.of("C005", "C008", "C009", "C023", "C031", "C045", "C081", "C084", "C088", "C095", "C097", "C103", "C104", "C111", "C117", "C118"), List.of("C032", "C058", "C077", "C082", "C092", "C108"), 38,
                        new double[]{119, 66.63865546218487, 58, 150, 5, 190}, new double[]{861, 80.4308943089431, 58, 160, 3, 1080}),
                new Spec("p2p", 119, 6, List.of("C001", "C011", "C017", "C025", "C027", "C031", "C046", "C053", "C055", "C067", "C082", "C094", "C104"), List.of("C007", "C019", "C026", "C033", "C099", "C106"), 35,
                        new double[]{119, 62.21848739495798, 54, 136, 4, 186}, new double[]{859, 84.60069848661234, 60, 166, 2, 1182}),
                new Spec("it", 121, 4, List.of("C007", "C009", "C014", "C018", "C021", "C026", "C033", "C037", "C042", "C043", "C045", "C053", "C065", "C071", "C072", "C075", "C081", "C085", "C096", "C111", "C118", "C124"), List.of("C041", "C066", "C094", "C098"), 35,
                        new double[]{121, 61.20661157024794, 59, 114, 6, 176}, new double[]{854, 82.94847775175644, 58, 166, 2, 1120}),
                new Spec("onboarding", 119, 6, List.of("C002", "C009", "C013", "C014", "C018", "C020", "C029", "C045", "C051", "C059", "C064", "C068", "C083", "C088", "C097", "C115"), List.of("C008", "C066", "C069", "C081", "C106", "C110"), 35,
                        new double[]{119, 64.43697478991596, 54, 134, 4, 190}, new double[]{849, 87.83627797408717, 60, 166, 5, 1197}));
    }

    private HttpServer server;
    private HttpClient http;
    private String base;
    private final Map<String, byte[]> bytes = new LinkedHashMap<>();
    private final Map<String, JsonNode> runs = new LinkedHashMap<>();
    private final Map<String, String> raws = new LinkedHashMap<>();

    /** File under backend-api or ../backend test resources, else the test classpath. Fails loudly, never skips. */
    private static byte[] res(String rel) throws Exception {
        for (String p : new String[]{"src/test/resources/" + rel, "../backend/src/test/resources/" + rel})
            if (Files.exists(Path.of(p))) return Files.readAllBytes(Path.of(p));
        try (var in = ApiUploadTest.class.getResourceAsStream("/" + rel)) {
            if (in != null) return in.readAllBytes();
        }
        throw new AssertionError("test resource not found: " + rel + " (cwd " + Path.of("").toAbsolutePath() + ")");
    }

    private static String sha256(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    @BeforeAll
    void startAndUploadAll() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        Api.register(server, new RunCache(20));
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        http = HttpClient.newHttpClient();
        for (String n : List.of("client-delivery", "p2p", "it", "onboarding")) {
            byte[] b = res("ps03/" + n + ".xlsx");
            bytes.put(n, b);
            var r = upload(b, n + ".xlsx");
            assertEquals(200, r.statusCode(), n + ": " + r.body());
            raws.put(n, r.body());
            runs.put(n, Api.JSON.readTree(r.body()));
        }
    }

    @AfterAll
    void stop() { server.stop(0); }

    private HttpResponse<String> upload(byte[] b, String filename) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).header("Content-Type", "application/octet-stream")
                .header("X-Filename", filename).POST(HttpRequest.BodyPublishers.ofByteArray(b)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> explain(String json) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + "/api/explain")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, JsonNode> byCase(JsonNode run) {
        Map<String, JsonNode> m = new LinkedHashMap<>();
        for (JsonNode c : run.path("cases")) m.put(c.path("caseId").asText(), c);
        return m;
    }

    private static List<JsonNode> confFindings(JsonNode run) {
        List<JsonNode> l = new ArrayList<>();
        run.path("conformance").path("findings").forEach(l::add);
        return l;
    }

    private static Set<String> caseIdsOfKind(JsonNode run, String kind) {
        Set<String> s = new TreeSet<>();
        for (JsonNode f : confFindings(run)) if (kind.equals(f.path("kind").asText())) s.add(f.path("caseId").asText());
        return s;
    }

    // ------------------------------------------------------------------ identity, shape, serialization

    @ParameterizedTest @MethodSource("specs")
    void runIdIsTheSha256OfTheBytesAndTheSourceNameIsTheGivenOne(Spec s) throws Exception {
        var run = runs.get(s.name());
        assertEquals(sha256(bytes.get(s.name())), run.path("runId").asText());
        assertEquals(s.name() + ".xlsx", run.path("sourceName").asText());
        assertEquals(125, run.path("summary").path("totalCases").asInt());
        assertEquals(s.completed(), run.path("summary").path("completedCases").asInt());
        assertEquals(s.open(), run.path("summary").path("openCases").asInt());
        assertEquals(125, run.path("cases").size());
    }

    @ParameterizedTest @MethodSource("specs")
    void jsonHasNoNanDatesAreTextAndEnumsArePlainNames(Spec s) {
        String raw = raws.get(s.name());
        assertFalse(raw.contains("NaN") || raw.contains("Infinity"));
        for (String secret : new String[]{"apiKey", "Bearer", "nvapi", "NVIDIA_API_KEY"}) assertFalse(raw.contains(secret), secret);
        JsonNode c0 = runs.get(s.name()).path("cases").get(0);
        assertTrue(c0.path("openedAt").isTextual() && c0.path("openedAt").asText().matches("^\\d{4}-\\d\\d-\\d\\dT.*"), c0.path("openedAt").toString());
        JsonNode st = c0.path("steps").get(0);
        assertTrue(st.path("startedAt").isTextual() || st.path("startedAt").isNull());
        Set<String> verdicts = Set.of("CONFORMS", "DEVIATION", "INVESTIGATE", "INCOMPLETE", "UNKNOWN", "INFO");
        runs.get(s.name()).path("conformance").path("caseVerdicts").fields().forEachRemaining(e -> assertTrue(verdicts.contains(e.getValue().asText()), e.toString()));
        assertEquals("ok", runs.get(s.name()).path("conformance").path("status").asText());
    }

    // ------------------------------------------------------------------ Timing preserved (golden CSV + statistics oracle)

    @ParameterizedTest @MethodSource("specs")
    void timingNumbersPerCaseMatchTheGoldenCsvAndTopLevelFindingsStayTheTimingOnes(Spec s) throws Exception {
        var run = runs.get(s.name());
        var cases = byCase(run);
        List<String> lines = new String(res("ps03-golden/timing-" + s.name() + ".csv"), StandardCharsets.UTF_8).lines().toList();
        assertEquals(126, lines.size());
        for (String line : lines.subList(1, lines.size())) {
            String[] c = line.split(",", -1);
            JsonNode n = cases.get(c[0]);
            assertNotNull(n, c[0]);
            String at = s.name() + " " + c[0];
            assertEquals(Boolean.parseBoolean(c[1]), n.path("completedCase").asBoolean(), at + " completed");
            assertEquals(Long.parseLong(c[3]), n.path("elapsedMinutes").asLong(), at + " elapsed");
            assertEquals(Long.parseLong(c[4]), n.path("elapsedFirstStartToLastCompleteMinutes").asLong(), at + " elapsed first start");
            assertEquals(Long.parseLong(c[5]), n.path("totalWaitAllMinutes").asLong(), at + " total all");
            assertEquals(Long.parseLong(c[6]), n.path("totalWaitLaterOnlyMinutes").asLong(), at + " total later");
            if (c[7].isEmpty()) assertTrue(n.path("longestWaitMinutes").isNull(), at); else assertEquals(Long.parseLong(c[7]), n.path("longestWaitMinutes").asLong(), at + " longest incl");
            if (c[8].isEmpty()) assertTrue(n.path("longestWaitExcludingFirstMinutes").isNull(), at); else assertEquals(Long.parseLong(c[8]), n.path("longestWaitExcludingFirstMinutes").asLong(), at + " longest excl");
            assertEquals(Integer.parseInt(c[9]), n.path("waits").size(), at + " wait count");
        }
        assertTrue(run.path("findings").isArray());
        assertEquals(0, run.path("findings").size(), "no timing findings on the supplied data");
    }

    @ParameterizedTest @MethodSource("specs")
    void waitStatsMatchTheStatisticsOracle(Spec s) {
        for (var k : new Object[][]{{"FIRST_WAIT", s.first()}, {"LATER_WAIT", s.later()}}) {
            double[] e = (double[]) k[1];
            JsonNode st = null;
            for (JsonNode x : runs.get(s.name()).path("waitStats"))
                if ("FILE".equals(x.path("groupKind").asText()) && k[0].equals(x.path("kind").asText())) st = x;
            assertNotNull(st, s.name() + " " + k[0]);
            assertEquals((int) e[0], st.path("n").asInt());
            assertEquals(e[1], st.path("mean").asDouble(), 1e-6);
            assertEquals(e[2], st.path("median").asDouble(), 1e-9);
            assertEquals((long) e[3], st.path("p90").asLong());
            assertEquals((long) e[4], st.path("min").asLong());
            assertEquals((long) e[5], st.path("max").asLong());
        }
    }

    // ------------------------------------------------------------------ Conformance against the openpyxl oracle

    @ParameterizedTest @MethodSource("specs")
    void missingStepCasesAndInProgressCasesMatchTheOracleAndNoRouteKindsAppear(Spec s) {
        var run = runs.get(s.name());
        assertEquals(new TreeSet<>(s.missing()), caseIdsOfKind(run, "MISSING_STEP"));
        assertEquals(s.repeatCases(), caseIdsOfKind(run, "REPEATED_STEP").size());
        for (String kind : new String[]{"UNAUTHORIZED_ROUTE", "ORDER_DEVIATION", "FOREIGN_STEP"})
            assertTrue(caseIdsOfKind(run, kind).isEmpty(), kind);
        var verdicts = run.path("conformance").path("caseVerdicts");
        for (String id : s.inProgress()) assertEquals("INCOMPLETE", verdicts.path(id).asText(), id + " (contract v3: in progress is INCOMPLETE)");
    }

    @ParameterizedTest @MethodSource("specs")
    void caseVerdictsFollowTheV3ContractAndAreCopiedIntoEachCase(Spec s) {
        var run = runs.get(s.name());
        var verdicts = run.path("conformance").path("caseVerdicts");
        Set<String> missing = new TreeSet<>(s.missing());
        Set<String> repeat = caseIdsOfKind(run, "REPEATED_STEP");
        for (var e : byCase(run).entrySet()) {
            String id = e.getKey();
            assertEquals(verdicts.path(id).isMissingNode() ? null : verdicts.path(id).asText(),
                    e.getValue().path("conformanceVerdict").isNull() ? null : e.getValue().path("conformanceVerdict").asText(), id + " copied verdict");
            assertTrue(e.getValue().has("conformanceVerdict"), "field present (null allowed)");
            if (s.inProgress().contains(id)) continue;
            if (missing.contains(id)) assertEquals("DEVIATION", verdicts.path(id).asText(), id);
            else if (repeat.contains(id)) assertEquals("INVESTIGATE", verdicts.path(id).asText(), id);
            else assertEquals("CONFORMS", verdicts.path(id).asText(), id);
        }
    }

    @ParameterizedTest @MethodSource("specs")
    void routeEvidenceIsAttachedExactlyToRouteKindsOfCasesWithAssessments(Spec s) {
        var run = runs.get(s.name());
        var ra = run.path("conformance").path("routeAssessments");
        Set<String> routeKinds = Set.of("MISSING_STEP", "FOREIGN_STEP", "ORDER_DEVIATION");
        for (JsonNode f : confFindings(run)) {
            int items = 0;
            for (JsonNode e : f.path("evidence")) if (e.path("label").asText().startsWith("Route comparison: ")) items++;
            int expected = routeKinds.contains(f.path("kind").asText()) && ra.has(f.path("caseId").asText()) ? ra.path(f.path("caseId").asText()).size() : 0;
            assertEquals(expected, items, f.path("findingId").asText());
        }
    }

    // ------------------------------------------------------------------ explanations at upload: deterministic, one per finding, per run

    @ParameterizedTest @MethodSource("specs")
    void everyFindingHasOneDeterministicExplanationForThisRunOnly(Spec s) {
        var run = runs.get(s.name());
        List<String> ids = new ArrayList<>();
        run.path("findings").forEach(f -> ids.add(f.path("findingId").asText()));
        confFindings(run).forEach(f -> ids.add(f.path("findingId").asText()));
        assertEquals(new HashSet<>(ids).size(), ids.size(), "finding ids unique inside one run (no timing/conformance collision)");
        var ex = run.path("explanations");
        assertEquals(ids.size(), ex.size(), "no explanation silently dropped by a key collision");
        for (String id : ids) {
            JsonNode e = ex.path(id);
            assertFalse(e.isMissingNode(), id);
            assertEquals("DETERMINISTIC", e.path("source").asText(), id);
            assertEquals(id, e.path("findingId").asText());
            assertEquals(run.path("runId").asText(), e.path("runId").asText());
            assertEquals(s.name() + ".xlsx", e.path("datasetId").asText());
            assertFalse(e.path("summary").asText().isBlank());
            assertTrue(e.path("caveats").size() >= 1, id + " caveats always include the unknowns or the default");
        }
    }

    // ------------------------------------------------------------------ cached GET

    @ParameterizedTest @MethodSource("specs")
    void cachedGetReturnsTheSameJsonAsTheUpload(Spec s) throws Exception {
        String id = runs.get(s.name()).path("runId").asText();
        assertEquals(raws.get(s.name()), get("/api/runs/" + id).body());
        assertEquals(raws.get(s.name()), get("/api/runs/" + id + "?sourceName=" + URLEncoder.encode(s.name() + ".xlsx", StandardCharsets.UTF_8)).body());
        assertEquals(404, get("/api/runs/" + id + "?sourceName=other.xlsx").statusCode());
        assertEquals(404, get("/api/runs/" + "0".repeat(64)).statusCode());
    }

    @Test
    void uploadingTheFourFilesDidNotDisturbEachOthersCachedRuns() throws Exception {
        for (var e : runs.entrySet()) assertEquals(raws.get(e.getKey()), get("/api/runs/" + e.getValue().path("runId").asText()).body());
        assertEquals(4, new HashSet<>(runs.values().stream().map(r -> r.path("runId").asText()).toList()).size());
    }

    // ------------------------------------------------------------------ explain on the real runs: ids repeat across runs, selection is by run

    @Test
    void sameFindingIdInDifferentRunsExplainsOnlyTheSelectedRun() throws Exception {
        // pick ids that exist in at least two runs
        Map<String, List<String>> runsById = new LinkedHashMap<>();
        for (var e : runs.entrySet()) for (JsonNode f : confFindings(e.getValue())) runsById.computeIfAbsent(f.path("findingId").asText(), k -> new ArrayList<>()).add(e.getKey());
        var shared = runsById.entrySet().stream().filter(e -> e.getValue().size() >= 2).map(Map.Entry::getKey).sorted().toList();
        assertFalse(shared.isEmpty(), "finding ids repeat across the four files");
        int checked = 0;
        for (String fid : shared.subList(0, Math.min(5, shared.size()))) {
            List<String> owners = runsById.get(fid);
            for (String name : owners) {
                var run = runs.get(name);
                String caseId = null;
                for (JsonNode f : confFindings(run)) if (f.path("findingId").asText().equals(fid)) caseId = f.path("caseId").asText();
                var r = explain("{\"runId\":\"" + run.path("runId").asText() + "\",\"sourceName\":\"" + name + ".xlsx\",\"findingId\":\"" + fid + "\"}");
                assertEquals(200, r.statusCode(), r.body());
                JsonNode j = Api.JSON.readTree(r.body());
                assertEquals(run.path("runId").asText(), j.path("runId").asText());
                assertEquals(name + ".xlsx", j.path("explanation").path("datasetId").asText());
                assertEquals("NOT_ATTEMPTED", j.path("status").asText());
                assertEquals("ai_not_requested", j.path("reason").asText());
                assertEquals(run.path("explanations").path(fid), j.path("explanation"), "same wording as the upload's explanation for this run");
                for (String other : owners) if (!other.equals(name)) {
                    assertFalse(r.body().contains(runs.get(other).path("runId").asText()), "leaked run id of " + other);
                    assertFalse(r.body().contains(other + ".xlsx"), "leaked dataset name of " + other);
                }
                checked++;
            }
        }
        assertTrue(checked >= 2);
    }

    @Test
    void allowAiTrueWithTheHostGateOffStaysDeterministicOnARealRun() throws Exception {
        Assumptions.assumeFalse(Api.aiEnabled(), "HUSHHUSH_AI_ENABLED is set in this JVM");
        var run = runs.get("p2p");
        String fid = confFindings(run).get(0).path("findingId").asText();
        var r = explain("{\"runId\":\"" + run.path("runId").asText() + "\",\"findingId\":\"" + fid + "\",\"allowAi\":true}");
        JsonNode j = Api.JSON.readTree(r.body());
        assertEquals("NOT_ATTEMPTED", j.path("status").asText());
        assertEquals("ai_disabled", j.path("reason").asText());
        assertEquals("DETERMINISTIC", j.path("explanation").path("source").asText());
    }

    // ------------------------------------------------------------------ same bytes under two names, multipart, bad input, concurrency

    @Test
    void sameBytesUnderTwoNamesGiveTwoCachedEntriesAndNameSelectsOne() throws Exception {
        byte[] b = bytes.get("it");
        var r = upload(b, "it-copy.xlsx");
        assertEquals(200, r.statusCode());
        JsonNode copy = Api.JSON.readTree(r.body());
        assertEquals(runs.get("it").path("runId").asText(), copy.path("runId").asText());
        assertEquals("it-copy.xlsx", copy.path("sourceName").asText());
        String id = copy.path("runId").asText();
        assertEquals("it-copy.xlsx", Api.JSON.readTree(get("/api/runs/" + id).body()).path("sourceName").asText(), "latest wins");
        assertEquals("it.xlsx", Api.JSON.readTree(get("/api/runs/" + id + "?sourceName=it.xlsx").body()).path("sourceName").asText());
        assertEquals(raws.get("it"), get("/api/runs/" + id + "?sourceName=it.xlsx").body());
    }

    @Test
    void multipartUploadGivesTheSameRunIdAndTheFilename() throws Exception {
        byte[] b = bytes.get("onboarding");
        String boundary = "----hhTestBoundary7MA4YWxkTrZu0gW";
        var out = new ByteArrayOutputStream();
        out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"mp-onboarding.xlsx\"\r\n"
                + "Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var r = http.send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, r.statusCode(), r.body());
        JsonNode j = Api.JSON.readTree(r.body());
        assertEquals(sha256(b), j.path("runId").asText());
        assertEquals("mp-onboarding.xlsx", j.path("sourceName").asText());
        assertEquals(125, j.path("cases").size());
    }

    @Test
    void badUploadsAreClientErrorsWithAnErrorCodeNeverAnInternalError() throws Exception {
        for (byte[] bad : new byte[][]{new byte[0], "not an xlsx".getBytes(StandardCharsets.UTF_8), Arrays.copyOf(bytes.get("p2p"), 3000)}) {
            var r = upload(bad, "bad.xlsx");
            assertTrue(r.statusCode() >= 400 && r.statusCode() < 500, r.statusCode() + " " + r.body());
            JsonNode err = Api.JSON.readTree(r.body()).path("error");
            assertFalse(err.path("code").asText().isBlank());
            assertNotEquals("INTERNAL_ERROR", err.path("code").asText());
        }
        var get = http.send(HttpRequest.newBuilder(URI.create(base + "/api/analyze")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(405, get.statusCode());
    }

    @Test
    void parallelUploadsAllSucceedWithTheirOwnRunIds() throws Exception {
        var pool = Executors.newFixedThreadPool(8);
        List<Future<String[]>> fs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            final String n = List.of("client-delivery", "p2p", "it", "onboarding").get(i % 4);
            fs.add(pool.submit(() -> {
                var r = upload(bytes.get(n), n + ".xlsx");
                return new String[]{n, String.valueOf(r.statusCode()), Api.JSON.readTree(r.body()).path("runId").asText()};
            }));
        }
        for (var f : fs) {
            String[] v = f.get(120, TimeUnit.SECONDS);
            assertEquals("200", v[1], v[0]);
            assertEquals(sha256(bytes.get(v[0])), v[2]);
        }
        pool.shutdownNow();
    }
}
