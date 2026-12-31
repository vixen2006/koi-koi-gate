package dev.koikoi.demoapi.decisions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DecisionLogSummary(
        UUID decisionId,
        Instant timestamp,
        double botScore,
        String verdict,
        List<String> topReasons,
        String decider,
        String modelVersion) {

    public DecisionLogSummary {
        topReasons = List.copyOf(topReasons);
    }
}
