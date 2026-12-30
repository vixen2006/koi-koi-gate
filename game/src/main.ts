import "./styles.css";
import { createPuzzle, MONTHS, type FlowerCard } from "./puzzle";

interface ChallengeState {
  id: string;
  status: "ACTIVE" | "SOLVED" | "EXPIRED" | "USED";
  round: number;
  roundCount: number;
  expiresAt: string;
  seed: number;
}

type PointerKind = "mouse" | "touch" | "pen";
type PointerEventKind = "pointerdown" | "pointermove" | "pointerup" | "pointercancel";

interface RecordedPointerEvent {
  t: number;
  x: number;
  y: number;
  type: PointerEventKind;
  pointerType: PointerKind;
}

const LOGICAL_WIDTH = 960;
const LOGICAL_HEIGHT = 640;
const CARD_WIDTH = 156;
const CARD_HEIGHT = 204;
const TARGET = { x: 88, y: 190, width: 238, height: 304 };
const ROUND_LIMIT_MS = 15_000;
const MAX_EVENTS = 500;

const canvas = requiredElement<HTMLCanvasElement>("game-canvas");
const context = canvas.getContext("2d");
const loadingOverlay = requiredElement<HTMLDivElement>("loading-overlay");
const loadingMessage = requiredElement<HTMLSpanElement>("loading-message");
const statusLabel = requiredElement<HTMLParagraphElement>("game-status");
const eventCount = requiredElement<HTMLElement>("event-count");
const roundLabel = requiredElement<HTMLElement>("round-label");
const timerLabel = requiredElement<HTMLElement>("timer-label");

if (!context) {
  throw new Error("This browser does not support the game canvas");
}

const canvasContext = context;
const challengeId = new URLSearchParams(window.location.search).get("challengeId");
let cards: FlowerCard[] = [];
let targetMonth = 0;
let targetArtVariant = 0;
let challenge: ChallengeState | null = null;
let roundStartedAt = 0;
let lastFrameAt = 0;
let activeCard: FlowerCard | null = null;
let activePointerId: number | null = null;
let events: RecordedPointerEvent[] = [];
let roundComplete = false;
let roundExpired = false;

canvas.addEventListener("pointerdown", onPointerDown);
canvas.addEventListener("pointermove", onPointerMove);
canvas.addEventListener("pointerup", onPointerUp);
canvas.addEventListener("pointercancel", onPointerCancel);
window.addEventListener("resize", resizeCanvas);

if (!challengeId) {
  showError("Open this page from a challenge response, or add ?challengeId=<id> to the URL.");
} else {
  void loadChallenge(challengeId);
}

async function loadChallenge(id: string): Promise<void> {
  try {
    const response = await fetch(`/_koi/challenges/${encodeURIComponent(id)}`, {
      headers: { Accept: "application/json" },
      cache: "no-store",
    });
    if (response.status === 404) {
      showError("This challenge could not be found. Start again from the protected page.");
      return;
    }
    if (response.status === 410) {
      showError("This challenge has expired. Start again from the protected page.");
      return;
    }
    if (!response.ok) {
      throw new Error(`Challenge request failed with HTTP ${response.status}`);
    }

    const state = (await response.json()) as ChallengeState;
    if (
      state.id !== id ||
      state.status !== "ACTIVE" ||
      !Number.isInteger(state.seed) ||
      !Number.isInteger(state.round) ||
      !Number.isInteger(state.roundCount) ||
      !Number.isFinite(Date.parse(state.expiresAt)) ||
      state.round < 1 ||
      state.round > state.roundCount ||
      (state.roundCount !== 2 && state.roundCount !== 3)
    ) {
      throw new Error("The challenge state is invalid");
    }

    challenge = state;
    const puzzle = createPuzzle(state.seed, state.round);
    cards = puzzle.cards;
    targetMonth = puzzle.targetMonth;
    targetArtVariant = puzzle.targetArtVariant;
    roundStartedAt = performance.now();
    lastFrameAt = roundStartedAt;
    roundLabel.textContent = `ROUND ${state.round} OF ${state.roundCount}`;
    loadingOverlay.hidden = true;
    statusLabel.textContent = "Drag the matching flower card into the target space.";
    resizeCanvas();
    requestAnimationFrame(drawFrame);
  } catch (error) {
    showError(error instanceof Error ? error.message : "Could not load the challenge.");
  }
}

