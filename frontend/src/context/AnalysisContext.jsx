import React, { createContext, useCallback, useContext, useMemo, useState } from "react";

const STORAGE_KEY = "lastRun";
const AnalysisContext = createContext(null);

function loadRun() {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (parsed && parsed.result && parsed.result.runId) return parsed;
  } catch {
    // ignore corrupt storage
  }
  return null;
}

export function AnalysisProvider({ children }) {
  const [run, setRunState] = useState(loadRun);

  const setRun = useCallback((result, fileName) => {
    const next = { result, fileName: fileName || result?.sourceName || "workbook", savedAt: Date.now() };
    setRunState(next);
    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
    } catch {
      // storage full or blocked: keep it in memory only
    }
  }, []);

  const clearRun = useCallback(() => {
    setRunState(null);
    try {
      window.localStorage.removeItem(STORAGE_KEY);
    } catch {
      // ignore
    }
  }, []);

  const value = useMemo(() => ({ run, setRun, clearRun }), [run, setRun, clearRun]);
  return <AnalysisContext.Provider value={value}>{children}</AnalysisContext.Provider>;
}

export function useAnalysis() {
  const ctx = useContext(AnalysisContext);
  if (!ctx) throw new Error("useAnalysis must be used inside AnalysisProvider");
  return ctx;
}
