package dev.koikoi.gateway.traffic;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.koikoi.gateway.challenge.ChallengeProperties;
import dev.koikoi.gateway.challenge.ChallengeResponse;
import dev.koikoi.gateway.challenge.ChallengeService;
import dev.koikoi.gateway.challenge.PassTokenService;
import dev.koikoi.gateway.logging.DecisionLogClient;
import dev.koikoi.gateway.logging.DecisionLogRecord;
import dev.koikoi.gateway.policy.EscalationPolicy;
import dev.koikoi.gateway.policy.TrafficDecision;
import dev.koikoi.gateway.policy.TrafficVerdict;
import dev.koikoi.gateway.scoring.BotScore;
import dev.koikoi.gateway.scoring.BotScoreService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
public class TrafficSignalsFilter implements GlobalFilter, Ordered {

    public static final String SNAPSHOT_ATTRIBUTE =
            TrafficSignalsFilter.class.getName() + ".snapshot";
    public static final String BOT_SCORE_ATTRIBUTE =
            TrafficSignalsFilter.class.getName() + ".botScore";
    public static final String TRAFFIC_DECISION_ATTRIBUTE =
            TrafficSignalsFilter.class.getName() + ".trafficDecision";

    private final ClientIdentityResolver clientIdentityResolver;
    private final RedisTrafficRecorder trafficRecorder;
    private final ApiKeyService apiKeyService;
    private final ApiKeyRateLimiter apiKeyRateLimiter;
    private final DecisionLogClient decisionLogClient;
    private final BotScoreService botScoreService;
    private final EscalationPolicy escalationPolicy;
    private final ChallengeService challengeService;
    private final PassTokenService passTokenService;
    private final ChallengeProperties challengeProperties;
    private final ObjectMapper objectMapper;

    public TrafficSignalsFilter(
            ClientIdentityResolver clientIdentityResolver,
            RedisTrafficRecorder trafficRecorder,
            ApiKeyService apiKeyService,
            ApiKeyRateLimiter apiKeyRateLimiter,
            DecisionLogClient decisionLogClient,
            BotScoreService botScoreService,
            EscalationPolicy escalationPolicy,
            ChallengeService challengeService,
            PassTokenService passTokenService,
            ChallengeProperties challengeProperties,
            ObjectMapper objectMapper) {
        this.clientIdentityResolver = clientIdentityResolver;
        this.trafficRecorder = trafficRecorder;
        this.apiKeyService = apiKeyService;
        this.apiKeyRateLimiter = apiKeyRateLimiter;
        this.decisionLogClient = decisionLogClient;
        this.botScoreService = botScoreService;
        this.escalationPolicy = escalationPolicy;
        this.challengeService = challengeService;
        this.passTokenService = passTokenService;
        this.challengeProperties = challengeProperties;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var request = exchange.getRequest();
        ResolvedClientIdentity identity = clientIdentityResolver.resolve(request, true);
        String clientIp = identity.clientIp();
        String bindingHash = identity.bindingHash();

        TrafficEvent event = new TrafficEvent(
                clientIp,
                identity.generatedSession() ? null : boundedIdentity(identity.sessionId()),
                boundedIdentity(request.getHeaders().getFirst("X-API-Key")),
                request.getURI().getPath(),
                StringUtils.hasText(request.getHeaders().getFirst("User-Agent")),
                StringUtils.hasText(request.getHeaders().getFirst("Accept-Language")),
                request.getHeaders().size());

        return trafficRecorder.record(event)
                .flatMap(snapshot -> {
                    var ipSignals = snapshot.scopes().get(TrafficScope.IP);
                    if (ipSignals == null) {
                        return Mono.error(new IllegalStateException(
                                "Traffic snapshot is missing its IP-scoped signals"));
                    }
                    BotScore score = botScoreService.score(ipSignals);
                    TrafficDecision decision = escalationPolicy.decide(score);
                    exchange.getAttributes().put(SNAPSHOT_ATTRIBUTE, snapshot);
                    exchange.getAttributes().put(BOT_SCORE_ATTRIBUTE, score);
                    exchange.getAttributes().put(TRAFFIC_DECISION_ATTRIBUTE, decision);
                    boolean protectedApi = isProtectedApiPath(request.getURI().getPath());
                    if (!protectedApi) {
                        return chain.filter(exchange);
                    }
                    String apiKeyFingerprint = apiKeyService
                            .authenticate(request.getHeaders().getFirst("X-API-Key"))
                            .orElse(null);
                    if (apiKeyFingerprint != null) {
                        return apiKeyRateLimiter.check(apiKeyFingerprint)
                                .flatMap(rateLimit -> decisionLogClient.record(
                                                decisionLog(
                                                        identity,
                                                        score,
                                                        decision,
                                                        apiKeyFingerprint,
                                                        rateLimit))
                                        .then(rateLimit.allowed()
                                                ? handleProtectedRequest(
                                                        exchange,
                                                        chain,
                                                        bindingHash,
                                                        score,
                                                        decision,
                                                        identity.issueSessionCookie() ? identity.sessionId() : null,
                                                        true)
                                                : writeError(
                                                        exchange,
                                                        HttpStatus.TOO_MANY_REQUESTS,
                                                        "api_key_rate_limit_exceeded",
                                                        Long.toString(rateLimit.retryAfterSeconds()))));
                    }
                    return decisionLogClient.record(
                                    decisionLog(identity, score, decision, null, null))
                            .then(handleProtectedRequest(
                                    exchange,
                                    chain,
                                    bindingHash,
                                    score,
                                    decision,
                                    identity.issueSessionCookie() ? identity.sessionId() : null,
                                    false));
                });
    }

