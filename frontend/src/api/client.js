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
  let response;
  try {
    response = await fetch(url, options);
  } catch {
    const error = new Error(
      "Couldn't reach the analysis server. It may be waking up (this can take up to a minute) or your connection dropped. Wait a moment and press Try again."
    );
    error.code = "SERVER_UNREACHABLE";
    throw error;
  }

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
    const friendly = {
      NOT_XLSX: "That file couldn't be opened as an Excel workbook. Save it again as .xlsx and retry.",
      MISSING_SHEET: `${(errorData?.message || "A required sheet is missing.").replace(/\.$/, "")}. Use a PS-03 workbook with the expected sheets.`,
    };
    let message = errorData?.message || response.statusText || "Request failed";
    if (friendly[errorData?.code]) message = friendly[errorData.code];
    else if (response.status >= 500)
      message = "The analysis server had a problem or is still starting. Wait a minute and press Try again.";
    else if (response.status === 400 && !errorData?.message)
      message = "The server couldn't read that file. Check it is a PS-03 .xlsx workbook.";
    const error = new Error(`${code}: ${message}`);
    error.code = code;
    error.message = message;
    error.status = response.status;
    error.data = data;
    throw error;
  }

  return data;
}
