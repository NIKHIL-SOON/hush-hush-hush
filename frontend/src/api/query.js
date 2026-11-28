import { request } from "./client";

/**
 * Sends a question regarding a specific analysis run to /api/query.
 *
 * @param {Object} params
 * @param {string} params.runId
 * @param {string} params.sourceName
 * @param {string} params.question
 * @returns {Promise<any>}
 */
export async function askQuestion({ runId, sourceName, question }) {
  return await request("/api/query", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
    },
    body: JSON.stringify({
      runId,
      sourceName,
      question,
    }),
  });
}
