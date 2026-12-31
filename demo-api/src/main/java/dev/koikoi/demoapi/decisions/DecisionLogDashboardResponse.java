package dev.koikoi.demoapi.decisions;

import java.util.List;
import java.util.Map;

public record DecisionLogDashboardResponse(
        long totalDecisions,
        double averageBotScore,
        Map<String, Long> verdictCounts,
        List<DecisionLogSummary> recentDecisions) {

    public DecisionLogDashboardResponse {
        verdictCounts = Map.copyOf(verdictCounts);
        recentDecisions = List.copyOf(recentDecisions);
    }
}
