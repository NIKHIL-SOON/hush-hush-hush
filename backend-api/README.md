# backend-api

HTTP wrapper around the engine in `backend/` (intake, CaseBuilder, TimingAnalyzer). Owner: Nikhil. Does not edit anything outside this folder.
Needs the engine from commit e2554336 (branch parser/xlsx-intake-and-build-deps) or later.

## Build and run (Java 21, Maven)
    mvn -f backend/pom.xml install -DskipTests      # installs the engine locally
    mvn -f backend-api/pom.xml package -DskipTests
    PORT=8080 java -jar backend-api/target/backend-api.jar

## Endpoints
- `GET /health` -> `{"status":"ok"}` (use for Render wake-up)
- `POST /api/analyze` multipart form, any field name, one .xlsx (max 10 MB). Returns the result JSON.
  Raw body also works (header `X-Filename` optional).
- `GET /api/runs/{runId}` -> same JSON from the in-memory cache (`?sourceName=` to pick a filename). 404 `RUN_NOT_FOUND` after a restart: upload again.
- Errors: `{"error":{"code":"...","message":"..."}}`. Intake errors use the engine's IntakeException code (HTTP 400). CORS is open (`*`).

## Result JSON (candidate, not deployed)
`runId` (SHA-256 of file bytes), `sourceName`, `headline`, `summary`, `cases[]`, `waitStats[]`, `findings[]` (Timing findings only, unchanged), `conformance`, `explanations`, `issues` (intake, pairing).
- `conformance`: `{status:"ok", caseVerdicts, findings, routeAssessments}`. `caseVerdicts` maps each Cases row's case_id to CONFORMS, DEVIATION, INVESTIGATE, UNKNOWN or INCOMPLETE. `findings` are Conformance findings (a conforming case has none). `routeAssessments` is present only for completed cases with several permitted routes and no exact match; it compares every permitted route and never says which one was followed.
- Each case also has `conformanceVerdict`.
- `explanations`: findingId to the deterministic Explanation (summary, evidenceLines, caveats, source DETERMINISTIC), for every Timing and Conformance finding. Upload never calls a model.
Per case: `caseId, status, routeAuthorization, priority, complexity, openedAt, conformanceVerdict, path[], steps[]`.
Headline (for judges): unchanged, see the fields below.

Route names are fixed in the engine: route_authorization "Standard" permits SOP route Standard; "Approved" permits Standard and "Approved alternative"; any other value gives ROUTE_UNKNOWN.

## On-click explanation: POST /api/explain
Body, Content-Type application/json: `{"runId","findingId","sourceName"?,"allowAi":true}` (max 4096 bytes). The finding is read only from the cached run for that runId (and sourceName, if given). Finding ids can repeat across runs, so they are always resolved inside the selected run.
Reply: `{runId, findingId, status, reason, explanation, deterministicExplanation}`. `status` is AI_OK, AI_CACHED, FALLBACK or NOT_ATTEMPTED. The deterministic text is always present. AI text must be shown as AI-written next to the deterministic evidence; a model answer that passes validation can still be wrong.
The model is called only when ALL hold: host env `HUSHHUSH_AI_ENABLED=true`, `NVIDIA_API_KEY` set in the process environment, request has `allowAi:true`, the finding verdict is DEVIATION or INVESTIGATE and is not a route comparison, the breaker is closed, and the per-process cap of 20 calls is not used up. Otherwise `status` is NOT_ATTEMPTED (reason ai_not_requested, ai_disabled, ai_paused, ai_unavailable, verdict_not_ai_eligible, route_comparison_deterministic_only) or FALLBACK (adapter reason). A 401, 402, 403 or 429 from the provider pauses model calls for 10 minutes.
Errors: 400 BAD_REQUEST, 404 RUN_NOT_FOUND, 404 FINDING_NOT_FOUND, 405, 413 BODY_TOO_LARGE, 415 UNSUPPORTED_MEDIA_TYPE.
What the model receives when enabled: derived fact strings of one finding (evidence labels and values, unknowns, kind, labels). They come from workbook content and may contain case ids or other workbook text. The 20-call cap is a count limit, not a cost or access control. CORS is open and there is no authentication.

## Deploy (Render)
Docker, build context = repo root, Dockerfile path `backend-api/Dockerfile`. Render sets PORT. Free instances sleep: call /health first.

## Not done
Not built, tested or deployed yet. No live model call has been made through this API. Billing allocation and data-disclosure scope are not settled, so keep AI off by default.
