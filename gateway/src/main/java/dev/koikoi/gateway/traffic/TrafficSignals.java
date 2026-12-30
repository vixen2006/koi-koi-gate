package dev.koikoi.gateway.traffic;

public record TrafficSignals(
        long requestCount,
        long gapSamples,
        double meanGapMillis,
        double gapVarianceMillisSquared,
        long pathDiversity,
        double userAgentPresentRate,
        double acceptLanguagePresentRate,
        double meanHeaderCount,
        double ewmaGapMillis,
        double lastGapMillis,
        double lastGapZScore) {

    public TrafficSignals {
        if (requestCount < 0 || gapSamples < 0 || gapSamples > requestCount || pathDiversity < 0) {
            throw new IllegalArgumentException("Traffic signal counts cannot be negative or inconsistent");
        }
        requireNonNegative(meanGapMillis, "mean gap");
        requireNonNegative(gapVarianceMillisSquared, "gap variance");
        requireRate(userAgentPresentRate, "user-agent presence rate");
        requireRate(acceptLanguagePresentRate, "accept-language presence rate");
        requireNonNegative(meanHeaderCount, "mean header count");
        requireNonNegative(ewmaGapMillis, "EWMA gap");
        requireNonNegative(lastGapMillis, "last gap");
        if (!Double.isFinite(lastGapZScore)) {
            throw new IllegalArgumentException("Last gap z-score must be finite");
        }
    }

    private static void requireNonNegative(double value, String description) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException(description + " must be finite and non-negative");
        }
    }

    private static void requireRate(double value, String description) {
        if (!Double.isFinite(value) || value < 0 || value > 1) {
            throw new IllegalArgumentException(description + " must be between 0 and 1");
        }
    }
}
