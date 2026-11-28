# backend-api

HTTP wrapper around the engine in `backend/` (intake, CaseBuilder, TimingAnalyzer, ConformanceChecker, explanations). Owner: Nikhil.
Field reference: `docs/api-contract.md` (the source of truth is `ResultMapper.java`).

## Build and run (Java 21, Maven)
    mvn -f backend/pom.xml install -DskipTests      # installs the engine locally
    mvn -f backend-api/pom.xml package -DskipTests
    PORT=8080 java -jar backend-api/target/backend-api.jar

## Endpoints
- `GET /health` -> `{"status":"ok"}` (use for Render wake-up)
- `POST /api/analyze` multipart form, any field name, one .xlsx (max 10 MB). Returns the result JSON.
  Raw body also works (header `X-Filename` optional).
- `GET /api/runs/{runId}` -> same JSON from the in-memory cache (`?sourceName=` to pick a filename). 404 `RUN_NOT_FOUND` after a restart: upload again.
- Errors (upload): 400 EMPTY_FILE, NOT_XLSX, BAD_MULTIPART; 413 FILE_TOO_LARGE; 405 wrong method; 500 INTERNAL_ERROR for unexpected failures. The 10 MB limit applies to Content-Length and to the bytes read, so chunked uploads are limited too. Shape: `{"error":{"code":"...","message":"..."}}`. Intake errors use the engine's IntakeException code (HTTP 400). CORS is open (`*`).

## Result JSON (overview; see docs/api-contract.md and ResultMapper.java)
`runId` (SHA-256 of file bytes), `sourceName`, `headline`, `summary`, `cases[]`, `waitStats[]`, `findings[]` (Timing findings only, unchanged), `conformance`, `explanations`, `issues` (intake, pairing).
- `conformance`: `{status:"ok", caseVerdicts, findings, routeAssessments}`. `caseVerdicts` maps each Cases row's case_id to CONFORMS, DEVIATION, INVESTIGATE, UNKNOWN or INCOMPLETE. `findings` are Conformance findings (a CONFORMS case has no deviation findings but can still carry INFO findings). `routeAssessments` is present only for completed cases with several permitted routes and no exact match; it compares every permitted route and never says which one was followed.
- Each case also has `conformanceVerdict`.
- `explanations`: findingId to the deterministic Explanation (summary, evidenceLines, caveats, source DETERMINISTIC), for every Timing and Conformance finding. Upload calls a model only when the request has allowAi=true (see the single-submit section); otherwise never.
Per case: `caseId, status, routeAuthorization, priority, complexity, openedAt, conformanceVerdict, path[], steps[]`.
Headline: unchanged; the per-case timing fields are listed in `docs/api-contract.md` (cases) and `ResultMapper.java`.

Cases `route_authorization` "Standard" permits SOP route Standard; "Approved" permits Standard and "Approved alternative" (case-insensitive, trimmed); any other value gives ROUTE_UNKNOWN (verdict UNKNOWN). UNKNOWN is also given for an unrecognised Cases.status and for a PAIRING_UNRELIABLE finding (for example a case id in more than one Cases row). A case with no Cases row still gets a ROUTE_UNKNOWN finding, while its `conformanceVerdict` is null. A finding verdict can also be INFO.

