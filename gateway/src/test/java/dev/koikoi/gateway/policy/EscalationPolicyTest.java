package dev.koikoi.gateway.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.koikoi.gateway.scoring.BotScore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

class EscalationPolicyTest {

    private final EscalationPolicy policy =
            new EscalationPolicy(new EscalationPolicyProperties());

    @Test
    void mapsScoreBoundariesToPassAndIncreasingChallengeRounds() {
        assertThat(policy.decide(score(0.299)))
                .isEqualTo(new TrafficDecision(TrafficVerdict.PASS, 0));
        assertThat(policy.decide(score(0.3)))
                .isEqualTo(new TrafficDecision(TrafficVerdict.CHALLENGE, 2));
        assertThat(policy.decide(score(0.699)))
                .isEqualTo(new TrafficDecision(TrafficVerdict.CHALLENGE, 2));
        assertThat(policy.decide(score(0.7)))
                .isEqualTo(new TrafficDecision(TrafficVerdict.CHALLENGE, 3));
        assertThat(policy.decide(score(0.9)))
                .isEqualTo(new TrafficDecision(TrafficVerdict.CHALLENGE, 3));
        assertThat(policy.decide(score(0.901)))
                .isEqualTo(new TrafficDecision(TrafficVerdict.THROTTLE, 0));
    }

    @Test
    void supportsConfiguredHighRiskBlockVerdict() {
        EscalationPolicyProperties properties = new EscalationPolicyProperties();
        properties.setHighRiskVerdict(TrafficVerdict.BLOCK);

        assertThat(new EscalationPolicy(properties).decide(score(0.95)))
                .isEqualTo(new TrafficDecision(TrafficVerdict.BLOCK, 0));
    }

    @Test
    void rejectsOverlappingOrUnorderedThresholds() {
        EscalationPolicyProperties properties = new EscalationPolicyProperties();
        properties.setThreeRoundChallengeThreshold(0.2);

        assertThatThrownBy(() -> new EscalationPolicy(properties))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Escalation thresholds");
    }

    @Test
    void recordsVerdictCountsInTheMeterRegistry() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        EscalationPolicy meterPolicy =
                new EscalationPolicy(new EscalationPolicyProperties(), registry);

        meterPolicy.decide(score(0.299));
        meterPolicy.decide(score(0.299));
        meterPolicy.decide(score(0.95));

        assertThat(registry.find("koikoi_gateway_decisions_total")
                .tag("verdict", "PASS")
                .counter().count()).isEqualTo(2);
        assertThat(registry.find("koikoi_gateway_decisions_total")
                .tag("verdict", "THROTTLE")
                .counter().count()).isEqualTo(1);
    }

    private static BotScore score(double score) {
        return new BotScore(score, List.of("Test reason"));
    }
}
