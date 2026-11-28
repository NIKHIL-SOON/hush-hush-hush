import React from "react";
import { Card, CardContent } from "@/components/ui/card";
import { formatMinutes, timingStats } from "@/lib/dashboardData";

export function StatCards({ result, findingsCount }) {
  const s = result?.summary || {};
  const { elapsedMedian, longest } = timingStats(result);
  const cards = [
    { label: "Cases", value: s.totalCases ?? "-", color: "text-slate-900" },
    { label: "Completed", value: s.completedCases ?? "-", color: "text-emerald-600" },
    { label: "Open", value: s.openCases ?? "-", color: "text-amber-600" },
    { label: "Findings", value: findingsCount, color: "text-blue-600" },
    {
      label: "Elapsed (median per case)",
      value: formatMinutes(elapsedMedian),
      sub: "opened to last Complete",
      color: "text-slate-900",
    },
    {
      label: "Longest wait",
      value: formatMinutes(longest?.minutes),
      sub: longest ? `${longest.caseId}${longest.activity ? `, before ${longest.activity}` : ""} (incl. first wait)` : "",
      color: "text-rose-600",
    },
  ];
  return (
    <div className="grid grid-cols-2 lg:grid-cols-6 gap-4">
      {cards.map((c) => (
        <Card key={c.label} className="bg-white border-neutral-200 shadow-none">
          <CardContent className="p-5">
            <p className="text-xs font-medium text-slate-500 mb-1">{c.label}</p>
            <p className={`text-2xl font-bold tracking-tight ${c.color}`}>{c.value}</p>
            {c.sub && <p className="text-[11px] text-slate-400 mt-1 leading-snug">{c.sub}</p>}
          </CardContent>
        </Card>
      ))}
    </div>
  );
}
