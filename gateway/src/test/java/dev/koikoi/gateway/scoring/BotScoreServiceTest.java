package dev.koikoi.gateway.scoring;

import static org.assertj.core.api.Assertions.assertThat;

import dev.koikoi.gateway.traffic.TrafficSignals;
import org.junit.jupiter.api.Test;

class BotScoreServiceTest {

    private final BotScoreService service = new BotScoreService(new BotScoringProperties());

    @Test
    void scoresStableFastRequestsAndReturnsAtMostThreeExplanations() {
        BotScore score = service.score(new TrafficSignals(
                100,
                99,
                50,
                25,
                1,
                0,
                0,
                2,
                50,
                50,
                -5));

        assertThat(score.botScore()).isBetween(0.7, 1.0);
        assertThat(score.topReasons()).hasSize(3);
        assertThat(score.topReasons().get(0)).isEqualTo("Requests are arriving unusually quickly");
    }

    @Test
    void usesRecentGapZScoreToRaiseRiskAndExplainAnUnusualGap() {
        TrafficSignals ordinary = new TrafficSignals(20, 19, 1500, 640_000, 8, 0.98, 0.90, 9, 1600, 1400, 0);
        TrafficSignals suddenFastGap = new TrafficSignals(
                20, 19, 1500, 640_000, 8, 0.98, 0.90, 9, 1600, 100, -6);

        BotScore ordinaryScore = service.score(ordinary);
        BotScore unusualScore = service.score(suddenFastGap);

        assertThat(unusualScore.botScore()).isGreaterThan(ordinaryScore.botScore());
        assertThat(unusualScore.topReasons())
                .contains("The latest request gap is much shorter than its recent baseline");
    }

    @Test
    void returnsBoundedScoreAndFallbackReasonForHumanLikeTraffic() {
        BotScore score = service.score(new TrafficSignals(
                20,
                19,
                1500,
                640_000,
                8,
                0.98,
                0.90,
                9,
                1600,
                1400,
                0));

        assertThat(score.botScore()).isBetween(0.0, 1.0);
        assertThat(score.topReasons()).containsExactly("No strong automated-traffic pattern was detected");
    }
}
