package dev.koikoi.demoapi.auth;

public record OtpSendResponse(String requestId, String status, String delivery) {
}
