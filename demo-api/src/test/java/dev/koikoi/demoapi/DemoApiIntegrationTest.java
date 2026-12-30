package dev.koikoi.demoapi;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Time;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DemoApiIntegrationTest {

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

    @DynamicPropertySource
    static void configureDataSource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void migratesDatabaseAndServesPing() {
        var response = restTemplate.getForEntity("/api/v1/ping", PingResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .satisfies(body -> {
                    assertThat(body.service()).isEqualTo("demo-api");
                    assertThat(body.status()).isEqualTo("UP");
                    assertThat(body.database()).isEqualTo("ready");
                });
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
