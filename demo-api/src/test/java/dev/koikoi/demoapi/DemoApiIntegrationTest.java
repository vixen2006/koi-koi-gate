package dev.koikoi.demoapi;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Time;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import dev.koikoi.demoapi.decisions.DecisionLogAnonymizationJob;
import dev.koikoi.demoapi.decisions.DecisionLogRequest;
import dev.koikoi.demoapi.decisions.DecisionLogService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DemoApiIntegrationTest {

    private static final String INTERNAL_TOKEN =
            "demo-api-integration-test-internal-token-at-least-32";
    private static final String DASHBOARD_TOKEN =
            "demo-api-integration-test-dashboard-token-at-least-32";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("koikoi_test")
                    .withUsername("koikoi")
                    .withPassword("test-password");

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DecisionLogService decisionLogService;

    @Autowired
    private DecisionLogAnonymizationJob decisionLogAnonymizationJob;

    @DynamicPropertySource
    static void configureDataSource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add(
                "koikoi.decision-logs.internal-token",
                () -> INTERNAL_TOKEN);
        registry.add("koikoi.decision-logs.identity-retention", () -> "P30D");
        registry.add("koikoi.dashboard.api-token", () -> DASHBOARD_TOKEN);
    }

    @Test
    void migratesDatabaseAndServesPing() {
        var response = restTemplate.getForEntity("/api/v1/ping", PingResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeaders().getFirst("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getBody())
                .satisfies(body -> {
                    assertThat(body.service()).isEqualTo("demo-api");
                    assertThat(body.status()).isEqualTo("UP");
                    assertThat(body.database()).isEqualTo("ready");
                });
    }

    @Test
    void persistsSanitizedDecisionLogRecords() {
        var decision = new dev.koikoi.demoapi.decisions.DecisionLogRequest(
                UUID.randomUUID(),
                java.time.Instant.now(),
                "198.51.100.27",
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                null,
                0.74,
                "CHALLENGE",
                List.of("Short request gaps"),
                "RULES",
                null);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Gateway-Internal-Token", INTERNAL_TOKEN);

        var response = restTemplate.postForEntity(
                "/_internal/decision-logs",
                new HttpEntity<>(decision, headers),
                Void.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM decision_logs WHERE decision_id = ?",
                Integer.class,
                decision.decisionId())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT top_reasons::text FROM decision_logs WHERE decision_id = ?",
                String.class,
                decision.decisionId())).isEqualTo("[\"Short request gaps\"]");
    }

    @Test
    void anonymizesExpiredDecisionIdentityButKeepsAnalytics() {
        UUID expiredDecisionId = UUID.randomUUID();
        UUID recentDecisionId = UUID.randomUUID();
        Instant now = Instant.now();
        decisionLogService.save(new DecisionLogRequest(
                expiredDecisionId,
                now.minus(Duration.ofDays(31)),
                "198.51.100.27",
                "1".repeat(64),
                "2".repeat(64),
                0.74,
                "CHALLENGE",
                List.of("Short request gaps"),
                "RULES",
                null));
        decisionLogService.save(new DecisionLogRequest(
                recentDecisionId,
                now.minus(Duration.ofDays(29)),
                "198.51.100.28",
                "3".repeat(64),
                "4".repeat(64),
                0.42,
                "CHALLENGE",
                List.of("Low path diversity"),
                "RULES",
                null));

        decisionLogAnonymizationJob.anonymizeExpiredLogs();

        assertThat(jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM decision_logs
                WHERE decision_id = ?
                  AND client_ip IS NULL AND session_id IS NULL AND api_key_id IS NULL
                  AND bot_score = 0.74 AND verdict = 'CHALLENGE'
                """,
                Integer.class,
                expiredDecisionId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM decision_logs
                WHERE decision_id = ?
                  AND client_ip IS NOT NULL AND session_id IS NOT NULL AND api_key_id IS NOT NULL
                """,
                Integer.class,
                recentDecisionId)).isEqualTo(1);
    }

    @Test
    void exposesRecentDecisionLogsWithoutIdentityFingerprintsToDashboard() throws Exception {
        var decision = new dev.koikoi.demoapi.decisions.DecisionLogRequest(
                UUID.randomUUID(),
                java.time.Instant.now(),
                "198.51.100.27",
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "a".repeat(64),
                0.74,
                "CHALLENGE",
                List.of("Short request gaps"),
                "RULES",
                null);
        HttpHeaders writeHeaders = new HttpHeaders();
        writeHeaders.setContentType(MediaType.APPLICATION_JSON);
        writeHeaders.set("X-Gateway-Internal-Token", INTERNAL_TOKEN);
        var writeResponse = restTemplate.postForEntity(
                "/_internal/decision-logs",
                new HttpEntity<>(decision, writeHeaders),
                Void.class);
        assertThat(writeResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        HttpHeaders readHeaders = new HttpHeaders();
        readHeaders.setBearerAuth(DASHBOARD_TOKEN);
        var dashboardResponse = restTemplate.exchange(
                "/dashboard-api/decision-logs?limit=10",
                org.springframework.http.HttpMethod.GET,
                new HttpEntity<>(readHeaders),
                JsonNode.class);

        assertThat(dashboardResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode dashboard = dashboardResponse.getBody();
        assertThat(dashboard).isNotNull();
        assertThat(dashboard.path("totalDecisions").asLong()).isGreaterThanOrEqualTo(1);
        JsonNode loggedDecision = dashboard.path("recentDecisions").findValue("decisionId");
        assertThat(loggedDecision.asText()).isEqualTo(decision.decisionId().toString());
        assertThat(dashboard.toString())
                .doesNotContain("198.51.100.27")
                .doesNotContain(decision.sessionId())
                .doesNotContain("a".repeat(64));
    }

    @Test
    void filtersDashboardTotalsAndRecentRowsByTimeRange() throws Exception {
        UUID expiredDecisionId = UUID.randomUUID();
        UUID recentDecisionId = UUID.randomUUID();
        Instant now = Instant.now();
        long recentTotalBefore = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM decision_logs WHERE timestamp >= ?",
                Long.class,
                java.sql.Timestamp.from(now.minus(Duration.ofDays(7))));
        long allTimeTotalBefore = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM decision_logs",
                Long.class);

        try {
            decisionLogService.save(new DecisionLogRequest(
                    expiredDecisionId,
                    now.minus(Duration.ofDays(8)),
                    "198.51.100.31",
                    "5".repeat(64),
                    null,
                    0.83,
                    "CHALLENGE",
                    List.of("Older sample"),
                    "RULES",
                    null));
            decisionLogService.save(new DecisionLogRequest(
                    recentDecisionId,
                    now.minusSeconds(1),
                    "198.51.100.32",
                    "6".repeat(64),
                    null,
                    0.21,
                    "PASS",
                    List.of(),
                    "RULES",
                    null));

            HttpHeaders readHeaders = new HttpHeaders();
            readHeaders.setBearerAuth(DASHBOARD_TOKEN);
            HttpEntity<Void> request = new HttpEntity<>(readHeaders);
            var recentResponse = restTemplate.exchange(
                    "/dashboard-api/decision-logs?limit=10&range=LAST_7_DAYS",
                    org.springframework.http.HttpMethod.GET,
                    request,
                    JsonNode.class);
            var allTimeResponse = restTemplate.exchange(
                    "/dashboard-api/decision-logs?limit=10",
                    org.springframework.http.HttpMethod.GET,
                    request,
                    JsonNode.class);
            var csvResponse = restTemplate.exchange(
                    "/dashboard-api/decision-logs/export.csv?limit=1000&range=LAST_7_DAYS",
                    org.springframework.http.HttpMethod.GET,
                    request,
                    String.class);

            assertThat(recentResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(recentResponse.getBody()).isNotNull();
            assertThat(recentResponse.getBody().path("totalDecisions").asLong())
                    .isEqualTo(recentTotalBefore + 1);
            assertThat(recentResponse.getBody().path("recentDecisions").toString())
                    .contains(recentDecisionId.toString())
                    .doesNotContain(expiredDecisionId.toString());
            assertThat(recentResponse.getBody().path("trendPoints").isArray()).isTrue();
            assertThat(recentResponse.getBody().path("trendPoints").toString())
                    .doesNotContain("198.51.")
                    .doesNotContain("sessionId")
                    .doesNotContain("apiKeyId");
            assertThat(allTimeResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(allTimeResponse.getBody()).isNotNull();
            assertThat(allTimeResponse.getBody().path("totalDecisions").asLong())
                    .isEqualTo(allTimeTotalBefore + 2);
            assertThat(csvResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(csvResponse.getHeaders().getContentType().toString())
                    .startsWith("text/csv");
            assertThat(csvResponse.getHeaders().getCacheControl()).isEqualTo("no-store");
            assertThat(csvResponse.getBody())
                    .isNotNull()
                    .startsWith("decision_id,timestamp,bot_score,verdict,top_reasons,decider,model_version\n")
                    .contains(recentDecisionId.toString())
                    .doesNotContain(expiredDecisionId.toString())
                    .doesNotContain("198.51.100.31")
                    .doesNotContain("198.51.100.32");

            var invalidRangeResponse = restTemplate.exchange(
                    "/dashboard-api/decision-logs?limit=10&range=UNSUPPORTED",
                    org.springframework.http.HttpMethod.GET,
                    request,
                    JsonNode.class);
            assertThat(invalidRangeResponse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        } finally {
            jdbcTemplate.update(
                    "DELETE FROM decision_logs WHERE decision_id IN (?, ?)",
                    expiredDecisionId,
                    recentDecisionId);
        }
    }

    @Test
    void searchesSeededTrainsByRoute() throws Exception {
        var response = restTemplate.getForEntity(
                "/api/v1/trains?from=Pune&to=Mumbai",
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode trains = objectMapper.readTree(response.getBody());
        assertThat(trains.size()).isEqualTo(2);
        assertThat(trains.findValuesAsText("trainId")).containsExactly("KK101", "KK102");
    }

    @Test
    void returnsMockLoginAndOtpAcknowledgementsWithoutEchoingSecrets() throws Exception {
        var login = restTemplate.postForEntity(
                "/api/v1/auth/login",
                Map.of("username", "demo", "password", "not-returned"),
                String.class);
        var otp = restTemplate.postForEntity(
                "/api/v1/otp/send",
                Map.of("email", "demo@example.test"),
                String.class);

        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(login.getBody()).doesNotContain("not-returned");
        assertThat(objectMapper.readTree(login.getBody()).path("mode").asText()).isEqualTo("mock");
        assertThat(otp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(otp.getBody()).path("delivery").asText()).isEqualTo("mock");
    }

    @Test
    void concurrentBookingsNeverOversell() throws Exception {
        String trainId = "TEST" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        jdbcTemplate.update(
                """
                INSERT INTO trains (
                    train_id, train_name, origin, destination, departure_time,
                    available_seats, total_seats
                ) VALUES (?, 'Concurrency Test', 'Test Origin', 'Test Destination', ?, 2, 2)
                """,
                trainId,
                Time.valueOf(LocalTime.NOON));

        int requestCount = 12;
        var executor = Executors.newFixedThreadPool(requestCount);
        var ready = new CountDownLatch(requestCount);
        var start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();

        try {
            for (int index = 0; index < requestCount; index++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting to start booking request");
                    }
                    return restTemplate.postForEntity(
                            "/api/v1/bookings",
                            Map.of("trainId", trainId, "seats", 1),
                            String.class).getStatusCode().value();
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (var result : results) {
                statuses.add(result.get(20, TimeUnit.SECONDS));
            }

            assertThat(statuses.stream().filter(status -> status == HttpStatus.CREATED.value()).count())
                    .isEqualTo(2);
            assertThat(statuses.stream().filter(status -> status == HttpStatus.CONFLICT.value()).count())
                    .isEqualTo(requestCount - 2);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT available_seats FROM trains WHERE train_id = ?",
                    Integer.class,
                    trainId)).isZero();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM bookings WHERE train_id = ?",
                    Integer.class,
                    trainId)).isEqualTo(2);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    record PingResponse(String service, String status, String database) {
    }
}
