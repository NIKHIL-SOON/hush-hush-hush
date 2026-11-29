export const VERDICT_ORDER = ["CONFORMS", "DEVIATION", "INVESTIGATE", "INCOMPLETE"];

export function allFindings(result) {
  const seen = new Set();
  const out = [];
  for (const f of [...(result?.findings || []), ...(result?.conformance?.findings || [])]) {
    const key = f?.findingId;
    if (!key || seen.has(key)) continue;
    seen.add(key);
    out.push(f);
  }
  return out;
}

export function findingsByKind(findings) {
  const map = {};
  for (const f of findings) {
    const k = f.kind || f.stage || "OTHER";
    (map[k] = map[k] || []).push(f);
  }
  return Object.entries(map).sort((a, b) => b[1].length - a[1].length);
}

export function verdictCounts(result) {
  const counts = { CONFORMS: 0, DEVIATION: 0, INVESTIGATE: 0, INCOMPLETE: 0 };
  for (const v of Object.values(result?.conformance?.caseVerdicts || {})) {
    if (v in counts) counts[v] += 1;
  }
  return counts;
}

function median(nums) {
  if (!nums.length) return null;
  const s = [...nums].sort((a, b) => a - b);
  const m = Math.floor(s.length / 2);
  return s.length % 2 ? s[m] : Math.round((s[m - 1] + s[m]) / 2);
}

/** Elapsed = median of cases[].elapsedMinutes (opened to last Complete) over completed cases.
 *  Longest wait = max of cases[].longestWaitMinutes (includes the first wait). */
export function timingStats(result) {
  const cases = result?.cases || [];
  const elapsed = cases
    .filter((c) => c.completedCase !== false && typeof c.elapsedMinutes === "number")
    .map((c) => c.elapsedMinutes);
  let longest = null;
  for (const c of cases) {
    if (typeof c.longestWaitMinutes === "number" && (!longest || c.longestWaitMinutes > longest.minutes)) {
      longest = { minutes: c.longestWaitMinutes, caseId: c.caseId, activity: c.longestWaitBeforeActivity };
    }
  }
  return { elapsedMedian: median(elapsed), longest };
}

export function formatMinutes(min) {
  if (min == null) return "-";
  if (min < 60) return `${min}m`;
  const h = Math.floor(min / 60);
  const m = Math.round(min % 60);
  if (h < 24) return m ? `${h}h ${m}m` : `${h}h`;
  const d = Math.floor(h / 24);
  const rh = h % 24;
  return rh ? `${d}d ${rh}h` : `${d}d`;
}

/** Edges from waits (firstWait false): source = steps[stepInstance-1].activity, target = wait.activity. */
export function buildTransitions(result) {
  const edges = {};
  const order = {};
  for (const c of result?.cases || []) {
    const byInst = {};
    for (const s of c.steps || []) byInst[s.stepInstance] = s.activity;
    (c.path || []).forEach((a, i) => {
      (order[a] = order[a] || []).push(i);
    });
    for (const w of c.waits || []) {
      if (w.firstWait) continue;
      const from = byInst[w.stepInstance - 1];
      const to = w.activity;
      if (!from || !to) continue;
      const key = `${from}\u0000${to}`;
      const e = (edges[key] = edges[key] || { from, to, count: 0, total: 0 });
      e.count += 1;
      e.total += w.minutes || 0;
    }
  }
  const list = Object.values(edges).map((e) => ({ ...e, avg: Math.round(e.total / e.count) }));
  const avgPos = (a) => {
    const v = order[a] || [0];
    return v.reduce((x, y) => x + y, 0) / v.length;
  };
  const activities = [...new Set(list.flatMap((e) => [e.from, e.to]))].sort((a, b) => avgPos(a) - avgPos(b));
  return { edges: list, activities };
}

/** Slowest handoffs: highest average wait between two different steps, ignoring transitions seen in fewer than minCount cases. */
export function topBottlenecks(result, n = 3, minCount = 5) {
  return buildTransitions(result)
    .edges.filter((e) => e.from !== e.to && e.count >= minCount)
    .sort((a, b) => b.avg - a.avg)
    .slice(0, n);
}

function csvCell(v) {
  let s = v == null ? "" : String(v);
  // keep spreadsheet apps from running cells that start like formulas
  if (/^[=+\-@\t\r]/.test(s)) s = `'${s}`;
  return `"${s.replace(/"/g, '""')}"`;
}

/** Findings as CSV text (case, activity, finding type, verdict), with a UTF-8 BOM so Excel reads it correctly. */
export function findingsToCsv(findings) {
  const rows = [["Case", "Activity", "Finding type", "Verdict"]];
  for (const f of findings) rows.push([f.caseId, f.activity, f.kind || f.stage, f.verdict]);
  return "\uFEFF" + rows.map((r) => r.map(csvCell).join(",")).join("\r\n") + "\r\n";
}

function allLaterWaits(result) {
  const out = [];
  for (const c of result?.cases || []) {
    for (const w of c.waits || []) if (!w.firstWait && typeof w.minutes === "number") out.push(w.minutes);
  }
  return out;
}

/** Estimate only: if the slowest handoff took as long as the typical handoff (median of all later waits),
 *  each affected case would finish sooner by (avg wait - typical wait). Not a causal claim. */
export function potentialImprovement(result) {
  const top = topBottlenecks(result, 1)[0];
  const target = median(allLaterWaits(result));
  if (!top || target == null || top.avg <= target) return null;
  const savePerCase = top.avg - target;
  const { elapsedMedian } = timingStats(result);
  return {
    from: top.from,
    to: top.to,
    count: top.count,
    avg: top.avg,
    target,
    savePerCase,
    totalMinutes: savePerCase * top.count,
    pctOfElapsed: elapsedMedian ? Math.round((savePerCase / elapsedMedian) * 100) : null,
  };
}

/** Completed cases on an approved alternative route that conform, compared with completed standard-route cases that conform. */
export function routeComparison(result) {
  const cases = (result?.cases || []).filter(
    (c) => c.conformanceVerdict === "CONFORMS" && c.completedCase !== false && typeof c.elapsedMinutes === "number"
  );
  const alt = cases.filter((c) => c.routeAuthorization && c.routeAuthorization !== "Standard").map((c) => c.elapsedMinutes);
  const std = cases.filter((c) => c.routeAuthorization === "Standard").map((c) => c.elapsedMinutes);
  if (alt.length < 3 || std.length < 3) return null;
  return { altCount: alt.length, stdCount: std.length, altMedian: median(alt), stdMedian: median(std) };
}
