package dev.koikoi.gateway.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.koikoi.gateway.challenge.ChallengeResponse;
import dev.koikoi.gateway.challenge.ChallengeProperties;
import dev.koikoi.gateway.challenge.ChallengeService;
import dev.koikoi.gateway.challenge.PassTokenService;
import dev.koikoi.gateway.challenge.PassTokenProperties;
import dev.koikoi.gateway.logging.DecisionLogClient;
import dev.koikoi.gateway.policy.EscalationPolicy;
import dev.koikoi.gateway.policy.EscalationPolicyProperties;
import dev.koikoi.gateway.policy.TrafficDecision;
import dev.koikoi.gateway.policy.TrafficVerdict;
import dev.koikoi.gateway.scoring.BotScore;
import dev.koikoi.gateway.scoring.BotScoreService;
import dev.koikoi.gateway.scoring.BotScoringProperties;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Mono;

class TrafficSignalsFilterTest {

    @Test
    void attachesScoreAndReasonsToTheExchangeBeforeForwarding() {
        TrafficSignals signals = new TrafficSignals(100, 99, 50, 25, 1, 0, 0, 2, 50, 50, -5);
        TrafficSnapshot snapshot = new TrafficSnapshot(1, Map.of(TrafficScope.IP, signals));
        RedisTrafficRecorder recorder = mock(RedisTrafficRecorder.class);
        ChallengeService challengeService = mock(ChallengeService.class);
        PassTokenService passTokenService = passTokenService();
        when(challengeService.issue(any(), org.mockito.ArgumentMatchers.eq(3), any()))
                .thenReturn(Mono.just(new ChallengeResponse(
                        "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122",
                        0.755,
                        List.of("Requests are arriving unusually quickly"),
                        "/_koi/")));
        when(recorder.record(any())).thenReturn(Mono.just(snapshot));

        TrafficSignalsFilter filter = new TrafficSignalsFilter(
                new ClientIdentityResolver(new ClientIpResolver(""), passTokenService),
                recorder,
                apiKeyService(null),
                allowedApiKeyRateLimiter(),
                decisionLogClient(),
                new BotScoreService(new BotScoringProperties()),
                new EscalationPolicy(new EscalationPolicyProperties()),
                challengeService,
                passTokenService,
                new ChallengeProperties(),
                new ObjectMapper().findAndRegisterModules());
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .build());
        GatewayFilterChain chain = forwardedExchange -> Mono.empty();

        filter.filter(exchange, chain).block(Duration.ofSeconds(1));

