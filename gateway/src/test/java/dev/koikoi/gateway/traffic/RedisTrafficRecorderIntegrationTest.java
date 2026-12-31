package dev.koikoi.gateway.traffic;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class RedisTrafficRecorderIntegrationTest {

    @Container
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
                    .withExposedPorts(6379);

    @Autowired
    private ReactiveStringRedisTemplate redisTemplate;

    @Autowired
    private RedisTrafficRecorder firstGatewayRecorder;

    private LettuceConnectionFactory secondGatewayConnectionFactory;
    private RedisTrafficRecorder secondGatewayRecorder;

    @DynamicPropertySource
    static void configureRedis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
        registry.add("koikoi.traffic.hash-secret", () -> "test-only-hmac-secret");
        registry.add(
                "koikoi.tokens.signing-secret",
                () -> "redis-integration-test-signing-secret-at-least-32");
    }

    @BeforeEach
    void createSecondGatewayClient() {
        secondGatewayConnectionFactory = new LettuceConnectionFactory(
                REDIS.getHost(),
                REDIS.getFirstMappedPort());
        secondGatewayConnectionFactory.afterPropertiesSet();
        var secondGatewayRedisTemplate =
                new ReactiveStringRedisTemplate(secondGatewayConnectionFactory);
        secondGatewayRecorder =
                new RedisTrafficRecorder(secondGatewayRedisTemplate, 60, 0.2, "test-only-hmac-secret");
    }

    @AfterEach
    void closeSecondGatewayClient() {
        secondGatewayConnectionFactory.destroy();
    }

    @Test
    void recordsAtomicCountersAcrossIndependentRecorderInstances() {
        String sessionId = UUID.randomUUID().toString();
        String apiKey = "test-" + UUID.randomUUID();

        Flux.range(0, 200)
                .flatMap(index -> {
                    RedisTrafficRecorder recorder =
                            index % 2 == 0 ? firstGatewayRecorder : secondGatewayRecorder;
                    String path = index % 2 == 0
                            ? "/api/v1/trains/123"
                            : "/api/v1/challenges/9c9597c0-b5fd-4dd0-a229-f4c23f42ab61";
                    return recorder.record(new TrafficEvent(
                            "198.51.100.27",
                            sessionId,
                            apiKey,
                            path,
                            true,
                            index % 3 == 0,
                            7)).then();
                }, 32)
                .blockLast(Duration.ofSeconds(30));

        TrafficSnapshot snapshot = firstGatewayRecorder.record(new TrafficEvent(
                        "198.51.100.27",
                        sessionId,
                        apiKey,
                        "/api/v1/trains/456",
                        true,
                        true,
                        7))
                .block(Duration.ofSeconds(5));

        assertThat(snapshot).isNotNull();
        for (TrafficScope scope : TrafficScope.values()) {
            TrafficSignals signals = snapshot.scopes().get(scope);
            assertThat(signals).isNotNull();
            assertThat(signals.requestCount()).isEqualTo(201);
            assertThat(signals.gapSamples()).isEqualTo(200);
            assertThat(signals.pathDiversity()).isEqualTo(2);
            assertThat(signals.userAgentPresentRate()).isEqualTo(1.0);
            assertThat(signals.ewmaGapMillis()).isGreaterThanOrEqualTo(0);
            assertThat(signals.lastGapMillis()).isGreaterThanOrEqualTo(0);
            assertThat(signals.lastGapZScore()).isBetween(-8.0, 8.0);
        }

        var keys = redisTemplate.keys("koikoi:traffic:*")
                .collectList()
                .block(Duration.ofSeconds(5));
        assertThat(keys).hasSize(6);
        var expirations = Flux.fromIterable(keys)
                .flatMap(redisTemplate::getExpire)
                .collectList()
                .block(Duration.ofSeconds(5));
        assertThat(expirations).allMatch(ttl -> !ttl.isNegative() && !ttl.isZero());
    }
}
