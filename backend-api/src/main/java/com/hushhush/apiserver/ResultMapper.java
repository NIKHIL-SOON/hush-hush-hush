package com.hushhush.apiserver;

import com.hushhush.engine.BuildResult;
import com.hushhush.engine.BuiltCase;
import com.hushhush.engine.StepInstance;
import com.hushhush.engine.TimingResult;
import com.hushhush.model.CaseRow;
import com.hushhush.model.CaseTiming;
import com.hushhush.model.IntakeResult;
import com.hushhush.model.Wait;
import java.util.*;

/** Builds the JSON-ready result. Headline numbers are labelled; secondary variants are kept under their own names. */
final class ResultMapper {

    static Map<String, Object> map(String runId, String sourceName, IntakeResult intake, BuildResult built, TimingResult timing) {
        Map<String, CaseTiming> tByCase = new HashMap<>();
        for (CaseTiming t : timing.cases()) tByCase.put(t.caseId(), t);

        List<Map<String, Object>> cases = new ArrayList<>();
        int completed = 0, open = 0;
        for (BuiltCase bc : built.cases()) {
            CaseRow row = bc.caseRow();
            CaseTiming t = tByCase.get(bc.caseId());
            List<String> path = new ArrayList<>();
            List<Map<String, Object>> steps = new ArrayList<>();
            for (StepInstance s : bc.steps()) {
                if (s.complete() != null) path.add(s.activity());
                Map<String, Object> sj = new LinkedHashMap<>();
                sj.put("stepInstance", s.stepInstance());
                sj.put("activity", s.activity());
                sj.put("startedAt", s.startedAt());
                sj.put("completedAt", s.completedAt());
                sj.put("paired", s.isPaired());
                steps.add(sj);
            }
            boolean isCompleted = t != null && t.completedCase();
            if (isCompleted) completed++; else open++;
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("caseId", bc.caseId());
            c.put("status", row == null ? null : row.status());
            c.put("routeAuthorization", row == null ? null : row.routeAuthorization());
            c.put("priority", row == null ? null : row.priority());
            c.put("complexity", row == null ? null : row.complexity());
            c.put("openedAt", row == null ? null : row.openedAt());
            c.put("path", path);
            c.put("steps", steps);
            if (t != null) {
                // headline numbers for the judges
                c.put("elapsedMinutes", t.elapsedOpenedToLastComplete());
                Wait lw = t.longestWaitIncludingFirst();
                c.put("longestWaitMinutes", lw == null ? null : lw.minutes());
                c.put("longestWaitBeforeActivity", lw == null ? null : lw.activity());
                c.put("longestWaitEvidence", lw);
                // labelled secondary variants
                c.put("elapsedFirstStartToLastCompleteMinutes", t.elapsedFirstStartToLastComplete());
                Wait lx = t.longestWaitExcludingFirst();
                c.put("longestWaitExcludingFirstMinutes", lx == null ? null : lx.minutes());
                c.put("longestWaitExcludingFirstBeforeActivity", lx == null ? null : lx.activity());
                c.put("totalWaitAllMinutes", t.totalWaitAllMinutes());
                c.put("totalWaitLaterOnlyMinutes", t.totalWaitLaterOnlyMinutes());
                c.put("waits", t.waits());
                c.put("completedCase", t.completedCase());
            }
            cases.add(c);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalCases", cases.size());
        summary.put("completedCases", completed);
        summary.put("openCases", open);
        summary.put("caselessEvents", built.caselessEvents().size());
        summary.put("excludedWaits", timing.excludedWaitCount());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("runId", runId);
        out.put("sourceName", sourceName);
        out.put("headline", Map.of(
            "elapsedMinutes", "Cases.opened_at to last Complete",
            "longestWaitMinutes", "longest wait including the first wait (opened_at to first Start), policy P2"));
        out.put("summary", summary);
        out.put("cases", cases);
        out.put("waitStats", timing.stats());
        out.put("findings", timing.findings());
        out.put("conformance", Map.of("status", "pending", "note", "Conformance flags are not available yet."));
        out.put("issues", Map.of("intake", intake.issues(), "pairing", built.issues()));
        return out;
    }
}
