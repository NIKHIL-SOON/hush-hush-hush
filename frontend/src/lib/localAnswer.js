import {
  allFindings,
  formatMinutes,
  potentialImprovement,
  routeComparison,
  timingStats,
  topBottlenecks,
  verdictCounts,
} from "@/lib/dashboardData";

export const HELP =
  "I answer from this workbook's analysis, with no outside service. Try: \"top bottleneck\", \"longest wait\", \"how long do cases take\", \"how many deviations\", \"repeated steps\", \"open cases\", \"approved route\", \"what could we improve\", or a case id like C017.";

function caseAnswer(result, id) {
  const c = (result.cases || []).find((x) => x.caseId?.toUpperCase() === id.toUpperCase());
  if (!c) return `I can't find a case ${id.toUpperCase()} in this workbook.`;
  const fs = allFindings(result).filter((f) => f.caseId === c.caseId);
  const parts = [
    `${c.caseId}: ${c.status || "status unknown"}, verdict ${c.conformanceVerdict || "unknown"}, route ${c.routeAuthorization || "unknown"}.`,
    c.path?.length ? `Path: ${c.path.join(" > ")}.` : "",
    typeof c.elapsedMinutes === "number" ? `Elapsed ${formatMinutes(c.elapsedMinutes)}.` : "",
    typeof c.longestWaitMinutes === "number"
      ? `Longest wait ${formatMinutes(c.longestWaitMinutes)}${c.longestWaitBeforeActivity ? ` before ${c.longestWaitBeforeActivity}` : ""}.`
      : "",
    fs.length ? `Findings: ${fs.map((f) => `${f.kind}${f.activity ? ` (${f.activity})` : ""}`).join(", ")}.` : "No findings.",
  ];
  return parts.filter(Boolean).join(" ");
}

/** Answers a question using only the analysis already in the browser. Returns plain text. */
export function answerLocally(result, question) {
  const q = (question || "").toLowerCase();
  const idMatch = (question || "").match(/\bC\d{2,4}\b/i);
  if (idMatch) return caseAnswer(result, idMatch[0]);

  const findings = allFindings(result);
  const counts = verdictCounts(result);
  const { elapsedMedian, longest } = timingStats(result);
  const total = result.waitStats?.totalCases ?? (result.cases || []).length;

  if (/improv|optimi|save|faster|speed|recommend|what should|what could|what if|what would|would happen|if we |remove|eliminate|skip the/.test(q)) {
    const imp = potentialImprovement(result);
    const rc = routeComparison(result);
    const lines = [];
    if (imp)
      lines.push(
        `Estimate: bringing ${imp.from} to ${imp.to} from an average ${formatMinutes(imp.avg)} down to the typical ${formatMinutes(imp.target)} would save about ${formatMinutes(imp.savePerCase)} per case across ${imp.count} cases.`
      );
    if (rc)
      lines.push(
        `Approved alternative route: ${rc.altCount} conforming cases took a median ${formatMinutes(rc.altMedian)} versus ${formatMinutes(rc.stdMedian)} on the standard route.`
      );
    return lines.length ? `${lines.join(" ")} These are estimates from the event log, not proven causes.` : "I don't see a clear improvement to estimate from this log.";
  }
  if (/approved|alternative|fast path|faster route|route/.test(q)) {
    const rc = routeComparison(result);
    return rc
      ? `${rc.altCount} completed cases followed an approved alternative route and conform. Median ${formatMinutes(rc.altMedian)} versus ${formatMinutes(rc.stdMedian)} for ${rc.stdCount} conforming standard-route cases.`
      : "There are not enough approved-route cases in this workbook to compare.";
  }
  if (/bottleneck|slow|queue|delay|handoff|where.*wait/.test(q)) {
    const top = topBottlenecks(result, 3);
    return top.length
      ? `Slowest handoffs by average wait: ${top.map((b, i) => `${i + 1}. ${b.from} to ${b.to}, avg ${formatMinutes(b.avg)} over ${b.count} cases`).join("; ")}.`
      : "No handoff was seen in enough cases to rank.";
  }
  if (/longest|max.*wait|worst/.test(q))
    return longest
      ? `The longest wait is ${formatMinutes(longest.minutes)} in case ${longest.caseId}${longest.activity ? `, before ${longest.activity}` : ""}. It includes the first wait.`
      : "No wait times were found.";
  if (/elapsed|how long|duration|cycle|take/.test(q))
    return `The median completed case takes ${formatMinutes(elapsedMedian)} from opening to the last Complete event.`;
  if (/repeat|rework|loop|twice|duplicate/.test(q)) {
    const n = findings.filter((f) => f.kind === "REPEATED_STEP").length;
    return `${n} repeated-step findings (rework or repeat approvals). They are marked INVESTIGATE because the log shows the repeat, not whether it was harmful.`;
  }
  if (/missing|skip|control|mandatory/.test(q)) {
    const n = findings.filter((f) => f.kind === "MISSING_STEP").length;
    return `${n} completed cases have no log entry for a step the SOP marks Mandatory (DEVIATION). The log can't show whether the step happened elsewhere.`;
  }
  if (/open|incomplete|progress|unfinished|pending/.test(q))
    return `${counts.INCOMPLETE} cases are still in progress. Their missing later steps are not judged as deviations.`;
  if (/deviat|finding|issue|problem|verdict|conform/.test(q))
    return `Of ${total} cases: ${counts.CONFORMS} conform, ${counts.DEVIATION} deviate, ${counts.INVESTIGATE} need investigation, ${counts.INCOMPLETE} are incomplete. ${findings.length} findings in total.`;
  if (/how many|cases|total|summary|overview/.test(q))
    return `${total} cases, ${result.waitStats?.completedCases ?? "?"} completed, ${result.waitStats?.openCases ?? "?"} open, ${findings.length} findings. Median elapsed ${formatMinutes(elapsedMedian)}.`;
  return HELP;
}
