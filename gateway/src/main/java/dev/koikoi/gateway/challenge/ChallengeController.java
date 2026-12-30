package dev.koikoi.gateway.challenge;

import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/_koi/challenges")
public class ChallengeController {

    private final ChallengeService challengeService;

    public ChallengeController(ChallengeService challengeService) {
        this.challengeService = challengeService;
    }

    @GetMapping("/{challengeId}")
    public Mono<ResponseEntity<ChallengeState>> getChallenge(@PathVariable String challengeId) {
        return challengeService.find(challengeId)
                .map(state -> state.status() != ChallengeStatus.ACTIVE
                        || !state.expiresAt().isAfter(Instant.now())
                        ? ResponseEntity.status(HttpStatus.GONE).<ChallengeState>build()
                        : ResponseEntity.ok(state))
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping("/{challengeId}/solve")
    public Mono<ResponseEntity<SolveResponse>> solveChallenge(
            @PathVariable String challengeId,
            @RequestBody SolveRequest request) {
        return challengeService.solve(challengeId, request)
                .map(outcome -> ResponseEntity.status(outcome.status()).body(outcome.response()));
    }
}
