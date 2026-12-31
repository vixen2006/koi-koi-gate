package dev.koikoi.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import dev.koikoi.gateway.challenge.ChallengeResponse;
import dev.koikoi.gateway.challenge.ChallengeService;
import dev.koikoi.gateway.challenge.ChallengeState;
import dev.koikoi.gateway.challenge.ChallengeStatus;
import dev.koikoi.gateway.challenge.PointerEvent;
import dev.koikoi.gateway.challenge.SolveOutcome;
import dev.koikoi.gateway.challenge.SolveRequest;
import dev.koikoi.gateway.challenge.SolveResponse;
import dev.koikoi.gateway.logging.DecisionLogClient;
import dev.koikoi.gateway.traffic.RedisTrafficRecorder;
import dev.koikoi.gateway.traffic.TrafficEvent;
import dev.koikoi.gateway.traffic.TrafficScope;
import dev.koikoi.gateway.traffic.TrafficSignals;
import dev.koikoi.gateway.traffic.TrafficSnapshot;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayRoutingTest {

    private static final HttpServer UPSTREAM = startUpstream();

    @LocalServerPort
    private int gatewayPort;

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private RedisTrafficRecorder trafficRecorder;

    @MockitoBean
    private ChallengeService challengeService;

    @MockitoBean
    private DecisionLogClient decisionLogClient;

    @BeforeEach
    void mockTrafficRecorder() {
        TrafficSignals signals = new TrafficSignals(1, 0, 0, 0, 1, 1, 1, 5, 0, 0, 0);
        when(trafficRecorder.record(any()))
                .thenReturn(Mono.just(new TrafficSnapshot(0, Map.of(TrafficScope.IP, signals))));
        when(decisionLogClient.record(any())).thenReturn(Mono.empty());
    }

    @DynamicPropertySource
    static void configureUpstream(DynamicPropertyRegistry registry) {
        registry.add(
                "koikoi.demo-api-url",
                () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
        registry.add("koikoi.tokens.signing-secret", () -> "gateway-routing-test-signing-secret-at-least-32");
        registry.add("koikoi.decision-logs.internal-token", () -> "gateway-routing-test-internal-token-at-least-32");
    }

    @AfterAll
    static void stopUpstream() {
        UPSTREAM.stop(0);
    }

    @Test
    void forwardsApiRequestsToDemoApi() {
        webTestClient.get()
                .uri("http://localhost:" + gatewayPort + "/api/v1/ping")
                .header("X-Forwarded-For", "198.51.100.99")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertThat(body).isEqualTo("demo-api-response"));

        var event = org.mockito.ArgumentCaptor.forClass(TrafficEvent.class);
        verify(trafficRecorder).record(event.capture());
        assertThat(event.getValue().clientIp()).isNotEqualTo("198.51.100.99");
    }

    @Test
    void forwardsDashboardApiRequestsToDemoApi() {
        webTestClient.get()
                .uri("http://localhost:" + gatewayPort + "/dashboard-api/decision-logs")
                .header("Authorization", "Bearer dashboard-read-token")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertThat(body).isEqualTo("demo-api-response"));
    }

    @Test
    void returnsContractCompatibleChallengeForSuspiciousApiRequest() {
        TrafficSignals suspiciousSignals =
                new TrafficSignals(10, 9, 100, 0, 1, 0, 0, 1, 100, 100, 0);
        when(trafficRecorder.record(any()))
                .thenReturn(Mono.just(new TrafficSnapshot(
                        0,
                        Map.of(TrafficScope.IP, suspiciousSignals))));
        String challengeId = "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122";
        when(challengeService.issue(any(), org.mockito.ArgumentMatchers.eq(2), anyString()))
                .thenReturn(Mono.just(new ChallengeResponse(
                        challengeId,
                        0.675,
                        List.of(
                                "Request timing is unusually regular",
                                "Requests are arriving unusually quickly",
                                "Browser language or user-agent headers are missing"),
                        "/_koi/")));

        webTestClient.get()
                .uri("http://localhost:" + gatewayPort + "/api/v1/ping")
                .exchange()
                .expectStatus().isEqualTo(429)
                .expectHeader().valueEquals("X-KoiKoi-Challenge", challengeId)
                .expectHeader().exists("Set-Cookie")
                .expectHeader().contentTypeCompatibleWith(org.springframework.http.MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.challengeId").isEqualTo(challengeId)
                .jsonPath("$.botScore").isEqualTo(0.675)
                .jsonPath("$.reasons.length()").isEqualTo(3)
                .jsonPath("$.game").isEqualTo("/_koi/")
                .jsonPath("$.seed").doesNotExist();
    }

    @Test
    void returnsActiveChallengeStateAndGoneForExpiredState() {
        String challengeId = "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122";
        ChallengeState activeState = new ChallengeState(
                challengeId,
                ChallengeStatus.ACTIVE,
                1,
                3,
                Instant.now().plusSeconds(600),
                814329,
                Instant.now(),
                0);
        when(challengeService.find(org.mockito.ArgumentMatchers.eq(challengeId), anyString()))
                .thenReturn(Mono.just(activeState));

        webTestClient.get()
                .uri("http://localhost:" + gatewayPort + "/_koi/challenges/" + challengeId)
                .header("X-KoiKoi-Session", "routing-test-session")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(challengeId)
                .jsonPath("$.status").isEqualTo("ACTIVE")
                .jsonPath("$.roundCount").isEqualTo(3)
                .jsonPath("$.seed").isEqualTo(814329)
                .jsonPath("$.attemptsUsed").isEqualTo(0)
                .jsonPath("$.roundStartedAt").exists()
                .jsonPath("$.bindingHash").doesNotExist()
                .jsonPath("$.botScore").doesNotExist();

        ChallengeState expiredState = new ChallengeState(
                challengeId,
                ChallengeStatus.ACTIVE,
                1,
                3,
                Instant.now().minusSeconds(1),
                814329,
                Instant.now().minusSeconds(1),
                0);
        when(challengeService.find(org.mockito.ArgumentMatchers.eq(challengeId), anyString()))
                .thenReturn(Mono.just(expiredState));

        webTestClient.get()
                .uri("http://localhost:" + gatewayPort + "/_koi/challenges/" + challengeId)
                .header("X-KoiKoi-Session", "routing-test-session")
                .exchange()
                .expectStatus().isEqualTo(410);
    }

    @Test
    void submitsPointerReplayForServerVerification() {
        String challengeId = "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122";
        SolveRequest request = new SolveRequest(
                1,
                "mouse",
                List.of(
                        new PointerEvent(0, 500.0, 172.0, "pointerdown", "mouse"),
                        new PointerEvent(500, 208.0, 342.0, "pointerup", "mouse")));
        when(challengeService.solve(anyString(), any(SolveRequest.class), anyString()))
                .thenReturn(Mono.just(new SolveOutcome(
                        new SolveResponse(true, false, 1, 2, 3, Instant.now()),
                        org.springframework.http.HttpStatus.OK)));

        webTestClient.post()
                .uri("http://localhost:" + gatewayPort + "/_koi/challenges/" + challengeId + "/solve")
                .header("X-KoiKoi-Session", "routing-test-session")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.solved").isEqualTo(true)
                .jsonPath("$.complete").isEqualTo(false)
                .jsonPath("$.round").isEqualTo(1)
                .jsonPath("$.roundsRemaining").isEqualTo(2)
                .jsonPath("$.attemptsRemaining").isEqualTo(3);
    }

    @Test
    void returnsThePassTokenOnlyAfterCompletingTheChallenge() {
        String challengeId = "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122";
        String token = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJiaW5kaW5nIn0.signature";
        SolveRequest request = new SolveRequest(
                2,
                "mouse",
                List.of(
                        new PointerEvent(0, 500.0, 172.0, "pointerdown", "mouse"),
                        new PointerEvent(500, 208.0, 342.0, "pointerup", "mouse")));
        when(challengeService.solve(anyString(), any(SolveRequest.class), anyString()))
                .thenReturn(Mono.just(new SolveOutcome(
                        new SolveResponse(
                                true,
                                true,
                                2,
                                0,
                                0,
                                Instant.now(),
                                0.74,
                                List.of("Short request gaps"),
                                token,
                                600),
                        org.springframework.http.HttpStatus.OK)));

        webTestClient.post()
                .uri("http://localhost:" + gatewayPort + "/_koi/challenges/" + challengeId + "/solve")
                .header("X-KoiKoi-Session", "routing-test-session")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody()
                .jsonPath("$.complete").isEqualTo(true)
                .jsonPath("$.token").isEqualTo(token)
                .jsonPath("$.botScore").isEqualTo(0.74)
                .jsonPath("$.reasons[0]").isEqualTo("Short request gaps")
                .jsonPath("$.expiresIn").isEqualTo(600);
    }

    @Test
    void servesTheBuiltCanvasGameFromTheGateway() {
        webTestClient.get()
                .uri("http://localhost:" + gatewayPort + "/_koi/")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(org.springframework.http.MediaType.TEXT_HTML)
                .expectBody(String.class)
                .value(body -> assertThat(body)
                        .contains("Match the Month")
                        .contains("/_koi/assets/"));
    }

    @Test
    void servesTheBuiltDecisionDashboardFromTheGateway() {
        webTestClient.get()
                .uri("http://localhost:" + gatewayPort + "/dashboard/")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(org.springframework.http.MediaType.TEXT_HTML)
                .expectBody(String.class)
                .value(body -> assertThat(body)
                        .contains("Decision dashboard")
                        .contains("/dashboard/assets/"));
    }

    private static HttpServer startUpstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api", exchange -> {
                byte[] response = "demo-api-response".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(response);
                }
            });
            server.createContext("/dashboard-api", exchange -> {
                byte[] response = "demo-api-response".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(response);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
