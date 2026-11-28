# hush-hush-hush

INNOVEDAM 2026, problem statement PS-03 "The Unwritten Process". Upload a workflow workbook (.xlsx). The backend rebuilds how each case actually moved, measures waiting time, checks each case against the written process (SOP), and explains every finding with the evidence behind it.

## How it works
1. Intake (`XlsxIntake`): reads the workbook, flags bad or missing data as intake issues instead of guessing.
2. Case building (`CaseBuilder`): turns event rows into cases, steps and waits.
3. Timing (`TimingAnalyzer`): elapsed time, waits, wait statistics and Timing findings.
4. Conformance (`ConformanceChecker`): compares each case with the SOP and the permitted routes. Verdicts: CONFORMS, DEVIATION, INVESTIGATE, UNKNOWN, INCOMPLETE. The Cases column `route_authorization` decides which SOP routes are permitted: "Standard" permits the SOP route Standard; "Approved" permits Standard and "Approved alternative" (matched case-insensitively, trimmed). Any other value gives ROUTE_UNKNOWN (verdict UNKNOWN). UNKNOWN is also given for an unrecognised Cases.status and for a PAIRING_UNRELIABLE finding (for example a case id in more than one Cases row). A case with no Cases row still gets a ROUTE_UNKNOWN finding, while its conformance verdict is null.
5. Explanations (`explain`): every finding gets a deterministic explanation built from its evidence. An optional AI explanation can be requested for one finding on click. It is off by default.

All numbers and verdicts come from deterministic code. AI never produces them. AI is optional and off by default: it is called during upload only when the request has `allowAi=true` and the host enables it (see `backend-api/README.md`).

## Layout
- `backend/` : the engine (Java 21, Maven). Packages under `com.hushhush`: `intake`, `model`, `engine`, `explain` (with `nvidia` adapter).
- `backend-api/` : HTTP server around the engine, with its own README for endpoints, response fields and AI gates. Has a Dockerfile.
- `docs/api-contract.md` : request and response shapes for the frontend.

## Build, run, test (Java 21, Maven)
    mvn -f backend/pom.xml install -DskipTests
    mvn -f backend-api/pom.xml package -DskipTests
    PORT=8080 java -jar backend-api/target/backend-api.jar
    # engine installed first; keep NVIDIA_API_KEY and HUSHHUSH_AI_ENABLED unset:
    mvn -f backend-api/pom.xml test

Docker (from the repo root, per `backend-api/Dockerfile`, not built or run in our checks): `docker build -f backend-api/Dockerfile -t hushhush-api .` then run with `-p 8080:8080`. The image runs the same jar and reads `PORT`.

## Status
- Implemented: intake, case building, Timing, Conformance, deterministic explanations, upload API, on-click explain route.
- Optional AI explanation: off by default. Needs host env `HUSHHUSH_AI_ENABLED=true`, `NVIDIA_API_KEY` in the environment, and `allowAi:true` in the request. Model: nvidia/nemotron-3.5-lightning-30b-a3b. The NVIDIA API Trial Terms of Service (https://assets.ngc.nvidia.com/products/api-catalog/legal/NVIDIA%20API%20Trial%20Terms%20of%20Service.pdf, sections 2.6 and 4.3) forbid uploading confidential information, and personal data unless an API service expressly permits it. Keep AI off for real company workbooks.
- Single-submit insight: POST /api/analyze accepts optional `context` (what the user wants insight on) and `allowAi`; with `allowAi=true` the response includes an AI `insight` built only from derived counts and statistics, labelled unverified. POST /api/ask asks a follow-up on a cached run. Activity labels and the typed text are free text and may contain personal data; screen the preview (`/api/ask` with `preview:true`) before sending.
- Testing: the API suite runs offline (no API key, no external network; the only traffic is to a fake server on loopback). Keep `NVIDIA_API_KEY` and `HUSHHUSH_AI_ENABLED` unset so tests stay offline; setting only the host flag may make tests that assume AI is off skip. It covers the four sample workbooks through upload, golden timing values, conformance id sets, the explain route gates, and multipart and size limits. Not verified: a real browser, deployment on Render, live NVIDIA calls through the single-submit route (one earlier live call used the two-step /api/ask path).
- Security: CORS is open and there is no authentication. Do not expose a deployment with AI enabled to untrusted users.
