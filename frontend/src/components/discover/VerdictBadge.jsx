import React from "react";
import { Badge } from "@/components/ui/badge";
import { cn } from "@/lib/utils";

const VERDICT_STYLES = {
  CONFORMS: "bg-emerald-50 text-emerald-700 border-emerald-200 hover:bg-emerald-50",
  DEVIATION: "bg-rose-50 text-rose-700 border-rose-200 hover:bg-rose-50",
  INVESTIGATE: "bg-amber-50 text-amber-700 border-amber-200 hover:bg-amber-50",
  UNKNOWN: "bg-slate-100 text-slate-700 border-slate-200 hover:bg-slate-100",
  INCOMPLETE: "bg-slate-100 text-slate-700 border-slate-200 hover:bg-slate-100",
  INFO: "bg-blue-50 text-blue-700 border-blue-200 hover:bg-blue-50",
};

export function VerdictBadge({ verdict, className }) {
  const normalizedVerdict = verdict?.toUpperCase() || "UNKNOWN";
  const style = VERDICT_STYLES[normalizedVerdict] || VERDICT_STYLES.UNKNOWN;

  return (
    <Badge
      variant="outline"
      className={cn("px-2 py-0.5 text-xs font-semibold rounded-md border", style, className)}
    >
      {normalizedVerdict}
    </Badge>
  );
}
