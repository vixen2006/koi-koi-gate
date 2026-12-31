package dev.koikoi.gateway.logging;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;
import reactor.core.publisher.Mono;

@Component
public class DecisionLogClient {

    private final WebClient webClient;
    private final String internalToken;

    public DecisionLogClient(
            @Value("${koikoi.demo-api-url}") String demoApiUrl,
            @Value("${koikoi.decision-logs.internal-token}") String internalToken) {
        if (!StringUtils.hasText(demoApiUrl)) {
            throw new IllegalArgumentException("Demo API URL must be configured for decision logging");
        }
        if (!StringUtils.hasText(internalToken)
                || internalToken.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("Decision-log internal token must contain at least 32 bytes");
        }
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 1_000)
                .responseTimeout(Duration.ofSeconds(2));
        webClient = WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .baseUrl(demoApiUrl)
                .build();
        this.internalToken = internalToken;
    }

    public Mono<Void> record(DecisionLogRecord record) {
        return webClient.post()
                .uri("/_internal/decision-logs")
                .header("X-Gateway-Internal-Token", internalToken)
                .bodyValue(record)
                .retrieve()
                .toBodilessEntity()
                .then();
    }
}
