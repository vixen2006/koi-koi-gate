package dev.koikoi.gateway.policy;

import dev.koikoi.gateway.scoring.BotScore;
import org.springframework.stereotype.Service;

@Service
public class EscalationPolicy {

    private final EscalationPolicyProperties properties;

    public EscalationPolicy(EscalationPolicyProperties properties) {
        properties.validate();
        this.properties = properties;
    }

    public TrafficDecision decide(BotScore botScore) {
        if (botScore == null) {
            throw new IllegalArgumentException("Bot score is required for an escalation decision");
        }

        double score = botScore.botScore();
        if (score < properties.getPassThreshold()) {
            return new TrafficDecision(TrafficVerdict.PASS, 0);
        }
        if (score < properties.getThreeRoundChallengeThreshold()) {
            return new TrafficDecision(TrafficVerdict.CHALLENGE, 2);
        }
        if (score <= properties.getHighRiskThreshold()) {
            return new TrafficDecision(TrafficVerdict.CHALLENGE, 3);
        }
        return new TrafficDecision(properties.getHighRiskVerdict(), 0);
    }
}
