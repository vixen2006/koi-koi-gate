package dev.koikoi.gateway.challenge;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ChallengePuzzleTest {

    @Test
    void reproducesTheBrowserPuzzleForTheSameSeedAndRound() {
        ChallengePuzzle.Puzzle puzzle = ChallengePuzzle.create(814329, 1);

        assertThat(puzzle.targetMonth()).isEqualTo(9);
        assertThat(puzzle.targetArtVariant()).isEqualTo(1);
        assertThat(puzzle.cards())
                .extracting(ChallengePuzzle.Card::month)
                .containsExactly(1, 10, 2, 9);
        assertThat(puzzle.cards())
                .extracting(ChallengePuzzle.Card::artVariant)
                .containsExactly(2, 3, 0, 2);
    }
}
