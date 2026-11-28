import { request } from "./client";

/**
 * Requests an explanation for a finding from /api/explain.
 *
 * @param {Object} params
 * @param {string} params.runId
 * @param {string} params.findingId
 * @param {string} params.sourceName
 * @param {boolean} [params.allowAi=true]
 * @returns {Promise<any>}
 */
export async function explainFinding({
  runId,
  findingId,
  sourceName,
  allowAi = true,
}) {
  return await request("/api/explain", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
    },
    body: JSON.stringify({
      runId,
      findingId,
      sourceName,
      allowAi,
    }),
  });
}
