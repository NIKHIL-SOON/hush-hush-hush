import React, { useState } from "react";
import { UploadCard } from "@/components/discover/UploadCard";
import { SummaryCards } from "@/components/discover/SummaryCards";
import { FindingsList } from "@/components/discover/FindingsList";
import { CasesTable } from "@/components/discover/CasesTable";
import { analyzeWorkbook } from "@/api/analysis";

export function DiscoverPage() {
  const [file, setFile] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);
  const [result, setResult] = useState(null);

  const handleFileSelect = (selectedFile) => {
    setFile(selectedFile);
    setError(null);
    setResult(null);
  };

  const handleFileRemove = () => {
    setFile(null);
    setError(null);
    setResult(null);
  };

  const handleErrorDismiss = () => {
    setError(null);
  };

  const handleAnalyze = async () => {
    if (!file) return;

    setLoading(true);
    setError(null);

    try {
      const data = await analyzeWorkbook(file);
      setResult(data);
    } catch (err) {
      setError({
        code: err.code || "REQUEST_FAILED",
        message: err.message || "Failed to analyze workbook.",
      });
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="p-8 max-w-7xl mx-auto space-y-8">
      {/* Upload Zone & Status Card */}
      <section>
        <UploadCard
          file={file}
          onFileSelect={handleFileSelect}
          onFileRemove={handleFileRemove}
          onAnalyze={handleAnalyze}
          loading={loading}
          error={error}
          onErrorDismiss={handleErrorDismiss}
        />
      </section>

      {/* Phase 5: Success Results */}
      {result && !loading && (
        <section className="space-y-6 pt-4 border-t border-neutral-200">
          {/* a. Header row: sourceName, plus first 12 characters of runId in muted text */}
          <div className="flex flex-col sm:flex-row sm:items-baseline justify-between gap-2 pb-2">
            <h2 className="text-xl font-bold text-slate-900 tracking-tight">
              {result.sourceName || "Workbook Analysis"}
            </h2>
            {result.runId && (
              <p className="text-xs font-mono text-slate-400">
                Run ID: {result.runId.slice(0, 12)}
              </p>
            )}
          </div>

          {/* b. Summary cards: Total cases, Completed, Open, Findings */}
          <SummaryCards
            summary={result.summary}
            findingsCount={result.findings?.length ?? 0}
          />

          {/* c. Findings section */}
          <FindingsList findings={result.findings} />

          {/* d. Cases table */}
          <CasesTable cases={result.cases} />
        </section>
      )}
    </div>
  );
}
