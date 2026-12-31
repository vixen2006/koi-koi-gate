package dev.koikoi.gateway.logging;

import dev.koikoi.gateway.policy.TrafficVerdict;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DecisionLogRecord(
        UUID decisionId,
        Instant timestamp,
        String clientIp,
        String sessionId,
        String apiKeyId,
        double botScore,
        TrafficVerdict verdict,
        List<String> topReasons,
        String decider,
        String modelVersion) {

    public DecisionLogRecord {
        if (decisionId == null || timestamp == null || sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("Decision ID, timestamp, and session fingerprint are required");
        }
        if (!Double.isFinite(botScore) || botScore < 0 || botScore > 1) {
            throw new IllegalArgumentException("Decision bot score must be between 0 and 1");
        }
        if (verdict == null || decider == null || decider.isBlank()) {
            throw new IllegalArgumentException("Decision verdict and decider are required");
        }
        topReasons = List.copyOf(topReasons);
        if (topReasons.isEmpty() || topReasons.size() > 3
                || topReasons.stream().anyMatch(reason -> reason == null || reason.isBlank() || reason.length() > 200)) {
            throw new IllegalArgumentException("A decision log must contain one to three bounded reasons");
        }
    }
}
