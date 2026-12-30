package dev.koikoi.gateway.scoring;

import dev.koikoi.gateway.traffic.TrafficSignals;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class BotScoreService {

    private final BotScoringProperties properties;

    public BotScoreService(BotScoringProperties properties) {
        properties.validate();
        this.properties = properties;
    }

    public BotScore score(TrafficSignals signals) {
        if (signals == null) {
            throw new IllegalArgumentException("Traffic signals are required for scoring");
        }

        List<Feature> features = new ArrayList<>();
        features.add(feature(
                "fast-request-rate",
                signals.gapSamples() == 0
                        ? 0
                        : clamp(1 - signals.ewmaGapMillis() / properties.getFastGapMillisThreshold()),
                "Requests are arriving unusually quickly"));

        double timingVariability = signals.meanGapMillis() > 0
                ? Math.sqrt(signals.gapVarianceMillisSquared()) / signals.meanGapMillis()
                : 0;
        double regularityRisk = signals.gapSamples() >= properties.getMinimumGapSamples()
                ? clamp(1 - timingVariability
                        / properties.getRegularityCoefficientOfVariationThreshold())
                : 0;
        features.add(feature(
                "timing-regularity",
                regularityRisk,
                "Request timing is unusually regular"));

        double shortGapZScoreRisk = signals.gapSamples() >= properties.getMinimumGapSamples()
                ? clamp((-signals.lastGapZScore() - properties.getShortGapZScoreThreshold())
                        / properties.getShortGapZScoreRange())
                : 0;
        features.add(feature(
                "short-gap-z-score",
                shortGapZScoreRisk,
                "The latest request gap is much shorter than its recent baseline"));

        double pathRatio = signals.requestCount() > 0
                ? (double) signals.pathDiversity() / signals.requestCount()
                : 1;
        double lowPathDiversityRisk = signals.requestCount() >= properties.getMinimumPathSamples()
                ? clamp((properties.getMinimumDistinctPathRatio() - pathRatio)
                        / properties.getMinimumDistinctPathRatio())
                : 0;
        features.add(feature(
                "low-path-diversity",
                lowPathDiversityRisk,
                "Requests repeat a narrow set of paths"));

        double missingHeadersRisk = signals.requestCount() > 0
                ? clamp(1 - (signals.userAgentPresentRate()
                        + signals.acceptLanguagePresentRate()) / 2)
                : 0;
        features.add(feature(
                "missing-browser-headers",
                missingHeadersRisk,
                "Browser language or user-agent headers are missing"));

        Map<String, Double> weights = properties.getWeights();
        double totalWeight = weights.values().stream().mapToDouble(Double::doubleValue).sum();
        double weightedRisk = features.stream()
                .mapToDouble(candidate -> candidate.risk() * weights.get(candidate.name()))
                .sum();
        double botScore = roundToThreeDecimals(weightedRisk / totalWeight);

        List<String> reasons = features.stream()
                .filter(candidate -> candidate.risk() * weights.get(candidate.name()) / totalWeight
                        >= properties.getMinimumReasonContribution())
                .sorted(Comparator.comparingDouble(
                                (Feature candidate) ->
                                        candidate.risk() * weights.get(candidate.name()) / totalWeight)
                        .reversed())
                .limit(3)
                .map(Feature::reason)
                .toList();
        if (reasons.isEmpty()) {
            reasons = List.of("No strong automated-traffic pattern was detected");
        }
        return new BotScore(botScore, reasons);
    }

    private Feature feature(String name, double risk, String reason) {
        return new Feature(name, risk, reason);
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }

    private static double roundToThreeDecimals(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    private record Feature(String name, double risk, String reason) {
    }
}
