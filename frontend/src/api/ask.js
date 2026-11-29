import { API_BASE } from "./client";

const TIMEOUT_MS = 20000;

/**
 * Optional AI fallback for questions the local answers can't handle.
 * Returns { answer, label } on AI_OK / AI_CACHED, { notFound: true } when the server no longer has the run,
 * or null for anything else (AI off, model fallback, network error, timeout). Never throws.
 */
export async function askAi({ runId, sourceName, question }) {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), TIMEOUT_MS);
  try {
    const res = await fetch(`${API_BASE}/api/ask`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ runId, sourceName, question, allowAi: true }),
      signal: ctrl.signal,
    });
    if (res.status === 404) return { notFound: true };
    if (!res.ok) return null;
    const data = await res.json();
    const ok = data?.status === "AI_OK" || data?.status === "AI_CACHED";
    const answer = typeof data?.answer === "string" ? data.answer.trim() : "";
    if (!ok || !answer) return null;
    return { answer, label: typeof data.label === "string" ? data.label : "AI-generated answer, not verified." };
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}
