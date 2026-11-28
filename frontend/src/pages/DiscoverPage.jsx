import React, { useRef, useState } from "react";
import { ChatThread } from "@/components/chat/ChatThread";
import { ChatComposer } from "@/components/chat/ChatComposer";
import { analyzeWorkbook } from "@/api/analysis";
import { explainFinding } from "@/api/explain";
import { buildAutoReview } from "@/lib/review";

export function DiscoverPage() {
  const [messages, setMessages] = useState([
    {
      id: "welcome",
      kind: "assistant-welcome",
    },
  ]);
  const [file, setFile] = useState(null);
  const [loading, setLoading] = useState(false);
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
    const fileName = droppedFile.name.toLowerCase();
    if (!fileName.endsWith(".xlsx")) {
      return;
    }
    if (droppedFile.size > 10 * 1024 * 1024) {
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
    if (!targetFile || loading) return;

    setLoading(true);

    const userMsgId = `user-${Date.now()}`;
    const typingMsgId = `typing-${Date.now()}`;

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
    } finally {
      setLoading(false);
    }
  };

  const handleRetry = (retryFile) => {
    if (retryFile) {
      handleAnalyze(retryFile);
    }
  };

  const handleExplain = async (finding, result) => {
    if (!finding?.findingId || !result?.runId) return;

    const findingId = finding.findingId;

    // Cache per findingId so repeated clicks do not re-call the API
    if (
      explanations[findingId]?.loading ||
      explanations[findingId]?.status ||
      explanations[findingId]?.error
    ) {
      return;
    }

    setExplanations((prev) => ({
      ...prev,
      [findingId]: {
        loading: true,
      },
    }));

    try {
      const response = await explainFinding({
        runId: result.runId,
        findingId,
        sourceName: result.sourceName,
        allowAi: true,
      });

      setExplanations((prev) => ({
        ...prev,
        [findingId]: {
          loading: false,
          status: response.status,
          reason: response.reason,
          explanation: response.explanation,
          deterministicExplanation:
            response.deterministicExplanation ||
            result.explanations?.[findingId] ||
            null,
        },
      }));
    } catch (err) {
      setExplanations((prev) => ({
        ...prev,
        [findingId]: {
          loading: false,
          error: {
            code: err.code || "EXPLAIN_FAILED",
            message: err.message || "Failed to retrieve explanation.",
          },
          deterministicExplanation: result.explanations?.[findingId] || null,
        },
      }));
    }
  };

  return (
    <div className="flex flex-col h-screen max-h-screen">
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
          onSend={() => handleAnalyze(file)}
          loading={loading}
        />
      </div>
    </div>
  );
}
