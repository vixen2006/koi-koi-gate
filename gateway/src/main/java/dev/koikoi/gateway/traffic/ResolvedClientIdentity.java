package dev.koikoi.gateway.traffic;

public record ResolvedClientIdentity(
        String clientIp,
        String sessionId,
        String bindingHash,
        boolean issueSessionCookie,
        boolean generatedSession) {
}
