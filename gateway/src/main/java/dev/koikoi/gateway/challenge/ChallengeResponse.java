package dev.koikoi.gateway.challenge;

import java.util.List;

public record ChallengeResponse(
        String challengeId,
        double botScore,
        List<String> reasons,
        String game) {

    public ChallengeResponse {
        if (challengeId == null || challengeId.isBlank()) {
            throw new IllegalArgumentException("Challenge ID is required");
        }
        if (!Double.isFinite(botScore) || botScore < 0 || botScore > 1) {
            throw new IllegalArgumentException("Bot score must be between 0 and 1");
        }
        reasons = List.copyOf(reasons);
        if (reasons.isEmpty() || reasons.size() > 3) {
            throw new IllegalArgumentException("Challenge response requires one to three reasons");
        }
        if (game == null || game.isBlank()) {
            throw new IllegalArgumentException("Game path is required");
        }
    }
}
