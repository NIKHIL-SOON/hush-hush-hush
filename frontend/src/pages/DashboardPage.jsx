import React from "react";
import { Badge } from "@/components/ui/badge";

export function DashboardPage() {
  return (
    <div className="flex flex-col items-center justify-center min-h-[80vh] px-4 text-center">
      <Badge variant="secondary" className="mb-4 text-xs font-medium text-slate-600 bg-neutral-100 border border-neutral-200">
        Coming soon
      </Badge>
      <h1 className="text-3xl font-semibold text-slate-900 tracking-tight mb-2">
        Dashboard
      </h1>
      <p className="text-sm text-slate-500 max-w-md">
        Process performance and operational insights will live here.
      </p>
    </div>
  );
}