function drawFrame(now: number): void {
  const elapsed = now - roundStartedAt;
  if (!roundComplete && !roundExpired && elapsed >= ROUND_LIMIT_MS) {
    roundExpired = true;
    statusLabel.textContent = "Time expired. Start again from the protected page for a new challenge.";
  }

  const deltaSeconds = Math.min((now - lastFrameAt) / 1000, 0.05);
  lastFrameAt = now;
  updateCards(deltaSeconds);
  drawScene();

  const seconds = Math.max(0, Math.ceil((ROUND_LIMIT_MS - elapsed) / 1000));
  timerLabel.textContent = roundExpired ? "TIME EXPIRED" : `${seconds} SECONDS`;
  if (!roundComplete && !roundExpired) {
    requestAnimationFrame(drawFrame);
  }
}

function updateCards(deltaSeconds: number): void {
  for (const card of cards) {
    if (card === activeCard) {
      continue;
    }
    card.x += card.velocityX * deltaSeconds;
    card.y += card.velocityY * deltaSeconds;

    const minX = card.homeX - 28;
    const maxX = card.homeX + 28;
    const minY = card.homeY - 18;
    const maxY = card.homeY + 18;
    if (card.x < minX || card.x > maxX) {
      card.velocityX *= -1;
      card.x = Math.min(maxX, Math.max(minX, card.x));
    }
    if (card.y < minY || card.y > maxY) {
      card.velocityY *= -1;
      card.y = Math.min(maxY, Math.max(minY, card.y));
    }
  }
}

