import React, { Suspense, lazy, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { Download } from "lucide-react";
import { useAnalysis } from "@/context/AnalysisContext";
import { Button } from "@/components/ui/button";
import { StatCards } from "@/components/dashboard/StatCards";
import { FindingsByTypeChart, VerdictDonut } from "@/components/dashboard/Charts";
import { FindingsTab } from "@/components/dashboard/FindingsTab";
import { Bottlenecks } from "@/components/dashboard/Bottlenecks";
import { Improvements } from "@/components/dashboard/Improvements";
import { VerdictLegend } from "@/components/dashboard/VerdictLegend";
import { allFindings, findingsByKind, findingsToCsv, potentialImprovement, routeComparison, topBottlenecks, verdictCounts } from "@/lib/dashboardData";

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
  const bottlenecks = useMemo(() => topBottlenecks(result), [result]);
  const improvement = useMemo(() => potentialImprovement(result), [result]);
  const routes = useMemo(() => routeComparison(result), [result]);

  const downloadReport = () => {
    const blob = new Blob([findingsToCsv(findings)], { type: "text/csv;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `${(run.fileName || "report").replace(/\.xlsx$/i, "")}-findings.csv`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  };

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
    <div className="w-full">
      <div className="fl-dhead bg-gradient-to-r from-slate-950 via-indigo-950 to-blue-900 text-white">
        <div className="max-w-6xl mx-auto px-6 py-7 flex flex-col sm:flex-row sm:items-end justify-between gap-3">
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-blue-200">Process review</p>
            <h1 className="text-2xl font-bold tracking-tight">Dashboard</h1>
            <p className="text-xs text-blue-200/80 mt-1">
              {run.fileName} · Run {result.runId?.slice(0, 12)}
            </p>
          </div>
          <div className="flex items-center gap-2">
            <Button onClick={downloadReport} variant="outline" size="sm" className="bg-white/10 border-white/25 text-white hover:bg-white/20 hover:text-white gap-1.5">
              <Download className="w-3.5 h-3.5" /> Download report
            </Button>
            <Button asChild variant="outline" size="sm" className="bg-white/10 border-white/25 text-white hover:bg-white/20 hover:text-white">
              <Link to="/discover">Back to Discover</Link>
            </Button>
          </div>
        </div>
      </div>

      <div className="max-w-6xl mx-auto px-6 py-6 space-y-6">
      <StatCards result={result} findingsCount={findings.length} />

      <div className="inline-flex gap-1 p-1 rounded-xl bg-slate-100">
        {TABS.map((t) => (
          <button
            key={t}
            type="button"
            onClick={() => setTab(t)}
            className={`px-4 py-1.5 text-sm font-medium rounded-lg transition-colors ${
              tab === t ? "bg-white text-blue-800 shadow-sm" : "text-slate-500 hover:text-slate-800"
            }`}
          >
            {t}
          </button>
        ))}
      </div>

      {tab === "Overview" && (
        <div className="space-y-4">
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            <FindingsByTypeChart groups={groups} />
            <VerdictDonut counts={counts} />
          </div>
          <Bottlenecks items={bottlenecks} />
          <Improvements improvement={improvement} routes={routes} />
          <VerdictLegend />
        </div>
      )}
      {tab === "Findings" && (
        <div className="space-y-4">
          <VerdictLegend />
          <FindingsTab groups={groups} result={result} />
        </div>
      )}
      {tab === "Process map" && (
        <MapBoundary>
          <Suspense fallback={<p className="text-sm text-slate-500 animate-pulse">Loading process map...</p>}>
            <ProcessMap result={result} />
          </Suspense>
        </MapBoundary>
      )}
      </div>
    </div>
  );
}