        TrafficSnapshot attachedSnapshot =
                exchange.getAttribute(TrafficSignalsFilter.SNAPSHOT_ATTRIBUTE);
        assertThat(attachedSnapshot).isEqualTo(snapshot);
        BotScore score = exchange.getAttribute(TrafficSignalsFilter.BOT_SCORE_ATTRIBUTE);
        assertThat(score).isNotNull();
        assertThat(score.botScore()).isGreaterThan(0.7);
        assertThat(score.topReasons()).hasSize(3);
        TrafficDecision decision =
                exchange.getAttribute(TrafficSignalsFilter.TRAFFIC_DECISION_ATTRIBUTE);
        assertThat(decision).isEqualTo(new TrafficDecision(TrafficVerdict.CHALLENGE, 3));
        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
        assertThat(exchange.getResponse().getHeaders().getFirst("X-KoiKoi-Challenge"))
                .isEqualTo("42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122");
        assertThat(exchange.getResponse().getCookies().getFirst("KOI_SESSION"))
                .isNotNull()
                .satisfies(cookie -> assertThat(cookie.isHttpOnly()).isTrue());
    }

    @Test
    void forwardsProtectedRequestsWithAValidPassToken() {
        PassTokenService passTokenService = mock(PassTokenService.class);
        when(passTokenService.bindingHash("127.0.0.1", "session-1")).thenReturn("binding-1");
        when(passTokenService.consume("valid-token", "binding-1")).thenReturn(Mono.just(true));
        ChallengeService challengeService = mock(ChallengeService.class);
        TrafficSignalsFilter filter = filter(passTokenService, challengeService, plainSignals());
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .header("X-KoiKoi-Session", "session-1")
                        .header("X-KoiKoi-Token", "valid-token")
                        .build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
                    forwarded.set(true);
                    return Mono.empty();
                })
                .block(Duration.ofSeconds(1));

        assertThat(forwarded).isTrue();
        org.mockito.Mockito.verify(passTokenService).consume("valid-token", "binding-1");
        org.mockito.Mockito.verifyNoInteractions(challengeService);
    }

    @Test
    void rejectsInvalidOrReusedPassTokens() {
        PassTokenService passTokenService = mock(PassTokenService.class);
        when(passTokenService.bindingHash("127.0.0.1", "session-1")).thenReturn("binding-1");
        when(passTokenService.consume("reused-token", "binding-1")).thenReturn(Mono.just(false));
        ChallengeService challengeService = mock(ChallengeService.class);
        TrafficSignalsFilter filter = filter(passTokenService, challengeService, plainSignals());
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .header("X-KoiKoi-Session", "session-1")
                        .header("X-KoiKoi-Token", "reused-token")
                        .build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
                    forwarded.set(true);
                    return Mono.empty();
                })
                .block(Duration.ofSeconds(1));

        assertThat(forwarded).isFalse();
        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.UNAUTHORIZED);
        org.mockito.Mockito.verifyNoInteractions(challengeService);
    }

    @Test
    void blocksHighRiskProtectedRequestsWhenConfigured() {
        PassTokenService passTokenService = passTokenService();
        ChallengeService challengeService = mock(ChallengeService.class);
        TrafficSignalsFilter filter = highRiskFilter(
                passTokenService, challengeService, TrafficVerdict.BLOCK);
        MockServerWebExchange exchange = protectedExchange();
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
                    forwarded.set(true);
                    return Mono.empty();
                })
                .block(Duration.ofSeconds(1));

        assertThat(forwarded).isFalse();
        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.FORBIDDEN);
        assertThat(exchange.getResponse().getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(exchange.getResponse().getBodyAsString().block(Duration.ofSeconds(1)))
                .isEqualTo("{\"error\":\"traffic_blocked\"}");
        org.mockito.Mockito.verifyNoInteractions(challengeService);
    }

    @Test
    void throttlesHighRiskProtectedRequestsWithRetryAfter() {
        PassTokenService passTokenService = passTokenService();
        ChallengeService challengeService = mock(ChallengeService.class);
        TrafficSignalsFilter filter = highRiskFilter(
                passTokenService, challengeService, TrafficVerdict.THROTTLE);
        MockServerWebExchange exchange = protectedExchange();
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
                    forwarded.set(true);
                    return Mono.empty();
                })
                .block(Duration.ofSeconds(1));

        assertThat(forwarded).isFalse();
        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
        assertThat(exchange.getResponse().getHeaders().getFirst("Retry-After")).isEqualTo("1");
        assertThat(exchange.getResponse().getBodyAsString().block(Duration.ofSeconds(1)))
                .isEqualTo("{\"error\":\"traffic_throttled\"}");
        org.mockito.Mockito.verifyNoInteractions(challengeService);
    }

    @Test
    void consumesAValidPassTokenBeforeApplyingAHighRiskVerdict() {
        PassTokenService passTokenService = mock(PassTokenService.class);
        when(passTokenService.bindingHash("127.0.0.1", "session-1")).thenReturn("binding-1");
        when(passTokenService.consume("valid-token", "binding-1")).thenReturn(Mono.just(true));
        TrafficSignalsFilter filter = highRiskFilter(
                passTokenService, mock(ChallengeService.class), TrafficVerdict.BLOCK);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .header("X-KoiKoi-Session", "session-1")
                        .header("X-KoiKoi-Token", "valid-token")
                        .build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
                    forwarded.set(true);
                    return Mono.empty();
                })
                .block(Duration.ofSeconds(1));

        assertThat(forwarded).isTrue();
        org.mockito.Mockito.verify(passTokenService).consume("valid-token", "binding-1");
    }

    @Test
    void validApiKeyBypassesChallengeAndStillUsesItsOwnRateLimit() {
        String key = "test-api-key-with-at-least-32-characters";
        ApiKeyService apiKeyService = apiKeyService(key);
        ApiKeyRateLimiter apiKeyRateLimiter = mock(ApiKeyRateLimiter.class);
        when(apiKeyRateLimiter.check(any()))
                .thenReturn(Mono.just(new ApiKeyRateLimitResult(true, 30)));
        ChallengeService challengeService = mock(ChallengeService.class);
        TrafficSignals suspiciousSignals =
                new TrafficSignals(10, 9, 100, 0, 1, 0, 0, 1, 100, 100, 0);
        TrafficSignalsFilter filter = filter(
                passTokenService(),
                challengeService,
                suspiciousSignals,
                apiKeyService,
                apiKeyRateLimiter);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .header("X-KoiKoi-Session", "api-key-session")
                        .header("X-API-Key", key)
                        .build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
                    forwarded.set(true);
                    return Mono.empty();
                })
                .block(Duration.ofSeconds(1));

        assertThat(forwarded).isTrue();
        org.mockito.Mockito.verify(apiKeyRateLimiter)
                .check(apiKeyService.authenticate(key).orElseThrow());
        org.mockito.Mockito.verifyNoInteractions(challengeService);
    }

    @Test
    void rejectsAnOverLimitApiKeyRequestBeforeForwarding() {
        String key = "test-api-key-with-at-least-32-characters";
        ApiKeyService apiKeyService = apiKeyService(key);
        ApiKeyRateLimiter apiKeyRateLimiter = mock(ApiKeyRateLimiter.class);
        when(apiKeyRateLimiter.check(any()))
                .thenReturn(Mono.just(new ApiKeyRateLimitResult(false, 17)));
        TrafficSignalsFilter filter = filter(
                passTokenService(),
                mock(ChallengeService.class),
                plainSignals(),
                apiKeyService,
                apiKeyRateLimiter);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .header("X-API-Key", key)
                        .build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
                    forwarded.set(true);
                    return Mono.empty();
                })
                .block(Duration.ofSeconds(1));

        assertThat(forwarded).isFalse();
        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
        assertThat(exchange.getResponse().getHeaders().getFirst("Retry-After")).isEqualTo("17");
        assertThat(exchange.getResponse().getBodyAsString().block(Duration.ofSeconds(1)))
                .isEqualTo("{\"error\":\"api_key_rate_limit_exceeded\"}");
    }

    @Test
    void invalidApiKeyDoesNotBypassAChallenge() {
        ApiKeyService apiKeyService = apiKeyService("configured-api-key-secret-with-32-bytes");
        ApiKeyRateLimiter apiKeyRateLimiter = mock(ApiKeyRateLimiter.class);
        ChallengeService challengeService = mock(ChallengeService.class);
        when(challengeService.issue(any(), org.mockito.ArgumentMatchers.eq(2), any()))
                .thenReturn(Mono.just(new ChallengeResponse(
                        "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122",
                        0.675,
                        List.of("Request timing is unusually regular"),
                        "/_koi/")));
        TrafficSignals suspiciousSignals =
                new TrafficSignals(10, 9, 100, 0, 1, 0, 0, 1, 100, 100, 0);
        TrafficSignalsFilter filter = filter(
                passTokenService(),
                challengeService,
                suspiciousSignals,
                apiKeyService,
                apiKeyRateLimiter);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .header("X-API-Key", "not-a-configured-api-key")
                        .build());

        filter.filter(exchange, ignored -> Mono.empty()).block(Duration.ofSeconds(1));

        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
        assertThat(exchange.getResponse().getHeaders().getFirst("X-KoiKoi-Challenge"))
                .isEqualTo("42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122");
        org.mockito.Mockito.verifyNoInteractions(apiKeyRateLimiter);
    }

    @Test
    void validApiKeyDoesNotBypassAHighRiskBlock() {
        String key = "test-api-key-with-at-least-32-characters";
        ApiKeyService apiKeyService = apiKeyService(key);
        ApiKeyRateLimiter apiKeyRateLimiter = allowedApiKeyRateLimiter();
        TrafficSignalsFilter filter = highRiskFilter(
                passTokenService(),
                mock(ChallengeService.class),
                TrafficVerdict.BLOCK,
                apiKeyService,
                apiKeyRateLimiter);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .header("X-KoiKoi-Session", "api-key-session")
                        .header("X-API-Key", key)
                        .build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
                    forwarded.set(true);
                    return Mono.empty();
                })
                .block(Duration.ofSeconds(1));

        assertThat(forwarded).isFalse();
        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.FORBIDDEN);
        org.mockito.Mockito.verify(apiKeyRateLimiter)
                .check(apiKeyService.authenticate(key).orElseThrow());
    }

    @Test
    void recordsAChallengeBypassWithoutPersistingRawSessionOrApiKeys() {
        String key = "test-api-key-with-at-least-32-characters";
        String session = "raw-session-secret-for-decision-log-test";
        ApiKeyService apiKeyService = apiKeyService(key);
        ApiKeyRateLimiter apiKeyRateLimiter = allowedApiKeyRateLimiter();
        DecisionLogClient decisionLogClient = decisionLogClient();
        TrafficSignalsFilter filter = filter(
                passTokenService(),
                mock(ChallengeService.class),
                plainSignals(),
                apiKeyService,
                apiKeyRateLimiter,
                decisionLogClient);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .header("X-KoiKoi-Session", session)
                        .header("X-API-Key", key)
                        .build());

        filter.filter(exchange, ignored -> Mono.empty()).block(Duration.ofSeconds(1));

        org.mockito.ArgumentCaptor<dev.koikoi.gateway.logging.DecisionLogRecord> log =
                org.mockito.ArgumentCaptor.forClass(dev.koikoi.gateway.logging.DecisionLogRecord.class);
        org.mockito.Mockito.verify(decisionLogClient).record(log.capture());
        assertThat(log.getValue().verdict()).isEqualTo(TrafficVerdict.PASS);
        assertThat(log.getValue().decider()).isEqualTo("API_KEY");
        assertThat(log.getValue().apiKeyId()).isEqualTo(apiKeyService.authenticate(key).orElseThrow());
        assertThat(log.getValue().sessionId()).isNotEqualTo(session);
        assertThat(log.getValue().toString()).doesNotContain(key, session);
    }

    private static TrafficSignalsFilter filter(
            PassTokenService passTokenService,
            ChallengeService challengeService,
            TrafficSignals signals) {
        return filter(
                passTokenService,
                challengeService,
                signals,
                apiKeyService(null),
                allowedApiKeyRateLimiter());
    }

    private static TrafficSignalsFilter filter(
            PassTokenService passTokenService,
            ChallengeService challengeService,
            TrafficSignals signals,
            ApiKeyService apiKeyService,
            ApiKeyRateLimiter apiKeyRateLimiter) {
        return filter(
                passTokenService,
                challengeService,
                signals,
                apiKeyService,
                apiKeyRateLimiter,
                decisionLogClient());
    }

    private static TrafficSignalsFilter filter(
            PassTokenService passTokenService,
            ChallengeService challengeService,
            TrafficSignals signals,
            ApiKeyService apiKeyService,
            ApiKeyRateLimiter apiKeyRateLimiter,
            DecisionLogClient decisionLogClient) {
        RedisTrafficRecorder recorder = mock(RedisTrafficRecorder.class);
        when(recorder.record(any()))
                .thenReturn(Mono.just(new TrafficSnapshot(0, Map.of(TrafficScope.IP, signals))));
        return new TrafficSignalsFilter(
                new ClientIdentityResolver(new ClientIpResolver(""), passTokenService),
                recorder,
                apiKeyService,
                apiKeyRateLimiter,
                decisionLogClient,
                new BotScoreService(new BotScoringProperties()),
                new EscalationPolicy(new EscalationPolicyProperties()),
                challengeService,
                passTokenService,
                new ChallengeProperties(),
                new ObjectMapper().findAndRegisterModules());
    }

    private static TrafficSignalsFilter highRiskFilter(
            PassTokenService passTokenService,
            ChallengeService challengeService,
            TrafficVerdict highRiskVerdict) {
        return highRiskFilter(
                passTokenService,
                challengeService,
                highRiskVerdict,
                apiKeyService(null),
                allowedApiKeyRateLimiter());
    }

    private static TrafficSignalsFilter highRiskFilter(
            PassTokenService passTokenService,
            ChallengeService challengeService,
            TrafficVerdict highRiskVerdict,
            ApiKeyService apiKeyService,
            ApiKeyRateLimiter apiKeyRateLimiter) {
        RedisTrafficRecorder recorder = mock(RedisTrafficRecorder.class);
        when(recorder.record(any()))
                .thenReturn(Mono.just(new TrafficSnapshot(
                        0, Map.of(TrafficScope.IP, plainSignals()))));
        BotScoreService botScoreService = mock(BotScoreService.class);
        when(botScoreService.score(any()))
                .thenReturn(new BotScore(0.95, List.of("High traffic risk")));
        EscalationPolicyProperties properties = new EscalationPolicyProperties();
        properties.setHighRiskVerdict(highRiskVerdict);
        return new TrafficSignalsFilter(
                new ClientIdentityResolver(new ClientIpResolver(""), passTokenService),
                recorder,
                apiKeyService,
                apiKeyRateLimiter,
                decisionLogClient(),
                botScoreService,
                new EscalationPolicy(properties),
                challengeService,
                passTokenService,
                new ChallengeProperties(),
                new ObjectMapper().findAndRegisterModules());
    }

    private static MockServerWebExchange protectedExchange() {
        return MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ping")
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .header("X-KoiKoi-Session", "session-1")
                        .build());
    }

    private static TrafficSignals plainSignals() {
        return new TrafficSignals(1, 0, 0, 0, 1, 1, 1, 5, 0, 0, 0);
    }

    private static PassTokenService passTokenService() {
        PassTokenProperties properties = new PassTokenProperties();
        properties.setSigningSecret("traffic-filter-test-signing-secret-at-least-32");
        return new PassTokenService(
                mock(ReactiveStringRedisTemplate.class),
                new ObjectMapper().findAndRegisterModules(),
                properties);
    }

    private static ApiKeyService apiKeyService(String apiKey) {
        ApiKeyProperties properties = new ApiKeyProperties();
        if (apiKey != null) {
            properties.setAcceptedKeySha256(sha256(apiKey));
        }
        return new ApiKeyService(properties);
    }

    private static ApiKeyRateLimiter allowedApiKeyRateLimiter() {
        ApiKeyRateLimiter rateLimiter = mock(ApiKeyRateLimiter.class);
        when(rateLimiter.check(any()))
                .thenReturn(Mono.just(new ApiKeyRateLimitResult(true, 60)));
        return rateLimiter;
    }

    private static DecisionLogClient decisionLogClient() {
        DecisionLogClient decisionLogClient = mock(DecisionLogClient.class);
        when(decisionLogClient.record(any())).thenReturn(Mono.empty());
        return decisionLogClient;
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new AssertionError("SHA-256 must be available", exception);
        }
    }
}
