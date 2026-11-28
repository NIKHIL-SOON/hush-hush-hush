/**
 * Formats an ISO datetime string into "MMM d, HH:mm" (e.g. "Nov 28, 14:30").
 * Returns "-" for null, undefined, invalid, or empty dates.
 *
 * @param {string | null | undefined} isoString
 * @returns {string}
 */
export function formatTimestamp(isoString) {
  if (!isoString) return "-";
  try {
    const date = new Date(isoString);
    if (isNaN(date.getTime())) return "-";

    const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
    const month = months[date.getMonth()];
    const day = date.getDate();
    const hours = String(date.getHours()).padStart(2, "0");
    const minutes = String(date.getMinutes()).padStart(2, "0");

    return `${month} ${day}, ${hours}:${minutes}`;
  } catch {
    return "-";
  }
}

/**
 * Formats a byte number to human-readable size in KB or MB.
 *
 * @param {number} bytes
 * @returns {string}
 */
export function formatFileSize(bytes) {
  if (bytes === 0) return "0 KB";
  if (!bytes || isNaN(bytes)) return "-";

  const kb = bytes / 1024;
  if (kb < 1024) {
    return `${kb.toFixed(1)} KB`;
  }
  const mb = kb / 1024;
  return `${mb.toFixed(2)} MB`;
}

/**
 * Returns formatted value or "-" if null, undefined, or empty string.
 *
 * @param {any} val
 * @returns {string}
 */
export function renderValue(val) {
  if (val === null || val === undefined || val === "") {
    return "-";
  }
  return String(val);
}
