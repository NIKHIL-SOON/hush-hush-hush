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

## Result JSON
`runId` (SHA-256 of file bytes), `sourceName`, `headline`, `summary`, `cases[]`, `waitStats[]`, `findings[]`, `conformance` (status "pending" until Conformance lands), `issues` (intake, pairing).
Per case: `caseId, status, routeAuthorization, priority, complexity, openedAt, path[], steps[]`.
Headline (for judges): `elapsedMinutes` = opened_at to last Complete; `longestWaitMinutes` (+ `longestWaitBeforeActivity`, `longestWaitEvidence` with source rows) = longest wait including the first wait.
Labelled secondary values: `elapsedFirstStartToLastCompleteMinutes`, `longestWaitExcludingFirstMinutes`, `totalWaitAllMinutes`, `totalWaitLaterOnlyMinutes`.

## Deploy (Render)
Docker, build context = repo root, Dockerfile path `backend-api/Dockerfile`. Render sets PORT. Free instances sleep: call /health first.

## Not done
No explain endpoint (waits for Divyesh's explain module; will be scoped by runId). No conformance flags yet.
