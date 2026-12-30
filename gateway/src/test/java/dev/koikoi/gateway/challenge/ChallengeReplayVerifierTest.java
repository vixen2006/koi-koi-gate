package dev.koikoi.gateway.challenge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ChallengeReplayVerifierTest {

    private final ChallengeReplayVerifier verifier = new ChallengeReplayVerifier();
    private final Instant roundStartedAt = Instant.parse("2026-12-31T00:00:00Z");

    @Test
    void acceptsAReplayThatSelectsTheServerGeneratedMatchingCard() {
        SolveRequest request = new SolveRequest(
                1,
                "mouse",
                List.of(
                        new PointerEvent(0, 730.0, 435.0, "pointerdown", "mouse"),
                        new PointerEvent(500, 470.0, 388.0, "pointermove", "mouse"),
                        new PointerEvent(1_000, 207.0, 342.0, "pointerup", "mouse")));

        ChallengeReplayVerifier.Verification result = verifier.verify(
                814329,
                1,
                roundStartedAt,
                roundStartedAt.plusSeconds(1),
                request);

        assertThat(result.solved()).isTrue();
    }

    @Test
    void rejectsAReplayThatSelectsTheWrongCardEvenWhenItClaimsTheTarget() {
        SolveRequest request = new SolveRequest(
                1,
                "mouse",
                List.of(
                        new PointerEvent(0, 495.0, 172.0, "pointerdown", "mouse"),
                        new PointerEvent(500, 350.0, 250.0, "pointermove", "mouse"),
                        new PointerEvent(1_000, 207.0, 342.0, "pointerup", "mouse")));

        ChallengeReplayVerifier.Verification result = verifier.verify(
                814329,
                1,
                roundStartedAt,
                roundStartedAt.plusSeconds(1),
                request);

        assertThat(result.solved()).isFalse();
    }

    @Test
    void rejectsNonMonotonicPointerTimestamps() {
        SolveRequest request = new SolveRequest(
                1,
                "mouse",
                List.of(
                        new PointerEvent(0, 730.0, 435.0, "pointerdown", "mouse"),
                        new PointerEvent(10, 729.0, 434.0, "pointermove", "mouse"),
                        new PointerEvent(5, 207.0, 342.0, "pointerup", "mouse")));

        assertThatThrownBy(() -> verifier.verify(
                        814329,
                        1,
                        roundStartedAt,
                        roundStartedAt.plusSeconds(1),
                        request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("out of order");
    }

    @Test
    void rejectsTeleportLikePointerMovement() {
        SolveRequest request = new SolveRequest(
                1,
                "mouse",
                List.of(
                        new PointerEvent(0, 730.0, 435.0, "pointerdown", "mouse"),
                        new PointerEvent(10, 300.0, 300.0, "pointermove", "mouse"),
                        new PointerEvent(1_000, 207.0, 342.0, "pointerup", "mouse")));

        assertThatThrownBy(() -> verifier.verify(
                        814329,
                        1,
                        roundStartedAt,
                        roundStartedAt.plusSeconds(1),
                        request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("speed limit");
    }

    @Test
    void rejectsEventsAfterTheRoundTimeout() {
        SolveRequest request = new SolveRequest(
                1,
                "mouse",
                List.of(
                        new PointerEvent(0, 730.0, 435.0, "pointerdown", "mouse"),
                        new PointerEvent(15_000, 207.0, 342.0, "pointerup", "mouse")));

        assertThatThrownBy(() -> verifier.verify(
                        814329,
                        1,
                        roundStartedAt,
                        roundStartedAt.plusSeconds(18),
                        request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("time limit");
    }
}
