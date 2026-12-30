package dev.koikoi.gateway.traffic;

public record TrafficSignals(
        long requestCount,
        long gapSamples,
        double meanGapMillis,
        double gapVarianceMillisSquared,
        long pathDiversity,
        double userAgentPresentRate,
        double acceptLanguagePresentRate,
        double meanHeaderCount) {
}
