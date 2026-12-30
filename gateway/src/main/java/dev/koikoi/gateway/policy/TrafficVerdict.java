package dev.koikoi.gateway.policy;

public enum TrafficVerdict {
    PASS,
    CHALLENGE,
    BLOCK,
    THROTTLE
}
