package dev.koikoi.gateway.challenge;

import java.time.Instant;

public record SolveResponse(
        boolean solved,
        boolean complete,
        int round,
        int roundsRemaining,
        int attemptsRemaining,
        Instant roundStartedAt) {
}
