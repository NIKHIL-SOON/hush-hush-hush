# hush-hush-hush

INNOVEDAM 2026, problem statement PS-03 "The Unwritten Process". Upload a workflow workbook (.xlsx). The backend rebuilds how each case actually moved, measures waiting time, checks each case against the written process (SOP), and explains every finding with the evidence behind it.

## Live demo
- App: https://frontend-w1d6.vercel.app (open /discover, upload one of the four PS03 sample workbooks)
- API: https://hush-hush-hush.onrender.com (free instance: the first request after idle can take up to a minute; GET /health wakes it)
- Repo: https://github.com/Qwerty-2308/hush-hush-hush

## What FlowLens shows
- Landing page, then Discover (upload and chat) and Dashboard.
- Dashboard: case counts, median elapsed time and longest wait per workbook, findings by type, verdict mix, top 3 bottlenecks (slowest handoffs by average wait, handoffs seen in at least 5 cases), potential improvement estimates, process map with the slowest handoffs in red, findings table, CSV report download.
- Potential improvements are estimates from the event log: the slowest handoff compared with the typical handoff wait, and elapsed time on the approved alternative route compared with the standard route. They are labelled as estimates, not causes.
- Chat: answers about the run are computed in the browser from the analysis (bottlenecks, longest wait, deviations, repeats, open cases, approved route, improvements, any case id). Questions it cannot answer go to POST /api/ask (AI, optional). AI answers show a label saying they are unverified and limited to counts and workbook-level statistics.
- The last analysis is kept in the browser (localStorage), so a refresh keeps the result.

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
- `frontend/` : FlowLens web app (React + Vite): landing, Discover (upload and chat), Dashboard. Deployed on Vercel. See Live demo and Run the frontend.
- `docs/api-contract.md` : request and response shapes for the frontend.

## Build, run, test (Java 21, Maven)
    mvn -f backend/pom.xml install -DskipTests
    mvn -f backend-api/pom.xml package -DskipTests
    PORT=8080 java -jar backend-api/target/backend-api.jar
    # engine installed first; keep NVIDIA_API_KEY and HUSHHUSH_AI_ENABLED unset:
    mvn -f backend-api/pom.xml test

Docker (from the repo root, per `backend-api/Dockerfile`, not built or run in our checks): `docker build -f backend-api/Dockerfile -t hushhush-api .` then run with `-p 8080:8080`. The image runs the same jar and reads `PORT`.

## Run the frontend (Node 18+)
    cd frontend
    npm install
    # optional, default is http://localhost:8080
    echo "VITE_API_BASE_URL=http://localhost:8080" > .env.local
    npm run dev        # http://localhost:5173
    npm run build      # production build; vercel.json rewrites deep links to index.html
Deployed: frontend on Vercel (static build, SPA rewrite), backend on Render (Docker, backend-api/Dockerfile).

## Environment variables (backend, set on the host, never committed)
- PORT: set by Render.
- NVIDIA_API_KEY: key for the optional AI chat answers.
- HUSHHUSH_AI_ENABLED=true: turns AI on. Without it the API never calls a model.


