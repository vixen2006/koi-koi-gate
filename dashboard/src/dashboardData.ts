export const verdicts = ["PASS", "CHALLENGE", "THROTTLE", "BLOCK"] as const;

export type DecisionVerdict = (typeof verdicts)[number];

export const dashboardTimeRanges = [
  "ALL_TIME",
  "LAST_24_HOURS",
  "LAST_7_DAYS",
  "LAST_30_DAYS",
] as const;

export type DashboardTimeRange = (typeof dashboardTimeRanges)[number];

export const dashboardTimeRangeLabels: Record<DashboardTimeRange, string> = {
  ALL_TIME: "All time",
  LAST_24_HOURS: "Last 24 hours",
  LAST_7_DAYS: "Last 7 days",
  LAST_30_DAYS: "Last 30 days",
};

export const dashboardTimeRangeDescriptions: Record<DashboardTimeRange, string> = {
  ALL_TIME: "the full decision history",
  LAST_24_HOURS: "the last 24 hours",
  LAST_7_DAYS: "the last 7 days",
  LAST_30_DAYS: "the last 30 days",
};

export function isDashboardTimeRange(value: string): value is DashboardTimeRange {
  return dashboardTimeRanges.some((range) => range === value);
}

export function dashboardSummaryUrl(range: DashboardTimeRange): string {
  return `/dashboard-api/decision-logs?limit=100&range=${range}`;
}

export function dashboardCsvUrl(range: DashboardTimeRange): string {
  return `/dashboard-api/decision-logs/export.csv?limit=1000&range=${range}`;
}

export const verdictColors: Record<DecisionVerdict, string> = {
  PASS: "#18866d",
  CHALLENGE: "#c58b2a",
  THROTTLE: "#d66d3d",
  BLOCK: "#bd4b57",
};

export interface DecisionSummary {
  decisionId: string;
  timestamp: string;
  botScore: number;
  verdict: DecisionVerdict;
  topReasons: string[];
  decider: string;
  modelVersion: string | null;
}

export interface DashboardSummary {
  totalDecisions: number;
  averageBotScore: number;
  verdictCounts: Record<DecisionVerdict, number>;
  recentDecisions: DecisionSummary[];
  trendPoints: DecisionTrendPoint[];
}

export interface DecisionTrendPoint {
  bucketStart: string;
  verdictCounts: Record<DecisionVerdict, number>;
}

const decisionKeys = [
  "decisionId",
  "timestamp",
  "botScore",
  "verdict",
  "topReasons",
  "decider",
  "modelVersion",
];

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isVerdict(value: unknown): value is DecisionVerdict {
  return verdicts.some((verdict) => verdict === value);
}

function parseDecision(value: unknown): DecisionSummary | null {
  if (!isRecord(value)
    || Object.keys(value).some((key) => !decisionKeys.includes(key))
    || typeof value.decisionId !== "string"
    || typeof value.timestamp !== "string"
    || Number.isNaN(Date.parse(value.timestamp))
    || typeof value.botScore !== "number"
    || !Number.isFinite(value.botScore)
    || value.botScore < 0
    || value.botScore > 1
    || !isVerdict(value.verdict)
    || !Array.isArray(value.topReasons)
    || !value.topReasons.every((reason: unknown) => typeof reason === "string")
    || typeof value.decider !== "string"
    || !(typeof value.modelVersion === "string" || value.modelVersion === null)) {
    return null;
  }

  return {
    decisionId: value.decisionId,
    timestamp: value.timestamp,
    botScore: value.botScore,
    verdict: value.verdict,
    topReasons: value.topReasons,
    decider: value.decider,
    modelVersion: value.modelVersion,
  };
}

export function parseDashboardSummary(value: unknown): DashboardSummary | null {
  if (!isRecord(value)
    || typeof value.totalDecisions !== "number"
    || !Number.isInteger(value.totalDecisions)
    || value.totalDecisions < 0
    || typeof value.averageBotScore !== "number"
    || !Number.isFinite(value.averageBotScore)
    || value.averageBotScore < 0
    || value.averageBotScore > 1
    || !isRecord(value.verdictCounts)
    || !Array.isArray(value.recentDecisions)
    || (value.trendPoints !== undefined && !Array.isArray(value.trendPoints))) {
    return null;
  }

  const verdictCounts: Record<DecisionVerdict, number> = {
    PASS: 0,
    CHALLENGE: 0,
    THROTTLE: 0,
    BLOCK: 0,
  };
  for (const verdict of verdicts) {
    const count = value.verdictCounts[verdict];
    if (count !== undefined
      && (typeof count !== "number" || !Number.isInteger(count) || count < 0)) {
      return null;
    }
    verdictCounts[verdict] = typeof count === "number" ? count : 0;
  }

  const recentDecisions: DecisionSummary[] = [];
  for (const entry of value.recentDecisions) {
    const decision = parseDecision(entry);
    if (!decision) {
      return null;
    }
    recentDecisions.push(decision);
  }

  const trendPoints: DecisionTrendPoint[] = [];
  for (const entry of value.trendPoints ?? []) {
    if (!isRecord(entry)
      || typeof entry.bucketStart !== "string"
      || Number.isNaN(Date.parse(entry.bucketStart))
      || !isRecord(entry.verdictCounts)) {
      return null;
    }
    const trendCounts: Record<DecisionVerdict, number> = {
      PASS: 0,
      CHALLENGE: 0,
      THROTTLE: 0,
      BLOCK: 0,
    };
    for (const verdict of verdicts) {
      const count = entry.verdictCounts[verdict];
      if (count !== undefined
        && (typeof count !== "number" || !Number.isInteger(count) || count < 0)) {
        return null;
      }
      trendCounts[verdict] = typeof count === "number" ? count : 0;
    }
    trendPoints.push({
      bucketStart: entry.bucketStart,
      verdictCounts: trendCounts,
    });
  }

  return {
    totalDecisions: value.totalDecisions,
    averageBotScore: value.averageBotScore,
    verdictCounts,
    recentDecisions,
    trendPoints,
  };
}
