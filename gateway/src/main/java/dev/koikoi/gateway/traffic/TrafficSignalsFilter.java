package dev.koikoi.gateway.traffic;

import java.net.InetSocketAddress;
import org.springframework.core.Ordered;
import org.springframework.http.HttpCookie;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import reactor.core.publisher.Mono;

@Component
public class TrafficSignalsFilter implements GlobalFilter, Ordered {

    public static final String SNAPSHOT_ATTRIBUTE =
            TrafficSignalsFilter.class.getName() + ".snapshot";

    private final ClientIpResolver clientIpResolver;
    private final RedisTrafficRecorder trafficRecorder;

    public TrafficSignalsFilter(
            ClientIpResolver clientIpResolver,
            RedisTrafficRecorder trafficRecorder) {
        this.clientIpResolver = clientIpResolver;
        this.trafficRecorder = trafficRecorder;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var request = exchange.getRequest();
        InetSocketAddress remoteAddress = request.getRemoteAddress();
        String forwardedFor = request.getHeaders().getFirst("X-Forwarded-For");
        String clientIp = clientIpResolver.resolve(
                remoteAddress == null ? null : remoteAddress.getAddress(),
                forwardedFor);

        String sessionId = request.getHeaders().getFirst("X-KoiKoi-Session");
        if (!StringUtils.hasText(sessionId)) {
            HttpCookie sessionCookie = request.getCookies().getFirst("KOI_SESSION");
            sessionId = sessionCookie == null ? null : sessionCookie.getValue();
        }

        TrafficEvent event = new TrafficEvent(
                clientIp,
                boundedIdentity(sessionId),
                boundedIdentity(request.getHeaders().getFirst("X-API-Key")),
                request.getURI().getPath(),
                StringUtils.hasText(request.getHeaders().getFirst("User-Agent")),
                StringUtils.hasText(request.getHeaders().getFirst("Accept-Language")),
                request.getHeaders().size());

        return trafficRecorder.record(event)
                .flatMap(snapshot -> {
                    exchange.getAttributes().put(SNAPSHOT_ATTRIBUTE, snapshot);
                    return chain.filter(exchange);
                });
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static String boundedIdentity(String value) {
        return StringUtils.hasText(value) && value.length() <= 256 ? value : null;
    }
}
