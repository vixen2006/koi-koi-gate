package dev.koikoi.gateway.challenge;

import dev.koikoi.gateway.traffic.ClientIdentityResolver;
import dev.koikoi.gateway.traffic.ResolvedClientIdentity;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/_koi/challenges")
public class ChallengeController {

    private final ChallengeService challengeService;
    private final ClientIdentityResolver clientIdentityResolver;

    public ChallengeController(
            ChallengeService challengeService,
            ClientIdentityResolver clientIdentityResolver) {
        this.challengeService = challengeService;
        this.clientIdentityResolver = clientIdentityResolver;
    }

    @GetMapping("/{challengeId}")
    public Mono<ResponseEntity<ChallengeStateResponse>> getChallenge(
            @PathVariable String challengeId,
            ServerWebExchange exchange) {
        ResolvedClientIdentity identity = clientIdentityResolver.resolve(exchange.getRequest(), false);
        return challengeService.find(challengeId, identity.bindingHash())
                .map(state -> state.status() != ChallengeStatus.ACTIVE
                        || !state.expiresAt().isAfter(Instant.now())
                        ? ResponseEntity.status(HttpStatus.GONE).<ChallengeStateResponse>build()
                        : ResponseEntity.ok(ChallengeStateResponse.from(state)))
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping("/{challengeId}/solve")
    public Mono<ResponseEntity<SolveResponse>> solveChallenge(
            @PathVariable String challengeId,
            @RequestBody SolveRequest request,
            ServerWebExchange exchange) {
        ResolvedClientIdentity identity = clientIdentityResolver.resolve(exchange.getRequest(), false);
        return challengeService.solve(challengeId, request, identity.bindingHash())
                .map(outcome -> ResponseEntity.status(outcome.status())
                        .header("Cache-Control", "no-store")
                        .body(outcome.response()));
    }
}
