import React from "react";
import { Card, CardContent } from "@/components/ui/card";
import { formatMinutes } from "@/lib/dashboardData";

export function Bottlenecks({ items }) {
  const max = Math.max(1, ...items.map((i) => i.avg));
  return (
    <Card className="bg-white border-slate-200 rounded-2xl shadow-sm">
      <CardContent className="p-5">
        <p className="text-sm font-semibold text-slate-900 mb-1 flex items-center gap-2">
          <span className="w-1.5 h-4 rounded-full bg-rose-500" />
          Top bottlenecks
        </p>
        <p className="text-xs text-slate-500 mb-4">Slowest handoffs by average wait (transitions seen in at least 5 cases).</p>
        {items.length === 0 ? (
          <p className="text-sm text-slate-500">No handoffs to rank.</p>
        ) : (
          <ol className="space-y-3">
            {items.map((b, i) => (
              <li key={`${b.from}-${b.to}`} className="flex items-center gap-4">
                <span className="w-7 h-7 rounded-full bg-rose-50 text-rose-600 text-sm font-bold flex items-center justify-center shrink-0">
                  {i + 1}
                </span>
                <div className="flex-1 min-w-0">
                  <div className="flex items-baseline justify-between gap-3">
                    <p className="text-sm font-medium text-slate-800 truncate">
                      {b.from} <span className="text-slate-400">to</span> {b.to}
                    </p>
                    <p className="text-sm font-semibold text-rose-600 shrink-0">avg {formatMinutes(b.avg)}</p>
                  </div>
                  <div className="mt-1.5 h-1.5 rounded-full bg-slate-100 overflow-hidden">
                    <div className="h-full rounded-full bg-rose-500" style={{ width: `${(b.avg / max) * 100}%` }} />
                  </div>
                  <p className="text-xs text-slate-500 mt-1">{b.count} cases</p>
                </div>
              </li>
            ))}
          </ol>
        )}
      </CardContent>
    </Card>
  );
}
