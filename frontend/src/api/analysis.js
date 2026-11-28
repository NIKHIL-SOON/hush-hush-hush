import { request } from "./client";

/**
 * Uploads an Excel workbook (.xlsx) to /api/analyze and returns the analysis JSON.
 *
 * @param {File} file - The .xlsx file to analyze
 * @returns {Promise<any>}
 */
export async function analyzeWorkbook(file) {
  const formData = new FormData();
  formData.append("file", file);

  return await request("/api/analyze", {
    method: "POST",
    body: formData,
  });
}
