package dev.koikoi.demoapi.decisions;

import java.util.List;
import java.util.Map;

public record DecisionLogDashboardResponse(
        long totalDecisions,
        double averageBotScore,
        Map<String, Long> verdictCounts,
        List<DecisionLogSummary> recentDecisions,
        List<DecisionLogTrendPoint> trendPoints) {

    public DecisionLogDashboardResponse {
        verdictCounts = Map.copyOf(verdictCounts);
        recentDecisions = List.copyOf(recentDecisions);
        trendPoints = List.copyOf(trendPoints);
    }

    public DecisionLogDashboardResponse(
            long totalDecisions,
            double averageBotScore,
            Map<String, Long> verdictCounts,
            List<DecisionLogSummary> recentDecisions) {
        this(totalDecisions, averageBotScore, verdictCounts, recentDecisions, List.of());
    }
}