## On-click explanation: POST /api/explain
Body, Content-Type application/json, max 4096 bytes. Minimal body: `{"runId":"...","findingId":"..."}`. Optional fields: `sourceName` (string) and `allowAi` (boolean, default false; only `true` asks for AI, anything else gives `ai_not_requested`). The finding is read only from the cached run for that runId (and sourceName, if given). Finding ids can repeat across runs, so they are always resolved inside the selected run.
Reply: `{runId, findingId, status, reason, explanation, deterministicExplanation}`. `status` is AI_OK, AI_CACHED, FALLBACK or NOT_ATTEMPTED. The deterministic text is always present. AI text must be shown as AI-written next to the deterministic evidence; a model answer that passes validation can still be wrong.
The model is called only when ALL hold: host env `HUSHHUSH_AI_ENABLED=true`, `NVIDIA_API_KEY` set in the process environment (with no key the adapter returns FALLBACK, reason no_api_key), request has `allowAi:true`, the finding verdict is DEVIATION or INVESTIGATE and is not a route comparison, the breaker is closed, and the per-process cap of 20 calls is not used up. Otherwise `status` is NOT_ATTEMPTED or FALLBACK. The API sets reason `ai_not_requested`, `ai_disabled`, `ai_paused` or `ai_unavailable` (the AI configuration could not be built; a missing key gives FALLBACK with the adapter reason `no_api_key`); the adapter sets its own reason codes (see `NvidiaExplainer.java` for the current list). A 401, 402, 403 or 429 from the provider pauses model calls for 10 minutes.
Errors: 400 BAD_REQUEST, 404 RUN_NOT_FOUND, 404 FINDING_NOT_FOUND, 405, 413 BODY_TOO_LARGE, 415 UNSUPPORTED_MEDIA_TYPE, 500 INTERNAL_ERROR.
The NVIDIA API Trial Terms of Service (https://assets.ngc.nvidia.com/products/api-catalog/legal/NVIDIA%20API%20Trial%20Terms%20of%20Service.pdf, sections 2.6 and 4.3) forbid uploading confidential information, and personal data unless an API service expressly permits it. Keep AI off for real company workbooks.
What the model receives when enabled: derived fact strings of one finding (evidence labels and values, unknowns, kind, labels). They come from workbook content and may contain case ids or other workbook text. The 20-call cap is a count limit, not a cost or access control. CORS is open and there is no authentication.

## Deploy (Render)
Docker, build context = repo root, Dockerfile path `backend-api/Dockerfile`. Render sets PORT. Free instances sleep: call /health first.

## Tests
`mvn -f backend-api/pom.xml test` ran 133 offline API tests in our check (264 together with the engine NVIDIA tests, which were run through the API module classpath because the engine module cannot resolve its JUnit provider offline). They need no API key and no external network; the only traffic is to a fake server on loopback. Keep `NVIDIA_API_KEY` and `HUSHHUSH_AI_ENABLED` unset so the tests stay offline; setting only the host flag may make tests that assume AI is off skip. Coverage: RunCache, upload for the four sample workbooks with golden timing and conformance values, multipart and size limits, and the explain route gates. Install the engine first (see Build).
Pass `sourceName` to /api/explain when the same file was uploaded under more than one name.

## Single-submit analyze with optional AI insight
Status: proposed in a pull request, not merged and not deployed. Tested offline against a fake model on loopback. Live history: one live model call earlier went through POST /api/ask (the run-live script, answer matched the derived facts, "Validate" missing in 22 cases); the single-submit /api/analyze flow has had NO live call.

### POST /api/analyze (multipart/form-data)

| Field | Required | Meaning |
|---|---|---|
| file | yes | the .xlsx workbook (any field name for the file part) |
| context | no | what the user wants insight on. Trimmed, max 500 characters, else 400 CONTEXT_TOO_LONG |
| allowAi | no | "true" = the user agrees to send the derived facts and the request text to NVIDIA's AI service with this click |

Response: the existing analysis JSON, unchanged, plus a top-level `insight` object only when `context` is present or `allowAi` is true. Errors: 400 BAD_MULTIPART (not a valid multipart form, truncated body or malformed filename quote), 400 BAD_REQUEST (malformed percent-escape in a `?context=` query), 400 CONTEXT_TOO_LONG, plus the existing upload errors. Prefer the multipart `context` field; do not put the request text in a URL.

| Request | insight |
|---|---|
| no context, no allowAi (older clients) | key absent, response identical to the previous contract |
| context typed, allowAi not true | status NOT_ATTEMPTED, reason ai_not_requested, answer null. Nothing is sent. |
| allowAi true, context blank | one AI call with a fixed overview question (request default_overview) |
| allowAi true, context typed | one AI call with the typed text (request custom) |

Server gates when allowAi is true: HUSHHUSH_AI_ENABLED must be true on the server (else reason ai_disabled); `NVIDIA_API_KEY` is read from the server environment only; with no key the adapter returns FALLBACK with reason no_api_key, and ai_unavailable means the AI configuration could not be built; a circuit breaker pauses AI after provider errors 401/402/403/429 (ai_paused). AI is off by default.

insight fields: status (AI_OK, AI_CACHED, FALLBACK, NOT_ATTEMPTED), reason, answer (null unless AI_OK or AI_CACHED), label, contextStatus (generated_with_context_unverified, generated_default_overview_unverified, not_generated), request (custom or default_overview), coverage {answerableFrom, notAnswerable}, note.

If the model fails, times out or its answer is rejected by the checks, the analysis is still returned with HTTP 200 and insight.status FALLBACK. Typed text and answers are not stored in the run cache and not returned by GET /api/runs. The same facts and request text repeated hit a small in-memory cache and make no new call. The cap of 20 model calls is shared by the adapter and the server process and lasts until restart (it is not per run or per user). It is a safety limit, not a billing control.

### What the AI receives (RunFacts, built by the server)

Counts and statistics only: totals, completed and open cases, cases per conformance verdict (and cases with no verdict), conformance findings per kind with distinct cases, up to 10 missing-step and 10 repeated-step activities ranked by distinct cases (names over 80 characters skipped and counted), the top 5 recorded route authorization values ranked by case count (the workbook's value, not which route a case followed), workbook-level wait statistics in minutes, waits before activity for up to 5 activities ranked by highest median (only activities with at least 10 waits), and coverage facts that state what was listed or skipped. Case ids, the actor and department columns and per-case rows are not included.

Activity names and route labels are free text from the workbook, and the user's request is free text; either can contain personal or sensitive information. The user must screen what is sent. POST /api/ask with preview true returns the exact outbound request and sends nothing.

The model cannot answer: causes, trends over time, per-case or per-person detail, departments, which route a case followed, slowest route, what-if changes. For those it is told to say the facts do not cover it. Verdicts and findings come only from the engine; the AI adds no labels or verdicts and its answer is marked unverified.

### POST /api/ask
JSON `{runId, question, sourceName?, allowAi?, preview?}`: follow-up question on a cached run, same gates and same facts. `preview:true` returns the exact outbound request and sends nothing. Errors: 400 BAD_REQUEST (not JSON, missing fields, empty question), 400 CONTEXT_TOO_LONG (question over 500 characters), 404 RUN_NOT_FOUND. The question and answer are not stored in the run cache.

### Other endpoints
- POST /api/explain: explanation of one finding (optional).
- GET /api/runs/{runId}: cached analysis, temporary (lost on restart or eviction).
- GET /health.

### Deployment limits
No authentication; CORS is open to any origin. Before enabling AI on a shared deployment add authentication, restrict origins and add request limits. The NVIDIA key stays on the server. The server binds all interfaces unless HUSHHUSH_BIND (for example 127.0.0.1) is set.

### Test status
API suite and the engine NVIDIA tests pass offline (264 tests in total, key and flag unset). The backend module's own surefire cannot resolve its JUnit provider offline, so the engine tests were run through the API module's classpath. Known engine limits (route names Standard and "Approved alternative" are hard-coded; an empty Event_Log gives all completed cases as DEVIATION) are not fixed and the docs do not claim general unseen-route handling.

