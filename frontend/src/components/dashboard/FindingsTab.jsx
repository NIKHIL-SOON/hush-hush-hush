import React, { useState } from "react";
import { Card, CardContent } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { VerdictBadge } from "@/components/discover/VerdictBadge";
import { explainFinding } from "@/api/explain";

function ExplanationBody({ exp }) {
  if (!exp) return <p className="text-sm text-slate-500">No explanation available for this finding.</p>;
  return (
    <div className="space-y-2 text-sm text-slate-700">
      {exp.summary && <p className="leading-relaxed">{exp.summary}</p>}
      {exp.evidenceLines?.length > 0 && (
        <ul className="list-disc pl-5 space-y-1 text-xs text-slate-600">
          {exp.evidenceLines.map((l, i) => (
            <li key={i}>{l}</li>
          ))}
        </ul>
      )}
      {exp.caveats?.length > 0 && (
        <p className="text-xs text-slate-500">Caveats: {exp.caveats.join(" ")}</p>
      )}
    </div>
  );
}

function FindingRow({ finding, result }) {
  const [open, setOpen] = useState(false);
  const [state, setState] = useState({ status: "idle" });
  const base = result.explanations?.[finding.findingId];

  const explain = async () => {
    setState({ status: "loading" });
    try {
      const r = await explainFinding({
        runId: result.runId,
        findingId: finding.findingId,
        sourceName: result.sourceName,
        allowAi: true,
      });
      setState({ status: "done", response: r });
    } catch (err) {
      setState({ status: "error", message: err.message || "Could not get an explanation." });
    }
  };

  const aiText = state.status === "done" && (state.response.status === "AI_OK" || state.response.status === "AI_CACHED");
  const shown = aiText ? state.response.explanation : base;

  return (
    <div className="border border-neutral-200 rounded-lg bg-white">
      <button
        type="button"
        onClick={() => setOpen((o) => !o)}
        className="w-full flex items-center justify-between gap-3 px-4 py-3 text-left"
      >
        <span className="text-sm text-slate-800">
          <span className="font-semibold">{finding.caseId}</span>
          {finding.activity ? <span className="text-slate-500"> · {finding.activity}</span> : null}
        </span>
        <VerdictBadge verdict={finding.verdict} />
      </button>
      {open && (
        <div className="px-4 pb-4 space-y-3 border-t border-neutral-100 pt-3">
          {aiText && <p className="text-[11px] font-semibold text-blue-700 uppercase tracking-wider">AI-written</p>}
          <ExplanationBody exp={shown} />
          <div className="flex items-center gap-3">
            {state.status === "idle" && (
              <Button variant="outline" size="sm" onClick={explain} className="text-xs">
                Explain
              </Button>
            )}
            {state.status === "loading" && <span className="text-xs text-slate-500 animate-pulse">Asking the explanation service...</span>}
            {state.status === "done" && !aiText && (
              <span className="text-xs text-slate-500">AI unavailable, showing the deterministic explanation.</span>
            )}
            {state.status === "error" && (
              <>
                <span className="text-xs text-rose-700">{state.message}</span>
                <Button variant="outline" size="sm" onClick={explain} className="text-xs">
                  Retry
                </Button>
              </>
            )}
          </div>
        </div>
      )}
    </div>
  );
}

export function FindingsTab({ groups, result }) {
  if (groups.length === 0) {
    return (
      <Card className="bg-white border-neutral-200 shadow-none">
        <CardContent className="p-6 text-center text-sm text-slate-500">No findings were generated for this run.</CardContent>
      </Card>
    );
  }
  return (
    <div className="space-y-6">
      {groups.map(([kind, list]) => (
        <section key={kind} className="space-y-2">
          <h3 className="text-sm font-semibold text-slate-900">
            {kind.replace(/_/g, " ")} <span className="text-slate-400 font-normal">({list.length})</span>
          </h3>
          <div className="space-y-2">
            {list.map((f) => (
              <FindingRow key={f.findingId} finding={f} result={result} />
            ))}
          </div>
        </section>
      ))}
    </div>
  );
}
