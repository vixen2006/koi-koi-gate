package dev.koikoi.gateway.challenge;

public record PointerEvent(
        Integer t,
        Double x,
        Double y,
        String type,
        String pointerType) {
}
