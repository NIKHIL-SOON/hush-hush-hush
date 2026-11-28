import React from "react";
import { CheckCircle2, AlertTriangle, ArrowUpRight } from "lucide-react";
import { VerdictBadge } from "@/components/discover/VerdictBadge";

export function AutoReview({ review }) {
  if (!review) return null;

  const {
    datasetLine,
    verdictCounts = {},
    strongPoints = [],
    weakPoints = [],
    weakPointsMore = 0,
    improvements = [],
  } = review;

  return (
    <div className="space-y-4 text-sm text-slate-800">
      {/* Dataset Line */}
      <div className="border-b border-neutral-100 pb-3">
        <p className="font-semibold text-slate-900 text-base tracking-tight">
          {datasetLine}
        </p>
      </div>

      {/* Verdict Count Chips */}
      {Object.keys(verdictCounts).length > 0 && (
        <div className="flex flex-wrap items-center gap-2 pt-1">
          <span className="text-xs font-semibold text-slate-600 uppercase tracking-wider mr-1">
            Verdicts:
          </span>
          {Object.entries(verdictCounts).map(([verdict, count]) => (
            <div
              key={verdict}
              className="inline-flex items-center gap-1.5 px-2 py-0.5 rounded-full bg-neutral-100 border border-neutral-200 text-xs"
            >
              <VerdictBadge verdict={verdict} className="text-[10px] px-1.5 py-0" />
              <span className="font-bold text-slate-800">{count}</span>
            </div>
          ))}
        </div>
      )}

      {/* Strong Points */}
      {strongPoints.length > 0 && (
        <div className="space-y-1.5 pt-1">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-emerald-800 uppercase tracking-wider">
            <CheckCircle2 className="w-3.5 h-3.5 text-emerald-600 shrink-0" />
            <span>Strong Points</span>
          </div>
          <ul className="list-disc list-inside space-y-1 text-xs text-slate-700 pl-1">
            {strongPoints.map((point, idx) => (
              <li key={idx} className="leading-relaxed">
                {point}
              </li>
            ))}
          </ul>
        </div>
      )}

      {/* Weak Points */}
      {weakPoints.length > 0 && (
        <div className="space-y-2 pt-1">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-rose-800 uppercase tracking-wider">
            <AlertTriangle className="w-3.5 h-3.5 text-rose-600 shrink-0" />
            <span>Weak Points & Deviations</span>
          </div>
          <div className="space-y-1.5">
            {weakPoints.map((wp, idx) => (
              <div
                key={wp.findingId || idx}
                className="p-2.5 rounded-md bg-neutral-50 border border-neutral-200/80 flex flex-col gap-1 text-xs"
              >
                <div className="flex flex-wrap items-center gap-2">
                  <VerdictBadge verdict={wp.verdict} className="text-[10px] px-1.5 py-0" />
                  {wp.caseId && (
                    <span className="font-semibold text-slate-800">
                      {wp.caseId}
                    </span>
                  )}
                  {wp.activity && (
                    <span className="text-slate-500">
                      Activity: {wp.activity}
                    </span>
                  )}
                </div>
                {wp.summary && (
                  <p className="text-slate-600 text-[11px] leading-relaxed">
                    {wp.summary}
                  </p>
                )}
              </div>
            ))}
            {weakPointsMore > 0 && (
              <p className="text-xs text-slate-500 italic pl-1">
                and {weakPointsMore} more findings requiring investigation.
              </p>
            )}
          </div>
        </div>
      )}

      {/* Improvements */}
      {improvements.length > 0 && (
        <div className="space-y-1.5 pt-1">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-blue-800 uppercase tracking-wider">
            <ArrowUpRight className="w-3.5 h-3.5 text-blue-600 shrink-0" />
            <span>Recommended Next Actions</span>
          </div>
          <ul className="list-disc list-inside space-y-1.5 text-xs text-slate-700 pl-1">
            {improvements.map((item, idx) => (
              <li key={idx} className="leading-relaxed">
                {item}
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
