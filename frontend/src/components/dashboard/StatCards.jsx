import React from "react";
import { AlertTriangle, CheckCircle2, CircleDashed, Hourglass, Layers, Timer } from "lucide-react";
import { Card, CardContent } from "@/components/ui/card";
import { formatMinutes, timingStats } from "@/lib/dashboardData";

export function StatCards({ result, findingsCount }) {
  const s = result?.summary || {};
  const { elapsedMedian, longest } = timingStats(result);
  const cards = [
    { label: "Cases", value: s.totalCases ?? "-", color: "text-slate-900", Icon: Layers, tint: "bg-slate-100 text-slate-700", bar: "bg-slate-400" },
    { label: "Completed", value: s.completedCases ?? "-", color: "text-emerald-600", Icon: CheckCircle2, tint: "bg-emerald-50 text-emerald-600", bar: "bg-emerald-500" },
    { label: "Open", value: s.openCases ?? "-", color: "text-amber-600", Icon: CircleDashed, tint: "bg-amber-50 text-amber-600", bar: "bg-amber-500" },
    { label: "Findings", value: findingsCount, color: "text-blue-700", Icon: AlertTriangle, tint: "bg-blue-50 text-blue-700", bar: "bg-blue-600" },
    {
      label: "Elapsed (median per case)",
      value: formatMinutes(elapsedMedian),
      sub: "opened to last Complete",
      color: "text-slate-900",
      Icon: Timer,
      tint: "bg-indigo-50 text-indigo-600",
      bar: "bg-indigo-500",
    },
    {
      label: "Longest wait",
      value: formatMinutes(longest?.minutes),
      sub: longest ? `${longest.caseId}${longest.activity ? `, before ${longest.activity}` : ""} (incl. first wait)` : "",
      color: "text-rose-600",
      Icon: Hourglass,
      tint: "bg-rose-50 text-rose-600",
      bar: "bg-rose-500",
    },
  ];
  return (
    <div className="grid grid-cols-2 lg:grid-cols-6 gap-4">
      {cards.map((c) => (
        <Card key={c.label} className="relative overflow-hidden bg-white border-slate-200 rounded-2xl shadow-sm py-0 gap-0">
          <div className={`h-1 w-full ${c.bar}`} />
          <CardContent className="p-4">
            <div className="flex items-center justify-between mb-3">
              <p className="text-xs font-medium text-slate-500 leading-tight">{c.label}</p>
              <span className={`w-8 h-8 rounded-lg flex items-center justify-center shrink-0 ${c.tint}`}>
                <c.Icon className="w-4 h-4" />
              </span>
            </div>
            <p className={`text-3xl font-bold tracking-tight ${c.color}`}>{c.value}</p>
            {c.sub && <p className="text-[11px] text-slate-400 mt-1 leading-snug">{c.sub}</p>}
          </CardContent>
        </Card>
      ))}
    </div>
  );
}
