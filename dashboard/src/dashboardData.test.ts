import { describe, expect, it } from "vitest";
import {
  dashboardCsvUrl,
  dashboardSummaryUrl,
  dashboardTimeRanges,
  parseDashboardSummary,
} from "./dashboardData";

describe("dashboardSummaryUrl", () => {
  it("requests the selected supported time range", () => {
    for (const range of dashboardTimeRanges) {
      expect(dashboardSummaryUrl(range))
        .toBe(`/dashboard-api/decision-logs?limit=100&range=${range}`);
    }
  });
});

describe("dashboardCsvUrl", () => {
  it("requests a bounded export for the selected supported time range", () => {
    for (const range of dashboardTimeRanges) {
      expect(dashboardCsvUrl(range))
        .toBe(`/dashboard-api/decision-logs/export.csv?limit=1000&range=${range}`);
    }
  });
});

describe("parseDashboardSummary", () => {
  it("fills absent verdict counts and accepts sanitized decision summaries", () => {
    const summary = parseDashboardSummary({
      totalDecisions: 1,
      averageBotScore: 0.74,
      verdictCounts: { CHALLENGE: 1 },
      recentDecisions: [{
        decisionId: "f8085f3d-1933-4c50-9bb2-3f45f94ec00e",
        timestamp: "2026-12-31T10:00:00Z",
        botScore: 0.74,
        verdict: "CHALLENGE",
        topReasons: ["Short request gaps"],
        decider: "RULES",
        modelVersion: null,
      }],
      trendPoints: [{
        bucketStart: "2026-12-31T10:00:00Z",
        verdictCounts: { CHALLENGE: 1 },
      }],
    });

    expect(summary?.verdictCounts).toEqual({
      PASS: 0,
      CHALLENGE: 1,
      THROTTLE: 0,
      BLOCK: 0,
    });
    expect(summary?.recentDecisions).toHaveLength(1);
    expect(summary?.trendPoints).toHaveLength(1);
  });

  it("rejects malformed or privacy-expanded API responses", () => {
    const invalidDecision = {
      decisionId: "decision-1",
      timestamp: "2026-12-31T10:00:00Z",
      botScore: 0.5,
      verdict: "PASS",
      topReasons: [],
      decider: "RULES",
      modelVersion: null,
      clientIp: "192.0.2.1",
    };

    expect(parseDashboardSummary({
      totalDecisions: 1,
      averageBotScore: 0.5,
      verdictCounts: { PASS: 1 },
      recentDecisions: [invalidDecision],
    })).toBeNull();
    expect(parseDashboardSummary({
      totalDecisions: -1,
      averageBotScore: 0.5,
      verdictCounts: {},
      recentDecisions: [],
    })).toBeNull();
  });
});
