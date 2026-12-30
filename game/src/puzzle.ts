export const MONTHS = [
  "Pine",
  "Plum",
  "Cherry",
  "Wisteria",
  "Iris",
  "Peony",
  "Clover",
  "Pampas",
  "Chrysanthemum",
  "Maple",
  "Willow",
  "Paulownia",
] as const;

export interface FlowerCard {
  id: number;
  month: number;
  artVariant: number;
  x: number;
  y: number;
  homeX: number;
  homeY: number;
  velocityX: number;
  velocityY: number;
  homeVelocityX: number;
  homeVelocityY: number;
}

export interface PuzzleRound {
  targetMonth: number;
  targetArtVariant: number;
  cards: FlowerCard[];
}

const CARD_HOME_POSITIONS = [
  { x: 495, y: 172 },
  { x: 730, y: 172 },
  { x: 495, y: 435 },
  { x: 730, y: 435 },
] as const;

export function createPuzzle(seed: number, round: number): PuzzleRound {
  if (!Number.isInteger(seed) || seed < 0 || !Number.isInteger(round) || round < 1) {
    throw new RangeError("Puzzle seed and round must be non-negative integers");
  }

  const roundSeed = (seed ^ Math.imul(round, 0x9e3779b9)) >>> 0;
  const random = createRandom(roundSeed);
  const targetMonth = Math.floor(random() * MONTHS.length);
  const targetArtVariant = Math.floor(random() * 4);
  const matchingCard = Math.floor(random() * CARD_HOME_POSITIONS.length);
  const months = new Set<number>([targetMonth]);
  const cards = CARD_HOME_POSITIONS.map((home, id): FlowerCard => {
    let month: number;
    if (id === matchingCard) {
      month = targetMonth;
    } else {
      do {
        month = Math.floor(random() * MONTHS.length);
      } while (months.has(month));
      months.add(month);
    }

    const velocityX = (random() - 0.5) * 34;
    const velocityY = (random() - 0.5) * 24;
    return {
      id,
      month,
      artVariant: Math.floor(random() * 4),
      x: home.x,
      y: home.y,
      homeX: home.x,
      homeY: home.y,
      velocityX,
      velocityY,
      homeVelocityX: velocityX,
      homeVelocityY: velocityY,
    };
  });

  return { targetMonth, targetArtVariant, cards };
}

function createRandom(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state + 0x6d2b79f5) | 0;
    let value = state;
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4_294_967_296;
  };
}
