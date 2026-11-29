import React from "react";
import { VerdictBadge } from "@/components/discover/VerdictBadge";

const ROWS = [
  ["CONFORMS", "Follows the SOP, or an approved alternative route."],
  ["DEVIATION", "A completed case has no log entry for a step the SOP marks Mandatory."],
  ["INVESTIGATE", "A step happened more than once (rework or a repeat approval). The log shows it, not whether it was harmful, so someone should look."],
  ["INCOMPLETE", "The case is still in progress, so missing later steps are not judged."],
];

export function VerdictLegend() {
  return (
    <div className="rounded-2xl border border-slate-200 bg-white p-4">
      <p className="text-sm font-semibold text-slate-900 mb-2">What the verdicts mean</p>
      <ul className="grid grid-cols-1 md:grid-cols-2 gap-x-6 gap-y-2">
        {ROWS.map(([v, text]) => (
          <li key={v} className="flex items-start gap-2 text-xs text-slate-600">
            <VerdictBadge verdict={v} className="shrink-0 mt-0.5" />
            <span>{text}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
