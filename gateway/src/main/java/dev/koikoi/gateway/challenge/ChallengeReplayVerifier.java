package dev.koikoi.gateway.challenge;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class ChallengeReplayVerifier {

    static final int ROUND_LIMIT_MILLIS = 15_000;
    static final int MAX_EVENTS = 500;
    private static final long SUBMISSION_GRACE_MILLIS = 2_000;
    private static final double MAX_POINTER_SPEED = 4;
    private static final double MOVEMENT_TOLERANCE = 35;
    private static final double CANVAS_WIDTH = 960;
    private static final double CANVAS_HEIGHT = 640;
    private static final double CARD_WIDTH = 156;
    private static final double CARD_HEIGHT = 204;
    private static final double TARGET_X = 88;
    private static final double TARGET_Y = 190;
    private static final double TARGET_WIDTH = 238;
    private static final double TARGET_HEIGHT = 304;

    static boolean roundTimedOut(Instant roundStartedAt, Instant now) {
        if (roundStartedAt == null) {
            return false;
        }
        long elapsed = Duration.between(roundStartedAt, now).toMillis();
        return elapsed < 0 || elapsed > ROUND_LIMIT_MILLIS + SUBMISSION_GRACE_MILLIS;
    }

    Verification verify(
            int seed,
            int expectedRound,
            Instant roundStartedAt,
            Instant submittedAt,
            SolveRequest request) {
        validateRequest(request, roundStartedAt, submittedAt);
        ChallengePuzzle.Puzzle puzzle = ChallengePuzzle.create(seed, expectedRound);
        List<PointerEvent> events = request.events();
        PointerEvent down = events.get(0);
        if (!"pointerdown".equals(down.type())) {
            throw unprocessable("The replay must start with pointerdown");
        }

        ChallengePuzzle.Card selectedCard = findCard(puzzle, down);
        if (selectedCard == null) {
            throw unprocessable("The pointerdown did not select a game card");
        }

        PointerEvent last = events.get(events.size() - 1);
        if (!"pointerup".equals(last.type()) && !"pointercancel".equals(last.type())) {
            throw unprocessable("The replay must end with pointerup or pointercancel");
        }

        boolean targetDrop = "pointerup".equals(last.type())
                && isInside(
                        last.x(),
                        last.y(),
                        TARGET_X,
                        TARGET_Y,
                        TARGET_WIDTH,
                        TARGET_HEIGHT);
        return new Verification(targetDrop && selectedCard.month() == puzzle.targetMonth());
    }

    private static void validateRequest(
            SolveRequest request,
            Instant roundStartedAt,
            Instant submittedAt) {
        if (request == null
                || request.round() == null
                || request.pointerType() == null
                || request.events() == null) {
            throw badRequest("Round, pointer type, and events are required");
        }
        if (!isSupportedPointerType(request.pointerType())) {
            throw badRequest("Pointer type is not supported");
        }
        List<PointerEvent> events = request.events();
        if (events.size() > MAX_EVENTS) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Too many pointer events");
        }
        if (events.size() < 2) {
            throw badRequest("At least two pointer events are required");
        }

        long elapsedOnServer = Duration.between(roundStartedAt, submittedAt).toMillis();
        if (roundTimedOut(roundStartedAt, submittedAt)) {
            throw unprocessable("The round was submitted after its time limit");
        }

        int previousTime = -1;
        PointerEvent previous = null;
        for (int index = 0; index < events.size(); index++) {
            PointerEvent event = events.get(index);
            if (event == null
                    || event.t() == null
                    || event.x() == null
                    || event.y() == null
                    || event.type() == null
                    || event.pointerType() == null) {
                throw badRequest("Every pointer event must include time, coordinates, type, and pointer type");
            }
            if (!isSupportedPointerType(event.pointerType())
                    || !request.pointerType().equals(event.pointerType())) {
                throw badRequest("All pointer events must use the submitted pointer type");
            }
            if (!Double.isFinite(event.x()) || !Double.isFinite(event.y())) {
                throw unprocessable("Pointer coordinates must be finite");
            }
            if (event.t() < 0
                    || event.t() > ROUND_LIMIT_MILLIS
                    || event.t() < previousTime) {
                throw unprocessable("Pointer event timestamps are outside the round or out of order");
            }
            if (event.t() > elapsedOnServer + 250) {
                throw unprocessable("Pointer event time is ahead of the server round clock");
            }
            if (event.x() < 0
                    || event.x() > CANVAS_WIDTH
                    || event.y() < 0
                    || event.y() > CANVAS_HEIGHT) {
                throw unprocessable("Pointer coordinates are outside the game canvas");
            }

            String expectedType = index == 0
                    ? "pointerdown"
                    : index == events.size() - 1
                            ? null
                            : "pointermove";
            if (expectedType != null && !expectedType.equals(event.type())) {
                throw unprocessable("Pointer events must contain one down, zero or more moves, then one release");
            }
            if (expectedType == null
                    && !"pointerup".equals(event.type())
                    && !"pointercancel".equals(event.type())) {
                throw unprocessable("The final pointer event must release or cancel the pointer");
            }
            if (previous != null) {
                double distance = Math.hypot(event.x() - previous.x(), event.y() - previous.y());
                long elapsed = event.t() - previous.t();
                if (distance > MAX_POINTER_SPEED * elapsed + MOVEMENT_TOLERANCE) {
                    throw unprocessable("Pointer movement exceeds the replay speed limit");
                }
            }
            previousTime = event.t();
            previous = event;
        }
    }

    private static ChallengePuzzle.Card findCard(
            ChallengePuzzle.Puzzle puzzle,
            PointerEvent event) {
        List<ChallengePuzzle.Card> cards = puzzle.cards();
        for (int index = cards.size() - 1; index >= 0; index--) {
            ChallengePuzzle.Card card = cards.get(index);
            double elapsedSeconds = event.t() / 1000.0;
            double x = reflectedPosition(card.homeX(), card.velocityX(), elapsedSeconds, 28);
            double y = reflectedPosition(card.homeY(), card.velocityY(), elapsedSeconds, 18);
            if (isInside(
                    event.x(),
                    event.y(),
                    x - CARD_WIDTH / 2,
                    y - CARD_HEIGHT / 2,
                    CARD_WIDTH,
                    CARD_HEIGHT)) {
                return card;
            }
        }
        return null;
    }

    private static double reflectedPosition(
            double home,
            double velocity,
            double elapsedSeconds,
            double range) {
        double period = range * 2;
        double phase = (range + velocity * elapsedSeconds) % period;
        if (phase < 0) {
            phase += period;
        }
        return phase <= range
                ? home - range + phase
                : home + range - (phase - range);
    }

    private static boolean isInside(
            double x,
            double y,
            double left,
            double top,
            double width,
            double height) {
        return x >= left && x <= left + width && y >= top && y <= top + height;
    }

    private static boolean isSupportedPointerType(String pointerType) {
        return "mouse".equals(pointerType) || "touch".equals(pointerType) || "pen".equals(pointerType);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException unprocessable(String message) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }

    record Verification(boolean solved) {
    }
}
