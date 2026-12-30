package dev.koikoi.demoapi.auth;

public record LoginResponse(String sessionId, int expiresIn, String mode) {
}
