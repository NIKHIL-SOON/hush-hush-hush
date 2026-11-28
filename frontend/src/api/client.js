export const API_BASE = import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8080";

/**
 * Common request helper that parses JSON and on non-2xx responses
 * throws an Error containing the server's error.code and error.message.
 *
 * @param {string} path - API endpoint path (e.g. "/api/analyze")
 * @param {RequestInit} [options] - Fetch options
 * @returns {Promise<any>}
 */
export async function request(path, options = {}) {
  const url = `${API_BASE}${path.startsWith("/") ? path : `/${path}`}`;
  const response = await fetch(url, options);

  let data = null;
  const contentType = response.headers.get("content-type");
  if (contentType && contentType.includes("application/json")) {
    try {
      data = await response.json();
    } catch {
      data = null;
    }
  } else {
    try {
      const text = await response.text();
      data = text ? JSON.parse(text) : null;
    } catch {
      data = null;
    }
  }

  if (!response.ok) {
    const errorData = data?.error;
    const code = errorData?.code || `HTTP_${response.status}`;
    const message = errorData?.message || response.statusText || "Request failed";
    const error = new Error(`${code}: ${message}`);
    error.code = code;
    error.message = message;
    error.status = response.status;
    error.data = data;
    throw error;
  }

  return data;
}
