import React, { useEffect, useRef, useState } from "react";
import {
  Activity,
  FileSpreadsheet,
  AlertCircle,
  ChevronDown,
  ChevronUp,
  UploadCloud,
  Info,
} from "lucide-react";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { formatFileSize } from "@/lib/formatters";
import { AutoReview } from "./AutoReview";
import { SummaryCards } from "@/components/discover/SummaryCards";
import { FindingsList } from "@/components/discover/FindingsList";
import { CasesTable } from "@/components/discover/CasesTable";

export function ChatThread({
  messages = [],
  onFileDrop,
  onFilePickerOpen,
  onRetry,
  onExplain,
  explanations = {},
}) {
  const messagesEndRef = useRef(null);
  const [expandedDetails, setExpandedDetails] = useState(new Set());
  const [isDragOver, setIsDragOver] = useState(false);

  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages]);

  const toggleDetails = (msgId) => {
    setExpandedDetails((prev) => {
      const next = new Set(prev);
      if (next.has(msgId)) {
        next.delete(msgId);
      } else {
        next.add(msgId);
      }
      return next;
    });
  };

  const handleDragOver = (e) => {
    e.preventDefault();
    setIsDragOver(true);
  };

  const handleDragLeave = (e) => {
    e.preventDefault();
    setIsDragOver(false);
  };

  const handleDrop = (e) => {
    e.preventDefault();
    setIsDragOver(false);
    if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
      onFileDrop(e.dataTransfer.files[0]);
    }
  };

  return (
    <div
      onDragOver={handleDragOver}
      onDragLeave={handleDragLeave}
      onDrop={handleDrop}
      className="flex-1 overflow-y-auto px-4 py-6 space-y-6 max-w-4xl mx-auto w-full"
    >
      {messages.map((msg) => {
        // 1. User attached file message
        if (msg.kind === "user-file") {
          return (
            <div key={msg.id} className="flex justify-end">
              <div className="flex items-center gap-3 px-4 py-3 rounded-2xl rounded-tr-sm bg-blue-600 text-white max-w-md shadow-xs">
                <div className="w-8 h-8 rounded-lg bg-white/20 flex items-center justify-center shrink-0">
                  <FileSpreadsheet className="w-4 h-4 text-white" />
                </div>
                <div className="min-w-0">
                  <p className="text-sm font-medium truncate">{msg.file.name}</p>
                  <p className="text-xs text-blue-100">
                    {formatFileSize(msg.file.size)}
                  </p>
                </div>
              </div>
            </div>
          );
        }

        // 2. User text question message
        if (msg.kind === "user-text") {
          return (
            <div key={msg.id} className="flex justify-end">
              <div className="px-4 py-3 rounded-2xl rounded-tr-sm bg-blue-600 text-white max-w-lg shadow-xs text-sm leading-relaxed">
                <p className="whitespace-pre-wrap">{msg.text}</p>
              </div>
            </div>
          );
        }

        // 3. Assistant Typing / Loading state
        if (msg.kind === "assistant-typing") {
          return (
            <div key={msg.id} className="flex items-start gap-3">
              <div className="w-8 h-8 rounded-lg bg-blue-600 text-white flex items-center justify-center shrink-0 mt-0.5">
                <Activity className="w-4 h-4" />
              </div>
              <div className="flex-1 space-y-3 bg-white p-5 rounded-2xl rounded-tl-sm border border-neutral-200 shadow-xs max-w-2xl">
                <p className="text-sm text-slate-700 font-medium animate-pulse">
                  {msg.label || `Analysing ${msg.file?.name || "workbook"}...`}
                </p>
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 pt-1">
                  <Skeleton className="h-16 w-full rounded-lg bg-neutral-100" />
                  <Skeleton className="h-16 w-full rounded-lg bg-neutral-100" />
                  <Skeleton className="h-16 w-full rounded-lg bg-neutral-100" />
                  <Skeleton className="h-16 w-full rounded-lg bg-neutral-100" />
                </div>
                <Skeleton className="h-28 w-full rounded-lg bg-neutral-100" />
              </div>
            </div>
          );
        }

        // 4. Assistant Info notice
        if (msg.kind === "assistant-info") {
          return (
            <div key={msg.id} className="flex items-start gap-3">
              <div className="w-8 h-8 rounded-lg bg-slate-700 text-white flex items-center justify-center shrink-0 mt-0.5">
                <Info className="w-4 h-4" />
              </div>
              <div className="flex-1 bg-white p-4 rounded-2xl rounded-tl-sm border border-neutral-200 shadow-xs max-w-xl space-y-1">
                {msg.code && (
                  <p className="text-xs font-semibold text-slate-500 uppercase tracking-wider">
                    {msg.code}
                  </p>
                )}
                <p className="text-sm text-slate-700 leading-relaxed">{msg.message}</p>
              </div>
            </div>
          );
        }

        // 5. Assistant Question Answer
        if (msg.kind === "assistant-answer") {
          return (
            <div key={msg.id} className="flex items-start gap-3">
              <div className="w-8 h-8 rounded-lg bg-blue-600 text-white flex items-center justify-center shrink-0 mt-0.5">
                <Activity className="w-4 h-4" />
              </div>
              <div className="flex-1 bg-white p-5 rounded-2xl rounded-tl-sm border border-neutral-200 shadow-xs max-w-2xl space-y-3">
                <div className="border-b border-neutral-100 pb-2">
                  <p className="text-xs font-semibold text-slate-500 uppercase tracking-wider">
                    Answer
                  </p>
                </div>
                {msg.answerText ? (
                  <p className="text-sm text-slate-800 leading-relaxed whitespace-pre-wrap">
                    {msg.answerText}
                  </p>
                ) : (
                  <pre className="text-xs font-mono bg-neutral-50 p-3 rounded-md border border-neutral-200 overflow-x-auto text-slate-700">
                    {JSON.stringify(msg.rawResponse, null, 2)}
                  </pre>
                )}
                {msg.label && <p className="text-xs text-slate-500 border-t border-neutral-100 pt-2">{msg.label}</p>}
              </div>
            </div>
          );
        }

        // 6. Assistant Error state
        if (msg.kind === "assistant-error") {
          return (
            <div key={msg.id} className="flex items-start gap-3">
              <div className="w-8 h-8 rounded-lg bg-rose-600 text-white flex items-center justify-center shrink-0 mt-0.5">
                <AlertCircle className="w-4 h-4" />
              </div>
              <div className="flex-1 bg-white p-5 rounded-2xl rounded-tl-sm border border-rose-200 shadow-xs max-w-xl space-y-3">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <p className="text-xs font-semibold text-rose-800 uppercase tracking-wider mb-0.5">
                      {msg.error.code || "ANALYSIS_ERROR"}
                    </p>
                    <p className="text-sm text-slate-700">{msg.error.message}</p>
                  </div>
                  {onRetry && msg.file && (
                    <Button
                      variant="outline"
                      size="sm"
                      onClick={() => onRetry(msg.file)}
                      className="border-neutral-200 text-slate-700 hover:bg-neutral-100 shrink-0 text-xs font-medium"
                    >
                      Try again
                    </Button>
                  )}
                </div>
              </div>
            </div>
          );
        }

        // 7. Assistant Review state
        if (msg.kind === "assistant-review") {
          const isDetailsOpen = expandedDetails.has(msg.id);
          const result = msg.result;

          // Merge top-level findings with conformance findings
          const mergedFindings = [
            ...(result.findings || []),
            ...(result.conformance?.findings || []),
          ];

          return (
            <div key={msg.id} className="flex items-start gap-3">
              <div className="w-8 h-8 rounded-lg bg-blue-600 text-white flex items-center justify-center shrink-0 mt-0.5">
                <Activity className="w-4 h-4" />
              </div>

              <div className="flex-1 bg-white p-6 rounded-2xl rounded-tl-sm border border-neutral-200 shadow-xs space-y-6">
                {/* Header row */}
                <div className="flex flex-col sm:flex-row sm:items-baseline justify-between gap-2 border-b border-neutral-100 pb-3">
                  <div>
                    <h2 className="text-lg font-bold text-slate-900 tracking-tight">
                      Automatic Process Review
                    </h2>
                    <p className="text-xs text-slate-400">
                      Reconstructed from {result.sourceName}
                    </p>
                  </div>
                  {result.runId && (
                    <span className="text-xs font-mono text-slate-400">
                      Run: {result.runId.slice(0, 12)}
                    </span>
                  )}
                </div>

                {/* Auto Review Component */}
                <AutoReview review={msg.review} />

                {/* Collapsible Detailed Results Accordion */}
                <div className="border-t border-neutral-200/80 pt-4 space-y-4">
                  <div className="flex items-center justify-between">
                    <Button
                      variant="outline"
                      size="sm"
                      onClick={() => toggleDetails(msg.id)}
                      className="text-xs font-medium text-slate-700 hover:bg-neutral-50 gap-1.5 border-neutral-200"
                    >
                      {isDetailsOpen ? (
                        <>
                          <span>Hide full analysis details</span>
                          <ChevronUp className="w-3.5 h-3.5 text-slate-500" />
                        </>
                      ) : (
                        <>
                          <span>View full analysis details (Summary, Findings, Cases)</span>
                          <ChevronDown className="w-3.5 h-3.5 text-slate-500" />
                        </>
                      )}
                    </Button>
                  </div>

                  {isDetailsOpen && (
                    <div className="space-y-6 pt-2 animate-in fade-in duration-200">
                      {/* Summary Cards */}
                      <SummaryCards
                        summary={result.summary}
                        findingsCount={mergedFindings.length}
                      />

                      {/* Findings List with Explain button & explanations support, keyed by runId */}
                      <FindingsList
                        findings={mergedFindings}
                        onExplain={(finding) => onExplain(finding, result)}
                        explanations={explanations}
                        initialExplanations={result.explanations || {}}
                        runId={result.runId}
                      />

                      {/* Cases Table with Conformance column */}
                      <CasesTable cases={result.cases || []} />
                    </div>
                  )}
                </div>
              </div>
            </div>
          );
        }

        // 8. Welcome empty state
        if (msg.kind === "assistant-welcome") {
          return (
            <div key={msg.id} className="space-y-6">
              <div className="flex items-start gap-3">
                <div className="w-8 h-8 rounded-lg bg-blue-600 text-white flex items-center justify-center shrink-0 mt-0.5">
                  <Activity className="w-4 h-4" />
                </div>
                <div className="bg-white p-4 rounded-2xl rounded-tl-sm border border-neutral-200 shadow-xs max-w-xl text-sm text-slate-800">
                  <p>
                    Upload an operational workbook and I will review how work actually happens.
                  </p>
                </div>
              </div>

              {/* Dashed Drag-and-Drop Zone */}
              <div
                onClick={onFilePickerOpen}
                className={`cursor-pointer border-2 border-dashed rounded-xl p-8 transition-colors flex flex-col items-center justify-center bg-white ${
                  isDragOver
                    ? "border-blue-500 bg-blue-50/50"
                    : "border-neutral-200 hover:border-neutral-300 hover:bg-neutral-50/50"
                }`}
              >
                <div className="w-10 h-10 rounded-full bg-blue-50 text-blue-600 flex items-center justify-center mb-2">
                  <UploadCloud className="w-5 h-5" />
                </div>
                <p className="text-sm font-medium text-slate-800 mb-0.5">
                  Drag and drop your Excel workbook here, or click to browse
                </p>
                <p className="text-xs text-slate-400">
                  Accepts .xlsx files up to 10 MB
                </p>
              </div>
            </div>
          );
        }

        return null;
      })}

      <div ref={messagesEndRef} />
    </div>
  );
}
