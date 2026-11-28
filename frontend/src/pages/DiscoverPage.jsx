import React, { useRef, useState } from "react";
import { ChatThread } from "@/components/chat/ChatThread";
import { ChatComposer } from "@/components/chat/ChatComposer";
import { analyzeWorkbook } from "@/api/analysis";
import { explainFinding } from "@/api/explain";
import { askQuestion } from "@/api/query";
import { buildAutoReview } from "@/lib/review";
import { validateWorkbookFile } from "@/lib/fileValidation";
import { useAnalysis } from "@/context/AnalysisContext";
import { Button } from "@/components/ui/button";
import { Plus } from "lucide-react";

const WELCOME = [{ id: "welcome", kind: "assistant-welcome" }];

function restoredMessages(run) {
  if (!run?.result) return WELCOME;
  return [
    {
      id: "restored-review",
      kind: "assistant-review",
      result: run.result,
      review: buildAutoReview(run.result),
    },
  ];
}

export function DiscoverPage() {
  const { run, setRun, clearRun } = useAnalysis();
  const [messages, setMessages] = useState(() => restoredMessages(run));
  const [file, setFile] = useState(null);
  const [loading, setLoading] = useState(false);
  const lastRun = run?.result
    ? { runId: run.result.runId, sourceName: run.result.sourceName }
    : null;
  const [explanations, setExplanations] = useState({});

  const hiddenInputRef = useRef(null);

  const handleFileSelect = (selectedFile) => {
    setFile(selectedFile);
  };

  const handleFileRemove = () => {
    setFile(null);
  };

  const handleFileDrop = (droppedFile) => {
    if (!droppedFile) return;

    const validationError = validateWorkbookFile(droppedFile);
    if (validationError) {
      setMessages((prev) => [
        ...prev,
        {
          id: `invalid-file-${Date.now()}`,
          kind: "assistant-error",
          error: {
            code: "INVALID_FILE",
            message: validationError,
          },
        },
      ]);
      return;
    }

    setFile(droppedFile);
  };

  const handleOpenGlobalFilePicker = () => {
    if (hiddenInputRef.current) {
      hiddenInputRef.current.value = "";
      hiddenInputRef.current.click();
    }
  };

  const handleAnalyze = async (fileToAnalyze) => {
    const targetFile = fileToAnalyze || file;
    if (!targetFile || loading) return null;

    setLoading(true);

    const userMsgId = `user-file-${Date.now()}`;
    const typingMsgId = `typing-analyze-${Date.now()}`;

    // Append user file message and typing indicator
    setMessages((prev) => [
      ...prev,
      {
        id: userMsgId,
        kind: "user-file",
        file: targetFile,
      },
      {
        id: typingMsgId,
        kind: "assistant-typing",
        file: targetFile,
      },
    ]);

    // Clear composer attached file
    setFile(null);

    try {
      const data = await analyzeWorkbook(targetFile);
      const review = buildAutoReview(data);

      const runInfo = {
        runId: data.runId,
        sourceName: data.sourceName,
      };
      setRun(data, targetFile.name);

      setMessages((prev) =>
        prev.map((msg) =>
          msg.id === typingMsgId
            ? {
                id: `review-${Date.now()}`,
                kind: "assistant-review",
                result: data,
                review,
                file: targetFile,
              }
            : msg
        )
      );
      return runInfo;
    } catch (err) {
      setMessages((prev) =>
        prev.map((msg) =>
          msg.id === typingMsgId
            ? {
                id: `error-${Date.now()}`,
                kind: "assistant-error",
                error: {
                  code: err.code || "REQUEST_FAILED",
                  message: err.message || "Failed to analyze workbook.",
                },
                file: targetFile,
              }
            : msg
        )
      );
      return null;
    } finally {
      setLoading(false);
    }
  };

  const handleAsk = async (question, overrideRun) => {
    if (!question || !question.trim()) return;

    const activeRun = overrideRun || lastRun;

    if (!activeRun) {
      setMessages((prev) => [
        ...prev,
        {
          id: `user-text-${Date.now()}`,
          kind: "user-text",
          text: question,
        },
        {
          id: `info-${Date.now()}`,
          kind: "assistant-info",
          message: "Attach a workbook first so I have something to look into.",
        },
      ]);
      return;
    }

    const userMsgId = `user-text-${Date.now()}`;
    const typingMsgId = `typing-ask-${Date.now()}`;

    setMessages((prev) => [
      ...prev,
      {
        id: userMsgId,
        kind: "user-text",
        text: question,
      },
      {
        id: typingMsgId,
        kind: "assistant-typing",
        label: "Thinking about your question...",
      },
    ]);

    try {
      const response = await askQuestion({
        runId: activeRun.runId,
        sourceName: activeRun.sourceName,
        question,
      });

      const answerText =
        (typeof response?.answer === "string" && response.answer.trim()) ||
        (typeof response?.summary === "string" && response.summary.trim()) ||
        (typeof response?.text === "string" && response.text.trim()) ||
        "";

      setMessages((prev) =>
        prev.map((msg) =>
          msg.id === typingMsgId
            ? {
                id: `answer-${Date.now()}`,
                kind: "assistant-answer",
                answerText,
                rawResponse: response,
              }
            : msg
        )
      );
    } catch (err) {
      const isNotConnected =
        err?.status === 404 ||
        err?.status === 405 ||
        err?.code === "HTTP_404" ||
        err?.code === "HTTP_405" ||
        err?.name === "TypeError" ||
        !err?.code;

      const errorMessage = isNotConnected
        ? "The question service isn't connected yet. Your question stays here and will work as soon as the backend wires it up."
        : `${err?.code ? `${err.code}: ` : ""}${err?.message || "An error occurred."}`;

      setMessages((prev) =>
        prev.map((msg) =>
          msg.id === typingMsgId
            ? {
                id: `info-${Date.now()}`,
                kind: "assistant-info",
                message: errorMessage,
              }
            : msg
        )
      );
    }
  };

  const handleComposerSend = async ({ file: targetFile, text: questionText }) => {
    if (targetFile && questionText) {
      const newRun = await handleAnalyze(targetFile);
      if (newRun) {
        await handleAsk(questionText, newRun);
      }
    } else if (targetFile) {
      await handleAnalyze(targetFile);
    } else if (questionText) {
      await handleAsk(questionText);
    }
  };

  const handleRetry = (retryFile) => {
    if (retryFile) {
      handleAnalyze(retryFile);
    }
  };

  const handleExplain = async (finding, result) => {
    if (!finding?.findingId || !result?.runId) return;

    const cacheKey = `${result.runId}:${finding.findingId}`;

    // Cache per runId:findingId so repeated clicks do not re-call the API
    if (
      explanations[cacheKey]?.loading ||
      explanations[cacheKey]?.status ||
      explanations[cacheKey]?.error
    ) {
      return;
    }

    setExplanations((prev) => ({
      ...prev,
      [cacheKey]: {
        loading: true,
      },
    }));

    try {
      const response = await explainFinding({
        runId: result.runId,
        findingId: finding.findingId,
        sourceName: result.sourceName,
        allowAi: true,
      });

      setExplanations((prev) => ({
        ...prev,
        [cacheKey]: {
          loading: false,
          status: response.status,
          reason: response.reason,
          explanation: response.explanation,
          deterministicExplanation:
            response.deterministicExplanation ||
            result.explanations?.[finding.findingId] ||
            null,
        },
      }));
    } catch (err) {
      setExplanations((prev) => ({
        ...prev,
        [cacheKey]: {
          loading: false,
          error: {
            code: err.code || "EXPLAIN_FAILED",
            message: err.message || "Failed to retrieve explanation.",
          },
          deterministicExplanation: result.explanations?.[finding.findingId] || null,
        },
      }));
    }
  };

  const handleNewAnalysis = () => {
    clearRun();
    setMessages(WELCOME);
    setFile(null);
    setExplanations({});
  };

  return (
    <div className="flex flex-col h-screen max-h-screen">
      {run?.result && (
        <div className="shrink-0 flex items-center justify-between gap-3 px-4 py-2 border-b border-neutral-200 bg-white">
          <p className="text-xs text-slate-500 truncate">Current analysis: {run.fileName}</p>
          <Button variant="outline" size="sm" onClick={handleNewAnalysis} disabled={loading} className="gap-1.5 text-xs">
            <Plus className="w-3.5 h-3.5" /> New analysis
          </Button>
        </div>
      )}
      {/* Hidden global input for drag-and-drop / welcome clicks */}
      <input
        ref={hiddenInputRef}
        type="file"
        accept=".xlsx"
        onChange={(e) => {
          if (e.target.files && e.target.files.length > 0) {
            handleFileDrop(e.target.files[0]);
          }
        }}
        className="hidden"
      />

      {/* Main chat messages container */}
      <ChatThread
        messages={messages}
        onFileDrop={handleFileDrop}
        onFilePickerOpen={handleOpenGlobalFilePicker}
        onRetry={handleRetry}
        onExplain={handleExplain}
        explanations={explanations}
      />

      {/* Composer pinned at the bottom */}
      <div className="shrink-0 bg-neutral-50/80 backdrop-blur-xs border-t border-neutral-200/50 pt-2">
        <ChatComposer
          file={file}
          onFileSelect={handleFileSelect}
          onFileRemove={handleFileRemove}
          onSend={handleComposerSend}
          loading={loading}
        />
      </div>
    </div>
  );
}
