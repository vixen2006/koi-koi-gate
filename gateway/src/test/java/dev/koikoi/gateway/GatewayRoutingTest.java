package dev.koikoi.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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

    @BeforeEach
    void mockTrafficRecorder() {
        TrafficSignals signals = new TrafficSignals(1, 0, 0, 0, 1, 1, 1, 5, 0, 0, 0);
        when(trafficRecorder.record(any()))
                .thenReturn(Mono.just(new TrafficSnapshot(0, Map.of(TrafficScope.IP, signals))));
    }

    @DynamicPropertySource
    static void configureUpstream(DynamicPropertyRegistry registry) {
        registry.add(
                "koikoi.demo-api-url",
                () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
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
            server.start();
            return server;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
