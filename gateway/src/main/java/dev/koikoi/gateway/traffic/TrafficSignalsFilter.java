package dev.koikoi.gateway.traffic;

import java.net.InetSocketAddress;
import dev.koikoi.gateway.policy.EscalationPolicy;
import dev.koikoi.gateway.policy.TrafficDecision;
import dev.koikoi.gateway.scoring.BotScore;
import dev.koikoi.gateway.scoring.BotScoreService;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpCookie;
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

    private final ClientIpResolver clientIpResolver;
    private final RedisTrafficRecorder trafficRecorder;
    private final BotScoreService botScoreService;
    private final EscalationPolicy escalationPolicy;

    public TrafficSignalsFilter(
            ClientIpResolver clientIpResolver,
            RedisTrafficRecorder trafficRecorder,
            BotScoreService botScoreService,
            EscalationPolicy escalationPolicy) {
        this.clientIpResolver = clientIpResolver;
        this.trafficRecorder = trafficRecorder;
        this.botScoreService = botScoreService;
        this.escalationPolicy = escalationPolicy;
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
