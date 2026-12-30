package dev.koikoi.gateway.challenge;

import java.time.Instant;
import java.util.UUID;

public record ChallengeState(
        String id,
        ChallengeStatus status,
        int round,
        int roundCount,
        Instant expiresAt,
        int seed,
        Instant roundStartedAt,
        int attemptsUsed) {

    public ChallengeState {
        try {
            UUID.fromString(id);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new IllegalArgumentException("Challenge ID must be a UUID", exception);
        }
        if (status == null
                || round < 1
                || (roundCount != 2 && roundCount != 3)
                || round > roundCount) {
            throw new IllegalArgumentException("Challenge state is invalid");
        }
        if (expiresAt == null || seed < 0 || attemptsUsed < 0) {
            throw new IllegalArgumentException("Challenge expiry, seed, and attempts must be valid");
        }
    }
}
