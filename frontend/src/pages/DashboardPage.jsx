import React, { Suspense, lazy, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { useAnalysis } from "@/context/AnalysisContext";
import { Button } from "@/components/ui/button";
import { StatCards } from "@/components/dashboard/StatCards";
import { FindingsByTypeChart, VerdictDonut } from "@/components/dashboard/Charts";
import { FindingsTab } from "@/components/dashboard/FindingsTab";
import { allFindings, findingsByKind, verdictCounts } from "@/lib/dashboardData";

const ProcessMap = lazy(() => import("@/components/dashboard/ProcessMap"));

const TABS = ["Overview", "Findings", "Process map"];

class MapBoundary extends React.Component {
  state = { failed: false };
  static getDerivedStateFromError() {
    return { failed: true };
  }
  render() {
    if (this.state.failed) {
      return (
        <div className="space-y-2">
          <p className="text-sm text-rose-700">The process map could not be drawn.</p>
          <Button variant="outline" size="sm" onClick={() => this.setState({ failed: false })}>
            Retry
          </Button>
        </div>
      );
    }
    return this.props.children;
  }
}

export function DashboardPage() {
  const { run } = useAnalysis();
  const [tab, setTab] = useState("Overview");
  const result = run?.result;

  const findings = useMemo(() => allFindings(result), [result]);
  const groups = useMemo(() => findingsByKind(findings), [findings]);
  const counts = useMemo(() => verdictCounts(result), [result]);

  if (!result) {
    return (
      <div className="flex flex-col items-center justify-center min-h-[80vh] px-4 text-center">
        <h1 className="text-2xl font-semibold text-slate-900 tracking-tight mb-2">No analysis yet</h1>
        <p className="text-sm text-slate-500 max-w-md mb-4">Upload a workbook on the Discover page and the results will show up here.</p>
        <Button asChild>
          <Link to="/discover">Go to Discover</Link>
        </Button>
      </div>
    );
  }

  return (
    <div className="max-w-6xl mx-auto w-full px-6 py-8 space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-2">
        <div>
          <h1 className="text-2xl font-semibold text-slate-900 tracking-tight">Dashboard</h1>
          <p className="text-xs text-slate-400">
            {run.fileName} · Run {result.runId?.slice(0, 12)}
          </p>
        </div>
        <Button asChild variant="outline" size="sm">
          <Link to="/discover">Back to Discover</Link>
        </Button>
      </div>

      <StatCards result={result} findingsCount={findings.length} />

      <div className="flex gap-1 border-b border-neutral-200">
        {TABS.map((t) => (
          <button
            key={t}
            type="button"
            onClick={() => setTab(t)}
            className={`px-4 py-2 text-sm font-medium -mb-px border-b-2 ${
              tab === t ? "border-blue-600 text-blue-700" : "border-transparent text-slate-500 hover:text-slate-800"
            }`}
          >
            {t}
          </button>
        ))}
      </div>

      {tab === "Overview" && (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
          <FindingsByTypeChart groups={groups} />
          <VerdictDonut counts={counts} />
        </div>
      )}
      {tab === "Findings" && <FindingsTab groups={groups} result={result} />}
      {tab === "Process map" && (
        <MapBoundary>
          <Suspense fallback={<p className="text-sm text-slate-500 animate-pulse">Loading process map...</p>}>
            <ProcessMap result={result} />
          </Suspense>
        </MapBoundary>
      )}
    </div>
  );
}
