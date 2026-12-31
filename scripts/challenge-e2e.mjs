import { randomUUID } from "node:crypto";

const baseUrl = process.env.KOIKOI_E2E_BASE_URL ?? "http://127.0.0.1:8080";
const sessionId = `challenge-e2e-${randomUUID()}`;
const headers = { "X-KoiKoi-Session": sessionId };

async function request(path, init = {}) {
  return fetch(new URL(path, baseUrl), {
    ...init,
    headers: { ...headers, ...init.headers },
  });
}

function createPuzzle(seed, round) {
  let state = (seed ^ Math.imul(round, 0x9e3779b9)) >>> 0;
  const random = () => {
    state = (state + 0x6d2b79f5) | 0;
    let value = state;
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4_294_967_296;
  };

  const targetMonth = Math.floor(random() * 12);
  random();
  const matchingCard = Math.floor(random() * 4);
  const homes = [
    { x: 495, y: 172 },
    { x: 730, y: 172 },
    { x: 495, y: 435 },
    { x: 730, y: 435 },
  ];
  const months = new Set([targetMonth]);
  const cards = homes.map((home, id) => {
    let month;
    if (id === matchingCard) {
      month = targetMonth;
    } else {
      do {
        month = Math.floor(random() * 12);
      } while (months.has(month));
      months.add(month);
    }
    random();
    random();
    random();
    return { ...home, month };
  });
  return { card: cards.find((candidate) => candidate.month === targetMonth) };
}

function delay(milliseconds) {
  return new Promise((resolve) => setTimeout(resolve, milliseconds));
}

async function expectStatus(response, expected, description) {
  if (response.status !== expected) {
    throw new Error(`${description}: expected HTTP ${expected}, got ${response.status}: ${await response.text()}`);
  }
}

const challengeResponse = await request("/api/v1/ping");
await expectStatus(challengeResponse, 429, "Issue challenge");
const challengeId = challengeResponse.headers.get("X-KoiKoi-Challenge");
if (!challengeId) throw new Error("Challenge response omitted X-KoiKoi-Challenge");

let stateResponse = await request(`/_koi/challenges/${challengeId}`);
await expectStatus(stateResponse, 200, "Read challenge state");
let state = await stateResponse.json();
if (state.status !== "ACTIVE" || ![2, 3].includes(state.roundCount)) {
  throw new Error("Challenge state is not active or has an unsupported round count");
}

let passToken;
while (state.round <= state.roundCount) {
  const { card } = createPuzzle(state.seed, state.round);
  const target = { x: 207, y: 342 };
  const midpoint = { x: (card.x + target.x) / 2, y: (card.y + target.y) / 2 };
  const elapsed = Date.now() - Date.parse(state.roundStartedAt);
  await delay(Math.max(0, 1_300 - elapsed));

  const solveResponse = await request(`/_koi/challenges/${challengeId}/solve`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      round: state.round,
      pointerType: "mouse",
      events: [
        { t: 0, x: card.x, y: card.y, type: "pointerdown", pointerType: "mouse" },
        { t: 500, x: midpoint.x, y: midpoint.y, type: "pointermove", pointerType: "mouse" },
        { t: 1_000, x: target.x, y: target.y, type: "pointerup", pointerType: "mouse" },
      ],
    }),
  });
  await expectStatus(solveResponse, 200, `Solve round ${state.round}`);
  const result = await solveResponse.json();
  if (!result.solved) throw new Error(`Server rejected replay for round ${state.round}`);
  if (result.complete) {
    passToken = result.token;
    break;
  }
  stateResponse = await request(`/_koi/challenges/${challengeId}`);
  await expectStatus(stateResponse, 200, "Read next round");
  state = await stateResponse.json();
}

if (!passToken) throw new Error("Final challenge response did not include a pass token");

const stolenTokenResponse = await fetch(new URL("/api/v1/ping", baseUrl), {
  headers: { "X-KoiKoi-Session": `${sessionId}-different`, "X-KoiKoi-Token": passToken },
});
await expectStatus(stolenTokenResponse, 401, "Reject pass token bound to another session");

const consumeResponse = await request("/api/v1/ping", {
  headers: { "X-KoiKoi-Token": passToken },
});
await expectStatus(consumeResponse, 200, "Consume valid single-use token");

const replayResponse = await request("/api/v1/ping", {
  headers: { "X-KoiKoi-Token": passToken },
});
await expectStatus(replayResponse, 401, "Reject reused pass token");

console.log(JSON.stringify({
  challengeId,
  roundsSolved: state.roundCount,
  bindingRejected: stolenTokenResponse.status === 401,
  validTokenConsumed: consumeResponse.status === 200,
  tokenReuseRejected: replayResponse.status === 401,
}, null, 2));
