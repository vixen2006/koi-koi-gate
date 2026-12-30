package dev.koikoi.gateway.traffic;

import java.util.Map;

public record TrafficSnapshot(
        long observedAtEpochMillis,
        Map<TrafficScope, TrafficSignals> scopes) {

    public TrafficSnapshot {
        scopes = Map.copyOf(scopes);
    }
}
