package dev.koikoi.gateway.policy;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "koikoi.escalation")
public class EscalationPolicyProperties {

    private double passThreshold = 0.3;
    private double threeRoundChallengeThreshold = 0.7;
    private double highRiskThreshold = 0.9;
    private TrafficVerdict highRiskVerdict = TrafficVerdict.THROTTLE;

    public void validate() {
        if (!Double.isFinite(passThreshold)
                || !Double.isFinite(threeRoundChallengeThreshold)
                || !Double.isFinite(highRiskThreshold)
                || passThreshold < 0
                || passThreshold >= threeRoundChallengeThreshold
                || threeRoundChallengeThreshold >= highRiskThreshold
                || highRiskThreshold > 1) {
            throw new IllegalArgumentException(
                    "Escalation thresholds must satisfy 0 <= pass < three-round challenge < high risk <= 1");
        }
        if (highRiskVerdict != TrafficVerdict.BLOCK && highRiskVerdict != TrafficVerdict.THROTTLE) {
            throw new IllegalArgumentException("High-risk verdict must be BLOCK or THROTTLE");
        }
    }

    public double getPassThreshold() {
        return passThreshold;
    }

    public void setPassThreshold(double passThreshold) {
        this.passThreshold = passThreshold;
    }

    public double getThreeRoundChallengeThreshold() {
        return threeRoundChallengeThreshold;
    }

    public void setThreeRoundChallengeThreshold(double threeRoundChallengeThreshold) {
        this.threeRoundChallengeThreshold = threeRoundChallengeThreshold;
    }

    public double getHighRiskThreshold() {
        return highRiskThreshold;
    }

    public void setHighRiskThreshold(double highRiskThreshold) {
        this.highRiskThreshold = highRiskThreshold;
    }

    public TrafficVerdict getHighRiskVerdict() {
        return highRiskVerdict;
    }

    public void setHighRiskVerdict(TrafficVerdict highRiskVerdict) {
        this.highRiskVerdict = highRiskVerdict;
    }
}
