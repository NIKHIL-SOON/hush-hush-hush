/**
 * Constructs an auto-review summary object from the analysis response.
 * Derives everything strictly from the API response; never invents advice.
 *
 * @param {Object} result - The API response from /api/analyze
 * @returns {Object}
 */
export function buildAutoReview(result) {
  if (!result) return null;

  const summary = result.summary || {};
  const conformance = result.conformance || {};
  const caseVerdicts = conformance.caseVerdicts || {};
  const explanations = result.explanations || {};

  // 1. datasetLine: sourceName plus total/completed/open counts from summary
  const sourceName = result.sourceName || "Workbook";
  const total = summary.totalCases ?? (result.cases ? result.cases.length : 0);
  const completed = summary.completedCases ?? 0;
  const open = summary.openCases ?? 0;
  const datasetLine = `${sourceName}: ${total} total cases (${completed} completed, ${open} open)`;

  // 2. verdictCounts: count each verdict across conformance.caseVerdicts values
  const verdictCounts = {};
  Object.values(caseVerdicts).forEach((v) => {
    if (v) {
      verdictCounts[v] = (verdictCounts[v] || 0) + 1;
    }
  });

  // 3. strongPoints: the caseIds whose caseVerdicts entry is CONFORMS (list up to 8, then "and N more")
  const conformingCases = Object.entries(caseVerdicts)
    .filter(([, v]) => v === "CONFORMS")
    .map(([caseId]) => caseId);

  let strongPoints = [];
  if (conformingCases.length === 0) {
    strongPoints = ["No cases fully conform to the standard process."];
  } else {
    const displayedConforming = conformingCases.slice(0, 8);
    const remainingConforming = conformingCases.length - displayedConforming.length;
    strongPoints = [
      `Conforming cases: ${displayedConforming.join(", ")}${
        remainingConforming > 0 ? ` (and ${remainingConforming} more)` : ""
      }`,
    ];
  }

  // 4. weakPoints: for every finding in [...result.findings, ...result.conformance.findings]
  // with verdict DEVIATION or INVESTIGATE. Cap at 8 with an "and N more" note.
  const allFindings = [
    ...(result.findings || []),
    ...(conformance.findings || []),
  ];

  const seenFindingIds = new Set();
  const deviationsAndInvestigate = [];

  for (const f of allFindings) {
    if (!f || !f.findingId) continue;
    if (seenFindingIds.has(f.findingId)) continue;
    seenFindingIds.add(f.findingId);

    const verdict = f.verdict?.toUpperCase();
    if (verdict === "DEVIATION" || verdict === "INVESTIGATE") {
      const explanation = explanations[f.findingId];
      deviationsAndInvestigate.push({
        findingId: f.findingId,
        verdict: f.verdict,
        caseId: f.caseId || null,
        activity: f.activity || null,
        summary: explanation?.summary || f.summary || "",
        kind: f.kind || "",
      });
    }
  }

  const weakPointsTotal = deviationsAndInvestigate.length;
  const weakPoints = deviationsAndInvestigate.slice(0, 8);
  const weakPointsMore = weakPointsTotal > 8 ? weakPointsTotal - 8 : 0;

  // 5. improvements: one line per weakPoint built ONLY by restating that finding's explanation:
  // prefer the explanation's caveats/evidenceLines phrased as "Look into <activity> in <caseId>: <summary>".
  // If an explanation is missing, use the finding kind and activity verbatim. No invented recommendations.
  const improvements = weakPoints.map((item) => {
    const activityText = item.activity || "activity";
    const caseText = item.caseId ? `in ${item.caseId}` : "in unassigned case";

    if (item.summary) {
      return `Look into ${activityText} ${caseText}: ${item.summary}`;
    }
    return `Review ${item.kind || item.verdict} at ${activityText} ${caseText}`;
  });

  return {
    datasetLine,
    verdictCounts,
    strongPoints,
    weakPoints,
    weakPointsMore,
    improvements,
  };
}
