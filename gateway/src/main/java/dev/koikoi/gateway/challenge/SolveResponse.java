package dev.koikoi.gateway.challenge;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SolveResponse(
        boolean solved,
        boolean complete,
        int round,
        int roundsRemaining,
        int attemptsRemaining,
        Instant roundStartedAt,
        Double botScore,
        List<String> reasons,
        String token,
        Integer expiresIn) {

    public SolveResponse {
        if (reasons != null) {
            reasons = List.copyOf(reasons);
        }
        if (token == null) {
            if (botScore != null || reasons != null || expiresIn != null) {
                throw new IllegalArgumentException("Pass-token details require a token");
            }
        } else if (!solved
                || !complete
                || botScore == null
                || !Double.isFinite(botScore)
                || botScore < 0
                || botScore > 1
                || reasons == null
                || reasons.isEmpty()
                || reasons.size() > 3
                || reasons.stream().anyMatch(reason -> reason == null || reason.isBlank() || reason.length() > 200)
                || expiresIn == null
                || expiresIn < 1) {
            throw new IllegalArgumentException("Completed challenge pass-token response is invalid");
        }
    }

    public SolveResponse(
            boolean solved,
            boolean complete,
            int round,
            int roundsRemaining,
            int attemptsRemaining,
            Instant roundStartedAt) {
        this(solved, complete, round, roundsRemaining, attemptsRemaining, roundStartedAt, null, null, null, null);
    }
}
