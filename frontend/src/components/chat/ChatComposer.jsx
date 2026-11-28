import React, { useRef, useState } from "react";
import { Paperclip, Send, X, FileSpreadsheet, AlertCircle } from "lucide-react";
import { Button } from "@/components/ui/button";
import { formatFileSize } from "@/lib/formatters";
import { validateWorkbookFile } from "@/lib/fileValidation";

export function ChatComposer({
  file,
  onFileSelect,
  onFileRemove,
  onSend,
  loading = false,
}) {
  const [text, setText] = useState("");
  const [validationError, setValidationError] = useState(null);
  const fileInputRef = useRef(null);

  const validateAndSelectFile = (selectedFile) => {
    setValidationError(null);
    if (!selectedFile) return;

    const error = validateWorkbookFile(selectedFile);
    if (error) {
      setValidationError(error);
      return;
    }

    onFileSelect(selectedFile);
  };

  const handleFileChange = (e) => {
    if (e.target.files && e.target.files.length > 0) {
      validateAndSelectFile(e.target.files[0]);
    }
  };

  const triggerFilePicker = () => {
    if (loading) return;
    if (fileInputRef.current) {
      fileInputRef.current.value = "";
      fileInputRef.current.click();
    }
  };

  const canSend = !loading && (Boolean(file) || Boolean(text.trim()));

  const handleSendClick = () => {
    if (!canSend) return;

    const trimmedText = text.trim();
    onSend({ file, text: trimmedText });
    setText("");
    setValidationError(null);
  };

  const handleKeyDown = (e) => {
    if (e.key === "Enter" && !e.shiftKey) {
      e.preventDefault();
      handleSendClick();
    }
  };

  return (
    <div className="w-full max-w-4xl mx-auto px-4 pb-4">
      {/* Inline validation error message */}
      {validationError && (
        <div className="mb-2 p-2.5 rounded-lg bg-rose-50 border border-rose-200 text-rose-700 text-xs flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{validationError}</span>
          </div>
          <button
            type="button"
            onClick={() => setValidationError(null)}
            className="text-rose-500 hover:text-rose-700"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* Main Composer Box */}
      <div className="rounded-xl border border-neutral-200 bg-white p-2.5 shadow-xs space-y-2">
        {/* Selected file chip if a file is attached */}
        {file && (
          <div className="flex items-center gap-2 px-3 py-1.5 rounded-lg bg-neutral-100 border border-neutral-200 w-fit max-w-full">
            <FileSpreadsheet className="w-4 h-4 text-emerald-600 shrink-0" />
            <span className="text-xs font-medium text-slate-900 truncate max-w-xs sm:max-w-md">
              {file.name}
            </span>
            <span className="text-[11px] text-slate-400 shrink-0">
              ({formatFileSize(file.size)})
            </span>
            {!loading && (
              <button
                type="button"
                onClick={onFileRemove}
                className="p-0.5 rounded text-slate-400 hover:text-slate-600 hover:bg-neutral-200 ml-1"
                title="Remove attached file"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            )}
          </div>
        )}

        {/* Input Bar */}
        <div className="flex items-center gap-2">
          {/* Hidden file input */}
          <input
            ref={fileInputRef}
            type="file"
            accept=".xlsx"
            onChange={handleFileChange}
            className="hidden"
          />

          {/* Paperclip button */}
          <Button
            type="button"
            variant="ghost"
            size="icon-sm"
            onClick={triggerFilePicker}
            disabled={loading}
            className="text-slate-500 hover:text-slate-700 hover:bg-neutral-100 shrink-0"
            title="Attach Excel workbook (.xlsx)"
          >
            <Paperclip className="w-4 h-4" />
          </Button>

          {/* Enabled text input */}
          <input
            type="text"
            value={text}
            onChange={(e) => setText(e.target.value)}
            onKeyDown={handleKeyDown}
            placeholder="Ask about the workbook..."
            disabled={loading}
            className="flex-1 bg-transparent text-sm text-slate-800 placeholder:text-slate-400 outline-none px-2"
          />

          {/* Send / Analyse button */}
          <Button
            type="button"
            disabled={!canSend}
            onClick={handleSendClick}
            className="bg-blue-600 hover:bg-blue-700 text-white font-medium text-xs h-8 px-3 shrink-0 gap-1.5 rounded-lg transition-colors disabled:opacity-40"
          >
            <span>{file ? "Analyse" : "Send"}</span>
            <Send className="w-3.5 h-3.5" />
          </Button>
        </div>
      </div>
    </div>
  );
}