## Status
- Implemented: intake, case building, Timing, Conformance, deterministic explanations, upload API, on-click explain route, ask route, and the FlowLens frontend (landing, dashboard, bottlenecks, improvement estimates, CSV report, local chat with AI fallback).
- Optional AI explanation: off by default. Needs host env `HUSHHUSH_AI_ENABLED=true`, `NVIDIA_API_KEY` in the environment, and `allowAi:true` in the request. Model: nvidia/nemotron-3.5-lightning-30b-a3b. The NVIDIA API Trial Terms of Service (https://assets.ngc.nvidia.com/products/api-catalog/legal/NVIDIA%20API%20Trial%20Terms%20of%20Service.pdf, sections 2.6 and 4.3) forbid uploading confidential information, and personal data unless an API service expressly permits it. Keep AI off for real company workbooks.
- Single-submit insight: POST /api/analyze accepts optional `context` (what the user wants insight on) and `allowAi`; with `allowAi=true` the response includes an AI `insight` built only from derived counts and statistics, labelled unverified. POST /api/ask asks a follow-up on a cached run. Activity labels and the typed text are free text and may contain personal data; screen the preview (`/api/ask` with `preview:true`) before sending.
- Testing: the API suite runs offline (no API key, no external network; the only traffic is to a fake server on loopback). Keep `NVIDIA_API_KEY` and `HUSHHUSH_AI_ENABLED` unset so tests stay offline; setting only the host flag may make tests that assume AI is off skip. It covers the four sample workbooks through upload, golden timing values, conformance id sets, the explain route gates, and multipart and size limits. Verified: the full flow in a real browser on all four sample workbooks against the Render backend, and live /api/ask with NVIDIA. Not verified: POST /api/analyze with allowAi on a live model (the frontend does not use it).
- Security: CORS is open and there is no authentication. The demo deployment has AI enabled (capped at 20 model calls per process, limited to counts and workbook statistics), so do not point it at real company workbooks or untrusted users. Keep AI off for real data.

## Evaluation evidence (the four released workbooks, live build)
| Workbook | Cases (done/open) | Findings | Median elapsed | Longest wait | Top bottleneck (avg wait) |
|---|---|---|---|---|---|
| Client Delivery | 125 (119/6) | 77 | 18h 47m | 18h, C001 | QA to Client approval, 3h 3m |
| Procure to Pay | 125 (119/6) | 71 | 17h 53m | 19h 42m, C083 | Invoice match to Payment approval, 2h 59m |
| IT Incident | 125 (121/4) | 71 | 17h 40m | 18h 40m, C079 | Triage to Assign, 3h |
| Employee Onboarding | 125 (119/6) | 67 | 19h 51m | 19h 57m, C116 | Security training to Manager review, 3h 42m |

Failure scenarios tested: not an .xlsx file (NOT_XLSX), workbook without the Cases sheet (MISSING_SHEET), file over 10 MB, server asleep or unreachable (friendly message with retry), AI off or failing (falls back to local answers), prompt-injection style question to the AI (blocked, no answer). Each run was checked in a browser on the live site; CSV exports were parsed and match the findings counts. Elapsed time is opened to last Complete; longest wait includes the first wait.
These are our own results on the public workbooks, not the jury's unseen cases.

## Assumptions and limitations
- Verdicts and numbers come from deterministic engine code. AI never produces them.
- Route rules: "Standard" and "Approved" are the route values the engine knows; any other value is reported as unknown.
- Improvement estimates are simple comparisons on the event log. They do not prove causes and assume the wait could be shortened without changing the work.
- AI only sees counts and workbook-level statistics, not per-case data, and cannot answer causes, per-person or what-if questions. Its answers are unverified.
- The run cache is in memory (last 20 runs): after a server restart, re-upload the workbook for AI answers. The free Render instance sleeps and is slow on the first request (up to a minute). The app pages are not designed for phone screens. CORS is open and there is no authentication. All data is synthetic.
- Not tested: the jury's unseen cases, other process types or column layouts.



## Team and contributions
- Divyesh: analysis engine (intake, case building, timing, conformance, explanations), AI explain and ask endpoints.
- Vinay: first frontend (chat-style Discover UI, findings and cases views).
- Nikhil Moolya: backend-api (upload API, caching, Docker), Render and Vercel deployment, dashboard, persistence, landing page, bottlenecks, improvements, CSV report, chat fallback, testing.
- Shahil and Ronak: research and UI/UX.

## Third-party libraries, models and tools
- Backend: Java 21, Maven, Apache POI (xlsx reading), Jackson, JUnit.
- Frontend: React, Vite, Tailwind CSS, shadcn/ui and Radix UI, TanStack Table, Recharts, React Flow, React Router, Lucide icons.
- Model: nvidia/nemotron-3.5-lightning-30b-a3b through the NVIDIA API, optional, only for AI chat answers and optional finding explanations.
- AI development tools: Antigravity and Instinct (Nikhil and Vinay), OpenCode and Instinct (Divyesh). Generated code was reviewed and tested by the team.
- Data: the four released PS03 sample workbooks from the organisers.
