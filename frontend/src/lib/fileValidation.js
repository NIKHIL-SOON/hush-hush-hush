const MAX_FILE_SIZE_BYTES = 10 * 1024 * 1024; // 10 MB

/**
 * Validates an uploaded workbook file.
 * Returns null when the file is acceptable, otherwise the exact error message.
 *
 * @param {File} file
 * @returns {string | null}
 */
export function validateWorkbookFile(file) {
  if (!file) return null;

  const fileName = (file.name || "").toLowerCase();
  if (!fileName.endsWith(".xlsx")) {
    return "Invalid file type. Only Excel (.xlsx) files are supported.";
  }

  if (file.size > MAX_FILE_SIZE_BYTES) {
    return "File is larger than 10 MB. Maximum allowed size is 10 MB.";
  }

  return null;
}
