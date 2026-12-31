package dev.koikoi.demoapi.decisions;

import java.time.Instant;
import java.util.Map;

public record DecisionLogTrendPoint(
        Instant bucketStart,
        Map<String, Long> verdictCounts) {

    public DecisionLogTrendPoint {
        verdictCounts = Map.copyOf(verdictCounts);
    }
}
