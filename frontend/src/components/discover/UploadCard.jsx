import React, { useRef, useState } from "react";
import { UploadCloud, FileSpreadsheet, X, AlertCircle } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { formatFileSize } from "@/lib/formatters";

const MAX_FILE_SIZE_BYTES = 10 * 1024 * 1024; // 10 MB

export function UploadCard({
  file,
  onFileSelect,
  onFileRemove,
  onAnalyze,
  loading,
  error,
  onErrorDismiss,
}) {
  const [isDragOver, setIsDragOver] = useState(false);
  const [validationError, setValidationError] = useState(null);
  const fileInputRef = useRef(null);

  const validateAndSelectFile = (selectedFile) => {
    setValidationError(null);
    if (!selectedFile) return;

    const fileName = selectedFile.name.toLowerCase();
    if (!fileName.endsWith(".xlsx")) {
      setValidationError("Invalid file type. Only Excel (.xlsx) files are supported.");
      return;
    }

    if (selectedFile.size > MAX_FILE_SIZE_BYTES) {
      setValidationError("File is larger than 10 MB. Maximum allowed size is 10 MB.");
      return;
    }

    onFileSelect(selectedFile);
  };

  const handleDrop = (e) => {
    e.preventDefault();
    setIsDragOver(false);
    if (loading) return;

    if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
      validateAndSelectFile(e.dataTransfer.files[0]);
    }
  };

  const handleDragOver = (e) => {
    e.preventDefault();
    if (!loading) {
      setIsDragOver(true);
    }
  };

  const handleDragLeave = (e) => {
    e.preventDefault();
    setIsDragOver(false);
  };

  const handleFileChange = (e) => {
    if (e.target.files && e.target.files.length > 0) {
      validateAndSelectFile(e.target.files[0]);
    }
  };

  const handleZoneClick = () => {
    if (!loading && fileInputRef.current) {
      fileInputRef.current.value = "";
      fileInputRef.current.click();
    }
  };

  // Phase 1: Empty state (no file selected)
  if (!file) {
    return (
      <div className="w-full max-w-2xl mx-auto text-center">
        <h1 className="text-2xl font-semibold text-slate-900 tracking-tight mb-2">
          Discover your processes.
        </h1>
        <p className="text-sm text-slate-500 mb-6">
          Upload an operational workbook and see how work actually happens.
        </p>

        <input
          ref={fileInputRef}
          type="file"
          accept=".xlsx"
          onChange={handleFileChange}
          className="hidden"
        />

        <div
          onClick={handleZoneClick}
          onDrop={handleDrop}
          onDragOver={handleDragOver}
          onDragLeave={handleDragLeave}
          className={`cursor-pointer border-2 border-dashed rounded-xl p-10 transition-colors flex flex-col items-center justify-center bg-white ${
            isDragOver
              ? "border-blue-500 bg-blue-50/50"
              : "border-neutral-200 hover:border-neutral-300 hover:bg-neutral-50/50"
          }`}
        >
          <div className="w-12 h-12 rounded-full bg-blue-50 text-blue-600 flex items-center justify-center mb-3">
            <UploadCloud className="w-6 h-6" />
          </div>
          <p className="text-sm font-medium text-slate-800 mb-1">
            Click to upload or drag and drop
          </p>
          <p className="text-xs text-slate-400">
            Microsoft Excel workbook (.xlsx), up to 10 MB
          </p>
        </div>

        {validationError && (
          <div className="mt-4 p-3 rounded-lg bg-rose-50 border border-rose-200 text-rose-700 text-xs flex items-center justify-center gap-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{validationError}</span>
          </div>
        )}
      </div>
    );
  }

  // Phase 2, 3, 4: File is selected (Ready, Loading, or Error states)
  return (
    <div className="w-full max-w-2xl mx-auto space-y-4">
      {/* Selected file card */}
      <Card className="bg-white border-neutral-200 shadow-none">
        <CardContent className="p-4 flex items-center justify-between gap-4">
          <div className="flex items-center gap-3 min-w-0">
            <div className="w-10 h-10 rounded-lg bg-emerald-50 text-emerald-600 flex items-center justify-center shrink-0">
              <FileSpreadsheet className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <p className="text-sm font-medium text-slate-900 truncate">
                {file.name}
              </p>
              <p className="text-xs text-slate-400">
                {formatFileSize(file.size)}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            {!loading && (
              <Button
                variant="ghost"
                size="icon-sm"
                onClick={onFileRemove}
                className="text-slate-400 hover:text-slate-600 hover:bg-neutral-100"
                title="Remove file"
              >
                <X className="w-4 h-4" />
              </Button>
            )}
            <Button
              disabled={loading}
              onClick={onAnalyze}
              className="bg-blue-600 hover:bg-blue-700 text-white font-medium text-sm px-4"
            >
              Analyse
            </Button>
          </div>
        </CardContent>
      </Card>

      {/* Phase 3: Loading state */}
      {loading && (
        <div className="space-y-4 pt-2">
          <p className="text-sm text-slate-600 font-medium animate-pulse flex items-center gap-2">
            Analysing {file.name}...
          </p>
          <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
            <Skeleton className="h-24 w-full rounded-xl bg-neutral-200/60" />
            <Skeleton className="h-24 w-full rounded-xl bg-neutral-200/60" />
            <Skeleton className="h-24 w-full rounded-xl bg-neutral-200/60" />
            <Skeleton className="h-24 w-full rounded-xl bg-neutral-200/60" />
          </div>
          <Skeleton className="h-40 w-full rounded-xl bg-neutral-200/60" />
        </div>
      )}

      {/* Phase 4: Error state */}
      {error && !loading && (
        <div className="p-4 rounded-xl bg-rose-50 border border-rose-200 flex items-start justify-between gap-4">
          <div className="flex items-start gap-3">
            <AlertCircle className="w-5 h-5 text-rose-600 shrink-0 mt-0.5" />
            <div>
              <p className="text-xs font-semibold text-rose-800 uppercase tracking-wider mb-0.5">
                {error.code || "ANALYSIS_FAILED"}
              </p>
              <p className="text-sm text-rose-700">
                {error.message || "An error occurred while analyzing the workbook."}
              </p>
            </div>
          </div>
          <Button
            variant="outline"
            size="sm"
            onClick={onErrorDismiss}
            className="border-rose-200 text-rose-700 hover:bg-rose-100 bg-white shrink-0 text-xs font-medium"
          >
            Try again
          </Button>
        </div>
      )}
    </div>
  );
}
