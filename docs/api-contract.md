# API contract

Base: the backend-api server (default port 8080, `PORT` env). CORS is open and there is no authentication. Errors have the shape `{"error":{"code":"...","message":"..."}}`. Details of the AI gates are in `backend-api/README.md`. The source of truth is `ResultMapper.java` and the engine records in `backend/src/main/java/com/hushhush/model`; `waitStats[]` below is an overview only.

## GET /health
`{"status":"ok"}`. Call it first on Render, free instances sleep.

## POST /api/analyze
Multipart form, any field name, one .xlsx file, max 10 MB (a raw body also works, optional `X-Filename` header). Optional text fields `context` (max 500 characters) and `allowAi` ("true") add an `insight` object to the response, see the section at the end. Other form fields are ignored.

Response 200:
- `runId`: SHA-256 of the file bytes. `sourceName`: the file name.
- `headline`: text labels for the two headline numbers (`elapsedMinutes`, `longestWaitMinutes`).
- `summary`: `totalCases, completedCases, openCases, caselessEvents, excludedWaits`.
- `cases[]`: one per case.
  - Always: `caseId, status, routeAuthorization, priority, complexity, openedAt` (every field other than `caseId` is Cases-row metadata and is null when there is no Cases row), `path[]`, `conformanceVerdict` (null when the case has no Cases row), `steps[]`.
  - `steps[]` items: `stepInstance, activity, startedAt, completedAt, paired`.
  - Timing fields (present when the case has timing): `elapsedMinutes, longestWaitMinutes, longestWaitBeforeActivity, longestWaitEvidence, elapsedFirstStartToLastCompleteMinutes, longestWaitExcludingFirstMinutes, longestWaitExcludingFirstBeforeActivity, totalWaitAllMinutes, totalWaitLaterOnlyMinutes, waits[], completedCase`.
- `waitStats[]`: wait statistics per group (overview; see TimingStats/WaitStats).
- `findings[]`: Timing findings only (see Finding shape below).
- `conformance`: `{status, caseVerdicts, findings, routeAssessments}`. `caseVerdicts` maps case_id to CONFORMS, DEVIATION, INVESTIGATE, UNKNOWN or INCOMPLETE. `findings` are Conformance findings (a CONFORMS case can still carry INFO findings). `routeAssessments` compares the permitted routes for a completed case with no exact match and never says which route was followed.
- `explanations`: findingId to the deterministic explanation `{runId, datasetId, findingId, summary, evidenceLines[], caveats[], source}` (source DETERMINISTIC), for every Timing and Conformance finding.
- `issues`: `{intake[], pairing[]}`.

Finding shape (Timing and Conformance): `findingId, stage, caseId, kind, verdict, activity, evidence[], unknowns[], labels{}, refs[]`. `verdict` is one of CONFORMS, DEVIATION, INVESTIGATE, UNKNOWN, INCOMPLETE or INFO. caseId and activity can be null.

Route authorization: Cases `route_authorization` "Standard" permits SOP route Standard; "Approved" permits Standard and "Approved alternative"; anything else gives a ROUTE_UNKNOWN finding (verdict UNKNOWN). A case with no Cases row also gets a ROUTE_UNKNOWN finding, while its `conformanceVerdict` is null. A CONFORMS case has no deviation findings but can still carry INFO findings.

Errors: 400 EMPTY_FILE, NOT_XLSX, BAD_MULTIPART or an intake code; 405 METHOD_NOT_ALLOWED; 413 FILE_TOO_LARGE (checked from Content-Length and again on the bytes read, so chunked uploads are limited too); 500 INTERNAL_ERROR for any unexpected failure.

## GET /api/runs/{runId}
Same JSON from the in-memory cache. `?sourceName=` picks a filename. 404 RUN_NOT_FOUND after a server restart: upload again.

## POST /api/explain
Content-Type application/json, max 4096 bytes. Minimal body: `{"runId":"...","findingId":"..."}`. Optional fields: `sourceName` (string) and `allowAi` (boolean, default false; only `true` asks for AI, anything else gives `ai_not_requested`). Pass `sourceName` when the same file was uploaded under more than one name, otherwise the latest name is used.
Response: `{runId, findingId, status, reason, explanation, deterministicExplanation}`. `status` is AI_OK, AI_CACHED, FALLBACK or NOT_ATTEMPTED. The deterministic text is always present. Show AI text labelled as AI-written, next to the evidence.
`reason` codes set by the API: `ai_not_requested`, `ai_disabled`, `ai_paused`, `ai_unavailable` (AI configuration could not be built; a missing key gives FALLBACK with the adapter reason `no_api_key`). The adapter adds its own codes (for example `verdict_not_ai_eligible`, `route_comparison_deterministic_only`, `input_too_long`, `timeout`, `network_error`, `bad_json`, `http_NNN`, `internal_error`, `busy`, and validation codes such as `unsupported_number`); see `NvidiaExplainer.java` for the list it currently uses.
Errors: 400 BAD_REQUEST, 404 RUN_NOT_FOUND, 404 FINDING_NOT_FOUND, 405, 413 BODY_TOO_LARGE, 415 UNSUPPORTED_MEDIA_TYPE, 500 INTERNAL_ERROR.

## Single-submit insight and POST /api/ask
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

