package dev.koikoi.gateway.challenge;

import java.util.List;

public record SolveRequest(
        Integer round,
        String pointerType,
        List<PointerEvent> events) {

    public SolveRequest {
        events = events == null ? null : List.copyOf(events);
    }
}
