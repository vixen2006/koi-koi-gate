package dev.koikoi.gateway.traffic;

public record TrafficEvent(
        String clientIp,
        String sessionId,
        String apiKey,
        String path,
        boolean userAgentPresent,
        boolean acceptLanguagePresent,
        int headerCount) {
}
