package dev.koikoi.gateway.policy;

import dev.koikoi.gateway.scoring.BotScore;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class EscalationPolicy {

    private final EscalationPolicyProperties properties;
    private final MeterRegistry meterRegistry;

    public EscalationPolicy(EscalationPolicyProperties properties) {
        this(properties, new SimpleMeterRegistry());
    }

    @Autowired
    public EscalationPolicy(EscalationPolicyProperties properties, MeterRegistry meterRegistry) {
        properties.validate();
        this.properties = properties;
        this.meterRegistry = meterRegistry;
    }

    public TrafficDecision decide(BotScore botScore) {
        if (botScore == null) {
            throw new IllegalArgumentException("Bot score is required for an escalation decision");
        }

        double score = botScore.botScore();
        TrafficDecision result;
        if (score < properties.getPassThreshold()) {
            result = new TrafficDecision(TrafficVerdict.PASS, 0);
        } else if (score < properties.getThreeRoundChallengeThreshold()) {
            result = new TrafficDecision(TrafficVerdict.CHALLENGE, 2);
        } else if (score <= properties.getHighRiskThreshold()) {
            result = new TrafficDecision(TrafficVerdict.CHALLENGE, 3);
        } else {
            result = new TrafficDecision(properties.getHighRiskVerdict(), 0);
        }
        Counter.builder("koikoi_gateway_decisions_total")
                .description("Protected-traffic decisions made by the gateway")
                .tag("verdict", result.verdict().name())
                .register(meterRegistry)
                .increment();
        return result;
    }
}
