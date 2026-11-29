import React from "react";
import { Card, CardContent } from "@/components/ui/card";
import { formatMinutes } from "@/lib/dashboardData";

export function Improvements({ improvement, routes }) {
  if (!improvement && !routes) return null;
  return (
    <Card className="bg-white border-slate-200 rounded-2xl shadow-sm">
      <CardContent className="p-5 space-y-4">
        <p className="text-sm font-semibold text-slate-900 flex items-center gap-2">
          <span className="w-1.5 h-4 rounded-full bg-emerald-500" />
          Potential improvements (estimates)
        </p>
        {improvement && (
          <div>
            <p className="text-sm text-slate-800">
              <span className="font-medium">
                {improvement.from} <span className="text-slate-400">to</span> {improvement.to}
              </span>
              : if this handoff took the typical {formatMinutes(improvement.target)} instead of the current average{" "}
              {formatMinutes(improvement.avg)}, each of the {improvement.count} affected cases would finish about{" "}
              <span className="font-semibold text-emerald-700">{formatMinutes(improvement.savePerCase)}</span> sooner
              {improvement.pctOfElapsed ? ` (about ${improvement.pctOfElapsed}% of the median case time)` : ""}, roughly{" "}
              {Math.round(improvement.totalMinutes / 60)} case-hours in total.
            </p>
          </div>
        )}
        {routes && (
          <div>
            <p className="text-sm text-slate-800">
              <span className="font-medium">Approved alternative route:</span> {routes.altCount} completed cases used an
              authorised alternative and conform. Their median time is{" "}
              <span className="font-semibold text-emerald-700">{formatMinutes(routes.altMedian)}</span> versus{" "}
              {formatMinutes(routes.stdMedian)} for {routes.stdCount} conforming standard-route cases.
              {routes.altMedian < routes.stdMedian
                ? " Using the approved route more often is worth testing."
                : " It is not faster in this log."}
            </p>
          </div>
        )}
        <p className="text-xs text-slate-500">
          Estimates from this event log only. They assume the wait can be shortened without changing the work, and they
          do not prove a cause. Cases differ, so treat the numbers as a guide for where to look first.
        </p>
      </CardContent>
    </Card>
  );
}
