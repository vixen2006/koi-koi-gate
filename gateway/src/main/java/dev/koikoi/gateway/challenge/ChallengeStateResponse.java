package dev.koikoi.gateway.challenge;

import java.time.Instant;

public record ChallengeStateResponse(
        String id,
        ChallengeStatus status,
        int round,
        int roundCount,
        Instant expiresAt,
        int seed,
        Instant roundStartedAt,
        int attemptsUsed) {

    static ChallengeStateResponse from(ChallengeState state) {
        return new ChallengeStateResponse(
                state.id(),
                state.status(),
                state.round(),
                state.roundCount(),
                state.expiresAt(),
                state.seed(),
                state.roundStartedAt(),
                state.attemptsUsed());
    }
}
