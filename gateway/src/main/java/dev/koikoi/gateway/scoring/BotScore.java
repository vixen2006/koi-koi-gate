package dev.koikoi.gateway.scoring;

import java.util.List;

public record BotScore(double botScore, List<String> topReasons) {

    public BotScore {
        if (!Double.isFinite(botScore) || botScore < 0 || botScore > 1) {
            throw new IllegalArgumentException("botScore must be between 0 and 1");
        }
        topReasons = List.copyOf(topReasons);
        if (topReasons.isEmpty() || topReasons.size() > 3) {
            throw new IllegalArgumentException("A bot score must include between one and three reasons");
        }
    }
}
