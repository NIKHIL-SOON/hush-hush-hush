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
