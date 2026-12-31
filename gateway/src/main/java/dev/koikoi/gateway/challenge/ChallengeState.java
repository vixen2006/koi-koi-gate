package dev.koikoi.gateway.challenge;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ChallengeState(
        String id,
        ChallengeStatus status,
        int round,
        int roundCount,
        Instant expiresAt,
        int seed,
        Instant roundStartedAt,
        int attemptsUsed,
        String bindingHash,
        double botScore,
        List<String> reasons) {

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
        if (!Double.isFinite(botScore) || botScore < 0 || botScore > 1) {
            throw new IllegalArgumentException("Challenge bot score must be between 0 and 1");
        }
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
        if (reasons.size() > 3 || reasons.stream().anyMatch(reason -> reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("Challenge reasons must contain at most three non-empty values");
        }
    }

    public ChallengeState(
            String id,
            ChallengeStatus status,
            int round,
            int roundCount,
            Instant expiresAt,
            int seed,
            Instant roundStartedAt,
            int attemptsUsed) {
        this(id, status, round, roundCount, expiresAt, seed, roundStartedAt, attemptsUsed, null, 0, List.of());
    }
}
