package dev.koikoi.gateway.policy;

public record TrafficDecision(TrafficVerdict verdict, int challengeRounds) {

    public TrafficDecision {
        if (verdict == null) {
            throw new IllegalArgumentException("Traffic verdict is required");
        }
        if (verdict == TrafficVerdict.CHALLENGE) {
            if (challengeRounds <= 0) {
                throw new IllegalArgumentException("Challenge decisions require at least one round");
            }
        } else if (challengeRounds != 0) {
            throw new IllegalArgumentException("Only challenge decisions can have challenge rounds");
        }
    }
}
