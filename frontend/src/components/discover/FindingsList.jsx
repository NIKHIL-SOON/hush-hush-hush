import React, { useState } from "react";
import { ChevronRight, ChevronDown } from "lucide-react";
import { Card, CardContent } from "@/components/ui/card";
import { VerdictBadge } from "./VerdictBadge";

export function FindingsList({ findings = [] }) {
  const [expandedIds, setExpandedIds] = useState(new Set());

  const toggleExpand = (id) => {
    setExpandedIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  };

  if (!findings || findings.length === 0) {
    return (
      <Card className="bg-white border-neutral-200 shadow-none">
        <CardContent className="p-6 text-center text-sm text-slate-500">
          No findings were generated for this run.
        </CardContent>
      </Card>
    );
  }

  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between">
        <h2 className="text-base font-semibold text-slate-900 tracking-tight">
          Findings ({findings.length})
        </h2>
      </div>

      <div className="space-y-2">
        {findings.map((finding, idx) => {
          const findingKey = finding.findingId || `finding-${idx}`;
          const isExpanded = expandedIds.has(findingKey);
          const firstEvidence = finding.evidence?.[0];

          return (
            <Card
              key={findingKey}
              className="bg-white border-neutral-200 shadow-none transition-colors hover:border-neutral-300"
            >
              <div
                onClick={() => toggleExpand(findingKey)}
                className="p-3.5 flex items-center justify-between gap-3 cursor-pointer select-none"
              >
                <div className="flex flex-wrap items-center gap-2.5 min-w-0">
                  <button
                    type="button"
                    className="p-1 rounded text-slate-400 hover:text-slate-600 focus:outline-none"
                    aria-label={isExpanded ? "Collapse finding" : "Expand finding"}
                  >
                    {isExpanded ? (
                      <ChevronDown className="w-4 h-4 shrink-0" />
                    ) : (
                      <ChevronRight className="w-4 h-4 shrink-0" />
                    )}
                  </button>

                  <VerdictBadge verdict={finding.verdict} />

                  <code className="text-xs font-mono font-medium px-2 py-0.5 rounded bg-neutral-100 text-slate-700 border border-neutral-200">
                    {finding.kind || "-"}
                  </code>

                  {finding.caseId && (
                    <span className="text-xs font-semibold text-slate-800">
                      {finding.caseId}
                    </span>
                  )}

                  {finding.activity && (
                    <span className="text-xs text-slate-500">
                      {finding.activity}
                    </span>
                  )}

                  {firstEvidence?.value && (
                    <span className="text-xs text-slate-400 truncate max-w-xs">
                      • {firstEvidence.label ? `${firstEvidence.label}: ` : ""}{firstEvidence.value}
                    </span>
                  )}
                </div>
              </div>

              {/* Expanded details */}
              {isExpanded && (
                <div className="px-5 pb-4 pt-2 border-t border-neutral-100 bg-neutral-50/50 space-y-3">
                  {/* Evidence items */}
                  {finding.evidence && finding.evidence.length > 0 && (
                    <div className="space-y-1.5">
                      <p className="text-[11px] font-semibold text-slate-600 uppercase tracking-wider">
                        Evidence
                      </p>
                      <div className="space-y-1">
                        {finding.evidence.map((ev, evIdx) => (
                          <div
                            key={evIdx}
                            className="flex flex-wrap items-center gap-2 text-xs text-slate-700"
                          >
                            <span className="font-medium text-slate-800">
                              {ev.label || "Value"}:
                            </span>
                            <span>{ev.value ?? "-"}</span>
                            {ev.refs && ev.refs.length > 0 && (
                              <span className="font-mono text-[11px] text-slate-400 bg-white px-1.5 py-0.5 rounded border border-neutral-200">
                                {ev.refs
                                  .map((r) => `${r.sheet ?? "Sheet"}!${r.row ?? ""}`)
                                  .join(", ")}
                              </span>
                            )}
                          </div>
                        ))}
                      </div>
                    </div>
                  )}

                  {/* Unknowns */}
                  {finding.unknowns && finding.unknowns.length > 0 && (
                    <div className="space-y-1.5 pt-1">
                      <p className="text-[11px] font-semibold text-slate-600 uppercase tracking-wider">
                        Unknowns
                      </p>
                      <ul className="list-disc list-inside space-y-0.5 text-xs text-slate-600">
                        {finding.unknowns.map((unk, uIdx) => (
                          <li key={uIdx}>{unk}</li>
                        ))}
                      </ul>
                    </div>
                  )}
                </div>
              )}
            </Card>
          );
        })}
      </div>
    </div>
  );
}
