package dev.koikoi.gateway.scoring;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "koikoi.scoring")
public class BotScoringProperties {

    private static final Set<String> REQUIRED_WEIGHT_NAMES = Set.of(
            "fast-request-rate",
            "timing-regularity",
            "short-gap-z-score",
            "low-path-diversity",
            "missing-browser-headers");

    private int minimumGapSamples = 4;
    private int minimumPathSamples = 6;
    private double fastGapMillisThreshold = 250;
    private double regularityCoefficientOfVariationThreshold = 0.2;
    private double shortGapZScoreThreshold = 2;
    private double shortGapZScoreRange = 4;
    private double minimumDistinctPathRatio = 0.2;
    private double minimumReasonContribution = 0.02;
    private Map<String, Double> weights = defaultWeights();

    public void validate() {
        if (minimumGapSamples < 1 || minimumPathSamples < 1) {
            throw new IllegalArgumentException("Scoring sample thresholds must be positive");
        }
        requirePositive(fastGapMillisThreshold, "fast gap threshold");
        requirePositive(regularityCoefficientOfVariationThreshold, "regularity threshold");
        requirePositive(shortGapZScoreThreshold, "short-gap z-score threshold");
        requirePositive(shortGapZScoreRange, "short-gap z-score range");
        requirePositive(minimumDistinctPathRatio, "distinct path ratio");
        if (minimumDistinctPathRatio > 1) {
            throw new IllegalArgumentException("Minimum distinct path ratio cannot exceed 1");
        }
        if (!Double.isFinite(minimumReasonContribution)
                || minimumReasonContribution < 0
                || minimumReasonContribution > 1) {
            throw new IllegalArgumentException("Minimum reason contribution must be between 0 and 1");
        }
        if (weights == null || !weights.keySet().equals(REQUIRED_WEIGHT_NAMES)) {
            throw new IllegalArgumentException("Scoring weights must define every supported signal exactly once");
        }

        double totalWeight = 0;
        for (Double weight : weights.values()) {
            if (weight == null || !Double.isFinite(weight) || weight < 0) {
                throw new IllegalArgumentException("Scoring weights must be finite and non-negative");
            }
            totalWeight += weight;
        }
        if (!Double.isFinite(totalWeight) || totalWeight <= 0) {
            throw new IllegalArgumentException("At least one scoring weight must be positive");
        }
    }

    public int getMinimumGapSamples() {
        return minimumGapSamples;
    }

    public void setMinimumGapSamples(int minimumGapSamples) {
        this.minimumGapSamples = minimumGapSamples;
    }

    public int getMinimumPathSamples() {
        return minimumPathSamples;
    }

    public void setMinimumPathSamples(int minimumPathSamples) {
        this.minimumPathSamples = minimumPathSamples;
    }

    public double getFastGapMillisThreshold() {
        return fastGapMillisThreshold;
    }

    public void setFastGapMillisThreshold(double fastGapMillisThreshold) {
        this.fastGapMillisThreshold = fastGapMillisThreshold;
    }

    public double getRegularityCoefficientOfVariationThreshold() {
        return regularityCoefficientOfVariationThreshold;
    }

    public void setRegularityCoefficientOfVariationThreshold(
            double regularityCoefficientOfVariationThreshold) {
        this.regularityCoefficientOfVariationThreshold = regularityCoefficientOfVariationThreshold;
    }

    public double getShortGapZScoreThreshold() {
        return shortGapZScoreThreshold;
    }

    public void setShortGapZScoreThreshold(double shortGapZScoreThreshold) {
        this.shortGapZScoreThreshold = shortGapZScoreThreshold;
    }

    public double getShortGapZScoreRange() {
        return shortGapZScoreRange;
    }

    public void setShortGapZScoreRange(double shortGapZScoreRange) {
        this.shortGapZScoreRange = shortGapZScoreRange;
    }

    public double getMinimumDistinctPathRatio() {
        return minimumDistinctPathRatio;
    }

    public void setMinimumDistinctPathRatio(double minimumDistinctPathRatio) {
        this.minimumDistinctPathRatio = minimumDistinctPathRatio;
    }

    public double getMinimumReasonContribution() {
        return minimumReasonContribution;
    }

    public void setMinimumReasonContribution(double minimumReasonContribution) {
        this.minimumReasonContribution = minimumReasonContribution;
    }

    public Map<String, Double> getWeights() {
        return weights;
    }

    public void setWeights(Map<String, Double> weights) {
        this.weights = weights == null ? null : new LinkedHashMap<>(weights);
    }

    private static Map<String, Double> defaultWeights() {
        Map<String, Double> defaults = new LinkedHashMap<>();
        defaults.put("fast-request-rate", 0.25);
        defaults.put("timing-regularity", 0.30);
        defaults.put("short-gap-z-score", 0.15);
        defaults.put("low-path-diversity", 0.15);
        defaults.put("missing-browser-headers", 0.15);
        return defaults;
    }

    private static void requirePositive(double value, String description) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException("Scoring " + description + " must be positive");
        }
    }
}
