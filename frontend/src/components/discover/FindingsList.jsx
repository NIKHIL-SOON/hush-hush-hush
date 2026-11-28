import React, { useState } from "react";
import { ChevronRight, ChevronDown, Sparkles } from "lucide-react";
import { Card, CardContent } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Skeleton } from "@/components/ui/skeleton";
import { VerdictBadge } from "./VerdictBadge";

export function FindingsList({
  findings = [],
  onExplain,
  explanations = {},
  initialExplanations = {},
  runId,
}) {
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

  const handleExplainClick = (e, finding, findingKey) => {
    e.stopPropagation();
    // Ensure the row is expanded when Explain is clicked
    setExpandedIds((prev) => {
      const next = new Set(prev);
      next.add(findingKey);
      return next;
    });
    if (onExplain) {
      onExplain(finding);
    }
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

          // Lookup explanation state
          const cacheKey = runId ? `${runId}:${finding.findingId}` : finding.findingId;
          const explanationState =
            explanations[cacheKey] ||
            explanations[finding.findingId] ||
            (initialExplanations[finding.findingId]
              ? {
                  deterministicExplanation: initialExplanations[finding.findingId],
                  status: "NOT_ATTEMPTED",
                }
              : null);

          const isLoading = explanationState?.loading;
          const isRunNotFound =
            explanationState?.error?.code === "RUN_NOT_FOUND" ||
            explanationState?.error?.message?.includes("RUN_NOT_FOUND");
          const error = explanationState?.error;

          const deterministic =
            explanationState?.deterministicExplanation ||
            initialExplanations[finding.findingId];
          const aiExplanation = explanationState?.explanation;
          const status = explanationState?.status;
          const isAiSuccess = status === "AI_OK" || status === "AI_CACHED";
          const isFallback = status === "FALLBACK";
          const isNotAttempted = status === "NOT_ATTEMPTED";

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

                  {/* Explain button next to verdict badge */}
                  {onExplain && (
                    <Button
                      variant="outline"
                      size="xs"
                      onClick={(e) => handleExplainClick(e, finding, findingKey)}
                      disabled={isLoading}
                      className="h-6 px-2 text-[11px] font-medium border-neutral-200 hover:bg-neutral-100 text-slate-700 gap-1"
                    >
                      <Sparkles className="w-3 h-3 text-blue-600" />
                      {isLoading ? "Explaining..." : "Explain"}
                    </Button>
                  )}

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
                <div className="px-5 pb-4 pt-3 border-t border-neutral-100 bg-neutral-50/50 space-y-3.5">
                  {/* Explanation Area */}
                  {(explanationState || isLoading) && (
                    <div className="p-3.5 rounded-lg bg-white border border-neutral-200 space-y-2.5">
                      <div className="flex items-center justify-between">
                        <span className="text-[11px] font-semibold text-slate-700 uppercase tracking-wider">
                          Explanation
                        </span>
                        {status && (
                          <span className="text-[10px] font-mono text-slate-400">
                            {status}
                          </span>
                        )}
                      </div>

                      {isLoading && (
                        <div className="space-y-1.5 py-1">
                          <Skeleton className="h-4 w-5/6 rounded" />
                          <Skeleton className="h-3 w-2/3 rounded" />
                        </div>
                      )}

                      {isRunNotFound && (
                        <p className="text-xs text-rose-600 font-medium">
                          This analysis expired on the server. Upload the workbook again.
                        </p>
                      )}

                      {error && !isRunNotFound && (
                        <p className="text-xs text-rose-600">
                          {error.message || "Failed to retrieve explanation."}
                        </p>
                      )}

                      {/* Deterministic Explanation (always shown once available) */}
                      {deterministic && (
                        <div className="space-y-1.5 text-xs text-slate-700">
                          {deterministic.summary && (
                            <p className="font-medium text-slate-800">
                              {deterministic.summary}
                            </p>
                          )}

                          {deterministic.evidenceLines && deterministic.evidenceLines.length > 0 && (
                            <ul className="list-disc list-inside space-y-0.5 text-slate-600 text-[11px] pl-1">
                              {deterministic.evidenceLines.map((line, lIdx) => (
                                <li key={lIdx}>{line}</li>
                              ))}
                            </ul>
                          )}

                          {deterministic.caveats && deterministic.caveats.length > 0 && (
                            <ul className="list-disc list-inside space-y-0.5 text-slate-500 text-[11px] pl-1 italic">
                              {deterministic.caveats.map((cav, cIdx) => (
                                <li key={cIdx}>{cav}</li>
                              ))}
                            </ul>
                          )}
                        </div>
                      )}

                      {/* AI-written box when AI_OK or AI_CACHED */}
                      {isAiSuccess && aiExplanation && (
                        <div className="mt-2.5 p-3 rounded-md bg-blue-50/40 border border-blue-200 space-y-1.5 text-xs">
                          <div className="flex items-center gap-1.5 mb-1">
                            <Badge
                              variant="outline"
                              className="bg-blue-100 text-blue-800 border-blue-300 text-[10px] font-semibold px-1.5 py-0"
                            >
                              AI-written
                            </Badge>
                          </div>

                          {aiExplanation.summary && (
                            <p className="text-slate-800 font-medium">
                              {aiExplanation.summary}
                            </p>
                          )}

                          {aiExplanation.evidenceLines && aiExplanation.evidenceLines.length > 0 && (
                            <ul className="list-disc list-inside space-y-0.5 text-slate-700 text-[11px] pl-1">
                              {aiExplanation.evidenceLines.map((line, aIdx) => (
                                <li key={aIdx}>{line}</li>
                              ))}
                            </ul>
                          )}
                        </div>
                      )}

                      {/* Fallback status note */}
                      {isFallback && (
                        <p className="text-[11px] text-slate-400 italic">
                          AI unavailable, showing the deterministic explanation.
                        </p>
                      )}

                      {/* Not attempted status note */}
                      {isNotAttempted && explanationState?.reason && (
                        <p className="text-[11px] text-slate-400 italic">
                          {explanationState.reason}
                        </p>
                      )}
                    </div>
                  )}

                  {/* Raw Evidence items */}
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