function drawScene(): void {
  const ctx = canvasContext;
  ctx.clearRect(0, 0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

  const background = ctx.createLinearGradient(0, 0, LOGICAL_WIDTH, LOGICAL_HEIGHT);
  background.addColorStop(0, "#20372f");
  background.addColorStop(1, "#172722");
  ctx.fillStyle = background;
  ctx.fillRect(0, 0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

  drawBackdrop(ctx);
  drawTarget(ctx);
  for (const card of cards) {
    drawCard(ctx, card);
  }
  if (activeCard && !roundComplete) {
    drawDropHint(ctx);
  }
  if (roundComplete) {
    drawRoundComplete(ctx);
  } else if (roundExpired) {
    drawRoundExpired(ctx);
  }
}

function drawBackdrop(ctx: CanvasRenderingContext2D): void {
  ctx.save();
  ctx.strokeStyle = "rgba(207, 222, 193, 0.055)";
  ctx.lineWidth = 1;
  for (let x = 0; x <= LOGICAL_WIDTH; x += 48) {
    ctx.beginPath();
    ctx.moveTo(x, 0);
    ctx.lineTo(x - 120, LOGICAL_HEIGHT);
    ctx.stroke();
  }

  ctx.fillStyle = "rgba(210, 228, 188, 0.07)";
  ctx.font = "500 11px ui-monospace, Consolas, monospace";
  ctx.fillText("TARGET", TARGET.x + 10, TARGET.y - 13);
  ctx.fillText("DRIFTING CARDS", 405, 56);
  ctx.restore();
}

function drawTarget(ctx: CanvasRenderingContext2D): void {
  ctx.save();
  ctx.setLineDash([6, 7]);
  ctx.strokeStyle = "rgba(171, 205, 132, 0.45)";
  ctx.lineWidth = 1.5;
  roundedRectPath(ctx, TARGET.x, TARGET.y, TARGET.width, TARGET.height, 18);
  ctx.stroke();
  ctx.setLineDash([]);

  drawPaperCard(
    ctx,
    TARGET.x + 22,
    TARGET.y + 16,
    TARGET.width - 44,
    TARGET.height - 32,
    "target",
  );
  ctx.fillStyle = "#465b4d";
  ctx.font = "500 10px ui-monospace, Consolas, monospace";
  ctx.textAlign = "center";
  ctx.fillText("MATCH THIS FLOWER", TARGET.x + TARGET.width / 2, TARGET.y + TARGET.height - 5);
  drawFlower(
    ctx,
    TARGET.x + TARGET.width / 2,
    TARGET.y + TARGET.height / 2 - 8,
    targetMonth,
    targetArtVariant,
    1.22,
  );
  ctx.restore();
}

function drawCard(ctx: CanvasRenderingContext2D, card: FlowerCard): void {
  const left = card.x - CARD_WIDTH / 2;
  const top = card.y - CARD_HEIGHT / 2;
  ctx.save();
  ctx.shadowColor = activeCard === card ? "rgba(0,0,0,0.35)" : "rgba(0,0,0,0.24)";
  ctx.shadowBlur = activeCard === card ? 28 : 15;
  ctx.shadowOffsetY = activeCard === card ? 15 : 9;
  drawPaperCard(ctx, left, top, CARD_WIDTH, CARD_HEIGHT, `card-${card.id}`);
  ctx.restore();

  ctx.save();
  ctx.fillStyle = "#425649";
  ctx.font = "500 9px ui-monospace, Consolas, monospace";
  ctx.textAlign = "center";
  ctx.fillText("FLOWER CARD", card.x, top + 23);
  drawFlower(ctx, card.x, card.y + 5, card.month, card.artVariant, 0.82);
  ctx.fillStyle = "#53675a";
  ctx.font = "600 11px 'Segoe UI', Arial, sans-serif";
  ctx.fillText((MONTHS[card.month] ?? "Flower").toUpperCase(), card.x, top + CARD_HEIGHT - 17);
  ctx.restore();
}

function drawPaperCard(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  width: number,
  height: number,
  variation: string,
): void {
  ctx.save();
  const paper = ctx.createLinearGradient(x, y, x + width, y + height);
  paper.addColorStop(0, "#f1edda");
  paper.addColorStop(1, "#d9dfc8");
  ctx.fillStyle = paper;
  roundedRectPath(ctx, x, y, width, height, 10);
  ctx.fill();

  ctx.strokeStyle = "rgba(70, 89, 70, 0.24)";
  ctx.lineWidth = 1;
  roundedRectPath(ctx, x + 7, y + 7, width - 14, height - 14, 6);
  ctx.stroke();

  let noiseSeed = variation.length * 131;
  for (const character of variation) {
    noiseSeed = Math.imul(noiseSeed ^ character.charCodeAt(0), 16777619);
  }
  for (let index = 0; index < 8; index += 1) {
    noiseSeed = (Math.imul(noiseSeed, 1664525) + 1013904223) >>> 0;
    const dotX = x + 12 + (noiseSeed % Math.max(1, Math.floor(width - 24)));
    noiseSeed = (Math.imul(noiseSeed, 1664525) + 1013904223) >>> 0;
    const dotY = y + 12 + (noiseSeed % Math.max(1, Math.floor(height - 24)));
    ctx.fillStyle = "rgba(91, 104, 78, 0.09)";
    ctx.beginPath();
    ctx.arc(dotX, dotY, 1, 0, Math.PI * 2);
    ctx.fill();
  }
  ctx.restore();
}

function drawFlower(
  ctx: CanvasRenderingContext2D,
  centerX: number,
  centerY: number,
  month: number,
  variant: number,
  scale: number,
): void {
  const petals = 5 + (month % 4);
  const colors = [
    ["#e6a55c", "#f0d78e", "#486d50"],
    ["#cb6d53", "#f0bd83", "#51715c"],
    ["#d95c63", "#f2b784", "#426b51"],
    ["#806eae", "#d0b2d1", "#4b7056"],
    ["#6279b2", "#c7d5d0", "#467451"],
    ["#d16c77", "#efbc94", "#477451"],
    ["#cfb957", "#e5d992", "#53734c"],
    ["#be9b63", "#e7d5ac", "#63744c"],
    ["#d78349", "#f2c982", "#48744e"],
    ["#cb694c", "#e6b878", "#496e4c"],
    ["#d0b55a", "#f0da9c", "#547650"],
    ["#a17bb4", "#d7c2d8", "#4d6d50"],
  ] as const;
  const palette = colors[month % colors.length];
  if (!palette) {
    throw new RangeError("Flower month is outside the supported range");
  }
  const [petalColor, centerColor, stemColor] = palette;
  const petalRadius = 12 * scale;
  const flowerRadius = 31 * scale * (1 + (variant % 2) * 0.08);

  ctx.save();
  ctx.lineCap = "round";
  ctx.strokeStyle = stemColor;
  ctx.lineWidth = 5 * scale;
  ctx.beginPath();
  ctx.moveTo(centerX, centerY + flowerRadius * 0.4);
  ctx.quadraticCurveTo(
    centerX + (variant % 2 === 0 ? 12 : -12) * scale,
    centerY + flowerRadius * 1.5,
    centerX + (variant % 2 === 0 ? 4 : -4) * scale,
    centerY + flowerRadius * 2.5,
  );
  ctx.stroke();

  drawLeaf(ctx, centerX - 11 * scale, centerY + flowerRadius * 1.5, -1, stemColor, scale);
  drawLeaf(ctx, centerX + 8 * scale, centerY + flowerRadius * 2, 1, stemColor, scale);

  for (let petal = 0; petal < petals; petal += 1) {
    const angle = (Math.PI * 2 * petal) / petals + (variant * Math.PI) / 10;
    const x = centerX + Math.cos(angle) * flowerRadius * 0.68;
    const y = centerY + Math.sin(angle) * flowerRadius * 0.68;
    ctx.fillStyle = petalColor;
    ctx.beginPath();
    ctx.ellipse(
      x,
      y,
      petalRadius * (1 + (variant % 2) * 0.1),
      petalRadius * 0.72,
      angle,
      0,
      Math.PI * 2,
    );
    ctx.fill();
    ctx.strokeStyle = "rgba(71, 71, 54, 0.16)";
    ctx.lineWidth = 1;
    ctx.stroke();
  }

  ctx.fillStyle = centerColor;
  ctx.beginPath();
  ctx.arc(centerX, centerY, 10 * scale, 0, Math.PI * 2);
  ctx.fill();
  ctx.fillStyle = "#8b6d42";
  for (let dot = 0; dot < 5; dot += 1) {
    const angle = (Math.PI * 2 * dot) / 5;
    ctx.beginPath();
    ctx.arc(
      centerX + Math.cos(angle) * 4 * scale,
      centerY + Math.sin(angle) * 4 * scale,
      1.5 * scale,
      0,
      Math.PI * 2,
    );
    ctx.fill();
  }
  ctx.restore();
}

function drawLeaf(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  direction: -1 | 1,
  color: string,
  scale: number,
): void {
  ctx.fillStyle = color;
  ctx.beginPath();
  ctx.ellipse(x + direction * 8 * scale, y, 13 * scale, 6 * scale, direction * 0.45, 0, Math.PI * 2);
  ctx.fill();
}

function drawDropHint(ctx: CanvasRenderingContext2D): void {
  ctx.save();
  ctx.fillStyle = "rgba(164, 208, 108, 0.08)";
  roundedRectPath(ctx, TARGET.x, TARGET.y, TARGET.width, TARGET.height, 18);
  ctx.fill();
  ctx.strokeStyle = "rgba(179, 217, 137, 0.85)";
  ctx.lineWidth = 2;
  ctx.setLineDash([8, 6]);
  roundedRectPath(ctx, TARGET.x + 4, TARGET.y + 4, TARGET.width - 8, TARGET.height - 8, 14);
  ctx.stroke();
  ctx.restore();
}

function drawRoundComplete(ctx: CanvasRenderingContext2D): void {
  ctx.save();
  ctx.fillStyle = "rgba(12, 22, 19, 0.78)";
  ctx.fillRect(0, 0, LOGICAL_WIDTH, LOGICAL_HEIGHT);
  ctx.fillStyle = "#c3e19c";
  ctx.textAlign = "center";
  ctx.font = "600 30px 'Segoe UI', Arial, sans-serif";
  ctx.fillText("Match selected", LOGICAL_WIDTH / 2, LOGICAL_HEIGHT / 2 - 8);
  ctx.fillStyle = "#c1c9bd";
  ctx.font = "14px 'Segoe UI', Arial, sans-serif";
  ctx.fillText("Your drag was recorded for server verification.", LOGICAL_WIDTH / 2, LOGICAL_HEIGHT / 2 + 24);
  ctx.restore();
}

function drawRoundExpired(ctx: CanvasRenderingContext2D): void {
  ctx.save();
  ctx.fillStyle = "rgba(12, 22, 19, 0.78)";
  ctx.fillRect(0, 0, LOGICAL_WIDTH, LOGICAL_HEIGHT);
  ctx.fillStyle = "#f0d18d";
  ctx.textAlign = "center";
  ctx.font = "600 28px 'Segoe UI', Arial, sans-serif";
  ctx.fillText("Time is up", LOGICAL_WIDTH / 2, LOGICAL_HEIGHT / 2);
  ctx.restore();
}

function onPointerDown(event: PointerEvent): void {
  if (!canPlay() || activeCard || !challenge) {
    return;
  }
  const kind = normalizePointerType(event.pointerType);
  if (!kind) {
    statusLabel.textContent = "This pointer type is not supported.";
    return;
  }

  const point = toLogicalPoint(event);
  const card = [...cards].reverse().find((candidate) => isInsideCard(candidate, point.x, point.y));
  if (!card) {
    return;
  }

  activeCard = card;
  activePointerId = event.pointerId;
  card.velocityX = 0;
  card.velocityY = 0;
  canvas.setPointerCapture(event.pointerId);
  recordPointerEvent(event, "pointerdown", kind);
  statusLabel.textContent = "Drag the card into the outlined target.";
  event.preventDefault();
}

function onPointerMove(event: PointerEvent): void {
  if (!activeCard || event.pointerId !== activePointerId) {
    return;
  }
  if (!canPlay()) {
    return;
  }
  const kind = normalizePointerType(event.pointerType);
  if (!kind) {
    return;
  }
  const point = toLogicalPoint(event);
  activeCard.x = point.x;
  activeCard.y = point.y;
  recordPointerEvent(event, "pointermove", kind);
  event.preventDefault();
}

function onPointerUp(event: PointerEvent): void {
  if (!activeCard || event.pointerId !== activePointerId) {
    return;
  }
  const card = activeCard;
  const elapsed = performance.now() - roundStartedAt;
  if (elapsed >= ROUND_LIMIT_MS || roundExpired) {
    roundExpired = true;
    card.x = card.homeX;
    card.y = card.homeY;
    card.velocityX = card.homeVelocityX;
    card.velocityY = card.homeVelocityY;
    activeCard = null;
    activePointerId = null;
    statusLabel.textContent = "Time expired. Start again from the protected page for a new challenge.";
    return;
  }
  const kind = normalizePointerType(event.pointerType);
  if (kind) {
    recordPointerEvent(event, "pointerup", kind);
  }
  const point = toLogicalPoint(event);
  const droppedOnTarget =
    point.x >= TARGET.x &&
    point.x <= TARGET.x + TARGET.width &&
    point.y >= TARGET.y &&
    point.y <= TARGET.y + TARGET.height;

  if (droppedOnTarget && card.month === targetMonth) {
    roundComplete = true;
    statusLabel.textContent =
      `Matching ${(MONTHS[card.month] ?? "flower").toLowerCase()} card selected. ${events.length} pointer events recorded.`;
  } else {
    card.x = card.homeX;
    card.y = card.homeY;
    card.velocityX = card.homeVelocityX;
    card.velocityY = card.homeVelocityY;
    statusLabel.textContent = droppedOnTarget
      ? "Not the matching month. Try another drifting card."
      : "Drop the card inside the outlined target.";
  }
  activeCard = null;
  activePointerId = null;
  eventCount.textContent = String(events.length);
  event.preventDefault();
}

function onPointerCancel(event: PointerEvent): void {
  if (!activeCard || event.pointerId !== activePointerId) {
    return;
  }
  const kind = normalizePointerType(event.pointerType);
  if (kind) {
    recordPointerEvent(event, "pointercancel", kind);
  }
  activeCard.x = activeCard.homeX;
  activeCard.y = activeCard.homeY;
  activeCard.velocityX = activeCard.homeVelocityX;
  activeCard.velocityY = activeCard.homeVelocityY;
  activeCard = null;
  activePointerId = null;
  eventCount.textContent = String(events.length);
  if (!roundExpired) {
    statusLabel.textContent = "Drag cancelled. Try again.";
  }
}

function recordPointerEvent(
  event: PointerEvent,
  type: PointerEventKind,
  pointerType: PointerKind,
): void {
  const elapsed = performance.now() - roundStartedAt;
  if (elapsed > ROUND_LIMIT_MS) {
    roundExpired = true;
    statusLabel.textContent = "Time expired. Start again from the protected page for a new challenge.";
    return;
  }
  if (events.length >= MAX_EVENTS) {
    roundExpired = true;
    statusLabel.textContent = "The event limit was reached. Start again from the protected page.";
    return;
  }
  const point = toLogicalPoint(event);
  events.push({
    t: Math.max(0, Math.round(elapsed)),
    x: Math.round(point.x * 100) / 100,
    y: Math.round(point.y * 100) / 100,
    type,
    pointerType,
  });
  eventCount.textContent = String(events.length);
}

function resizeCanvas(): void {
  const bounds = canvas.getBoundingClientRect();
  if (!bounds.width || !bounds.height) {
    return;
  }
  const scale = window.devicePixelRatio || 1;
  canvas.width = Math.round(bounds.width * scale);
  canvas.height = Math.round(bounds.height * scale);
  canvasContext.setTransform(
    (bounds.width * scale) / LOGICAL_WIDTH,
    0,
    0,
    (bounds.height * scale) / LOGICAL_HEIGHT,
    0,
    0,
  );
  drawScene();
}

function toLogicalPoint(event: PointerEvent): { x: number; y: number } {
  const bounds = canvas.getBoundingClientRect();
  return {
    x: ((event.clientX - bounds.left) / bounds.width) * LOGICAL_WIDTH,
    y: ((event.clientY - bounds.top) / bounds.height) * LOGICAL_HEIGHT,
  };
}

function isInsideCard(card: FlowerCard, x: number, y: number): boolean {
  return (
    x >= card.x - CARD_WIDTH / 2 &&
    x <= card.x + CARD_WIDTH / 2 &&
    y >= card.y - CARD_HEIGHT / 2 &&
    y <= card.y + CARD_HEIGHT / 2
  );
}

function normalizePointerType(value: string): PointerKind | null {
  if (value === "mouse" || value === "touch" || value === "pen") {
    return value;
  }
  return null;
}

function canPlay(): boolean {
  if (!challenge || roundComplete || roundExpired) {
    return false;
  }
  if (performance.now() - roundStartedAt >= ROUND_LIMIT_MS) {
    roundExpired = true;
    statusLabel.textContent = "Time expired. Start again from the protected page for a new challenge.";
    return false;
  }
  if (events.length >= MAX_EVENTS) {
    roundExpired = true;
    statusLabel.textContent = "The event limit was reached. Start again from the protected page.";
    return false;
  }
  if (Date.parse(challenge.expiresAt) <= Date.now()) {
    roundExpired = true;
    statusLabel.textContent = "This challenge expired. Start again from the protected page.";
    return false;
  }
  return true;
}

function showError(message: string): void {
  loadingMessage.textContent = message;
  statusLabel.textContent = message;
  loadingOverlay.classList.add("error-overlay");
  timerLabel.textContent = "CHALLENGE UNAVAILABLE";
  roundLabel.textContent = "NO ACTIVE ROUND";
}

function requiredElement<T extends HTMLElement>(id: string): T {
  const element = document.getElementById(id);
  if (!element) {
    throw new Error(`Game UI is missing #${id}`);
  }
  return element as T;
}

function roundedRectPath(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  width: number,
  height: number,
  radius: number,
): void {
  const corner = Math.min(radius, width / 2, height / 2);
  ctx.beginPath();
  ctx.moveTo(x + corner, y);
  ctx.arcTo(x + width, y, x + width, y + height, corner);
  ctx.arcTo(x + width, y + height, x, y + height, corner);
  ctx.arcTo(x, y + height, x, y, corner);
  ctx.arcTo(x, y, x + width, y, corner);
  ctx.closePath();
}
