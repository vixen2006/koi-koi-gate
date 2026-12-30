import { describe, expect, it } from "vitest";
import { createPuzzle } from "./puzzle";

describe("createPuzzle", () => {
  it("creates the same four-card round from a challenge seed", () => {
    expect(createPuzzle(814329, 1)).toEqual(createPuzzle(814329, 1));
    expect(createPuzzle(814329, 1).cards).toHaveLength(4);
  });

  it("includes exactly one card matching the target month", () => {
    for (const seed of [0, 1, 42, 814329, 999999]) {
      const round = createPuzzle(seed, 2);
      expect(round.cards.filter((card) => card.month === round.targetMonth)).toHaveLength(1);
    }
  });

  it("varies rounds while remaining reproducible", () => {
    expect(createPuzzle(814329, 1)).not.toEqual(createPuzzle(814329, 2));
  });

  it("rejects invalid seeds and round numbers", () => {
    expect(() => createPuzzle(-1, 1)).toThrow(RangeError);
    expect(() => createPuzzle(2, 0)).toThrow(RangeError);
  });
});