    private static DecisionLogRecord decisionLog(
            ResolvedClientIdentity identity,
            BotScore score,
            TrafficDecision decision,
            String apiKeyId,
            ApiKeyRateLimitResult apiKeyRateLimit) {
        if (apiKeyRateLimit != null && !apiKeyRateLimit.allowed()) {
            return new DecisionLogRecord(
                    UUID.randomUUID(),
                    Instant.now(),
                    identity.clientIp(),
                    identity.bindingHash(),
                    apiKeyId,
                    score.botScore(),
                    TrafficVerdict.THROTTLE,
                    List.of("API key rate limit exceeded"),
                    "API_KEY",
                    null);
        }
        boolean apiKeyBypass = apiKeyId != null
                && decision.verdict() != TrafficVerdict.BLOCK
                && decision.verdict() != TrafficVerdict.THROTTLE;
        return new DecisionLogRecord(
                UUID.randomUUID(),
                Instant.now(),
                identity.clientIp(),
                identity.bindingHash(),
                apiKeyId,
                score.botScore(),
                apiKeyBypass ? TrafficVerdict.PASS : decision.verdict(),
                score.topReasons(),
                apiKeyBypass ? "API_KEY" : "RULES",
                null);
    }

    private Mono<Void> handleProtectedRequest(
            ServerWebExchange exchange,
            GatewayFilterChain chain,
            String bindingHash,
            BotScore score,
            TrafficDecision decision,
            String sessionId,
            boolean validApiKey) {
        boolean protectedApi = isProtectedApiPath(exchange.getRequest().getURI().getPath());
        if (!protectedApi) {
            return chain.filter(exchange);
        }
        if (validApiKey
                && decision.verdict() != TrafficVerdict.BLOCK
                && decision.verdict() != TrafficVerdict.THROTTLE) {
            return chain.filter(exchange);
        }
        String token = exchange.getRequest().getHeaders().getFirst("X-KoiKoi-Token");
        if (StringUtils.hasText(token)) {
            return passTokenService.consume(token, bindingHash)
                    .flatMap(valid -> valid
                            ? chain.filter(exchange)
                            : writeInvalidPassToken(exchange));
        }
        if (decision.verdict() == TrafficVerdict.BLOCK) {
            return writeError(exchange, HttpStatus.FORBIDDEN, "traffic_blocked", null);
        }
        if (decision.verdict() == TrafficVerdict.THROTTLE) {
            return writeError(exchange, HttpStatus.TOO_MANY_REQUESTS, "traffic_throttled", "1");
        }
        if (decision.verdict() == TrafficVerdict.CHALLENGE) {
            return challengeService.issue(score, decision.challengeRounds(), bindingHash)
                    .flatMap(challenge -> writeChallenge(
                            exchange,
                            challenge,
                            sessionId));
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static String boundedIdentity(String value) {
        return StringUtils.hasText(value) && value.length() <= 256 ? value : null;
    }

    private Mono<Void> writeChallenge(
            ServerWebExchange exchange,
            ChallengeResponse challenge,
            String sessionId) {
        byte[] body;
        try {
            body = objectMapper.writeValueAsBytes(challenge);
        } catch (JsonProcessingException exception) {
            return Mono.error(new IllegalStateException("Could not serialize challenge response", exception));
        }

        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        response.getHeaders().set("X-KoiKoi-Challenge", challenge.challengeId());
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().setCacheControl("no-store");
        if (sessionId != null) {
            response.addCookie(ResponseCookie.from("KOI_SESSION", sessionId)
                    .httpOnly(true)
                    .secure(exchange.getRequest().getSslInfo() != null)
                    .sameSite("Lax")
                    .path("/")
                    .maxAge(challengeProperties.getTtl())
                    .build());
        }
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }

    private Mono<Void> writeInvalidPassToken(ServerWebExchange exchange) {
        return writeError(exchange, HttpStatus.UNAUTHORIZED, "pass_token_invalid", null);
    }

    private Mono<Void> writeError(
            ServerWebExchange exchange,
            HttpStatus status,
            String error,
            String retryAfter) {
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().setCacheControl("no-store");
        if (retryAfter != null) {
            response.getHeaders().set("Retry-After", retryAfter);
        }
        byte[] body = ("{\"error\":\"" + error + "\"}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }

    private static boolean isProtectedApiPath(String path) {
        return "/api/v1".equals(path) || path.startsWith("/api/v1/");
    }
}
