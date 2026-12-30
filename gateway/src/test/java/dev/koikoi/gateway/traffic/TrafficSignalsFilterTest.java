package dev.koikoi.gateway.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.koikoi.gateway.challenge.ChallengeResponse;
import dev.koikoi.gateway.challenge.ChallengeService;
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
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class TrafficSignalsFilterTest {

    @Test
    void attachesScoreAndReasonsToTheExchangeBeforeForwarding() {
        TrafficSignals signals = new TrafficSignals(100, 99, 50, 25, 1, 0, 0, 2, 50, 50, -5);
        TrafficSnapshot snapshot = new TrafficSnapshot(1, Map.of(TrafficScope.IP, signals));
        RedisTrafficRecorder recorder = mock(RedisTrafficRecorder.class);
        ChallengeService challengeService = mock(ChallengeService.class);
        when(challengeService.issue(any(), org.mockito.ArgumentMatchers.eq(3)))
                .thenReturn(Mono.just(new ChallengeResponse(
                        "42a6b5d2-2d8e-4e77-9bf5-4f36f6e8c122",
                        0.755,
                        List.of("Requests are arriving unusually quickly"),
                        "/_koi/")));
        when(recorder.record(any())).thenReturn(Mono.just(snapshot));

        TrafficSignalsFilter filter = new TrafficSignalsFilter(
                new ClientIpResolver(""),
                recorder,
                new BotScoreService(new BotScoringProperties()),
                new EscalationPolicy(new EscalationPolicyProperties()),
                challengeService,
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
    }
}
