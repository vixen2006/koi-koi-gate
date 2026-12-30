package dev.koikoi.gateway.challenge;

import org.springframework.http.HttpStatus;

public record SolveOutcome(SolveResponse response, HttpStatus status) {
}
