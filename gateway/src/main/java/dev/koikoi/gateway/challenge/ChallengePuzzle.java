package dev.koikoi.gateway.challenge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ChallengePuzzle {

    private static final int[] HOME_X = {495, 730, 495, 730};
    private static final int[] HOME_Y = {172, 172, 435, 435};
    private static final int MONTH_COUNT = 12;

    private ChallengePuzzle() {
    }

    static Puzzle create(int seed, int round) {
        if (seed < 0 || round < 1 || round > 3) {
            throw new IllegalArgumentException("Puzzle seed or round is invalid");
        }

        int roundSeed = seed ^ round * 0x9e3779b9;
        Random random = new Random(roundSeed);
        int targetMonth = (int) (random.next() * MONTH_COUNT);
        int targetArtVariant = (int) (random.next() * 4);
        int matchingCard = (int) (random.next() * HOME_X.length);
        Set<Integer> usedMonths = new HashSet<>();
        usedMonths.add(targetMonth);
        List<Card> cards = new ArrayList<>(HOME_X.length);

        for (int id = 0; id < HOME_X.length; id++) {
            int month;
            if (id == matchingCard) {
                month = targetMonth;
            } else {
                do {
                    month = (int) (random.next() * MONTH_COUNT);
                } while (!usedMonths.add(month));
            }
            double velocityX = (random.next() - 0.5) * 34;
            double velocityY = (random.next() - 0.5) * 24;
            int artVariant = (int) (random.next() * 4);
            cards.add(new Card(id, month, artVariant, HOME_X[id], HOME_Y[id], velocityX, velocityY));
        }

        return new Puzzle(targetMonth, targetArtVariant, List.copyOf(cards));
    }

    record Puzzle(int targetMonth, int targetArtVariant, List<Card> cards) {
    }

    record Card(
            int id,
            int month,
            int artVariant,
            double homeX,
            double homeY,
            double velocityX,
            double velocityY) {
    }

    private static final class Random {

        private int state;

        private Random(int seed) {
            state = seed;
        }

        private double next() {
            state += 0x6d2b79f5;
            int value = state;
            value = (value ^ (value >>> 15)) * (value | 1);
            value ^= value + ((value ^ (value >>> 7)) * (value | 61));
            return Integer.toUnsignedLong(value ^ (value >>> 14)) / 4_294_967_296.0;
        }
    }
}
