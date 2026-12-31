# Koi-Koi Gate Specification

## Product

Koi-Koi Gate is an API gateway that challenges suspicious traffic with an original flower-card matching game and explains every decision. It makes botting more expensive rather than claiming to make it impossible.

## Technical decisions

- Java 21 and Spring Boot provide the gateway and verifier.
- Spring Cloud Gateway proxies browser-facing routes.
- Python is used only for the ML model.
- Redis stores counters and challenge state.
- PostgreSQL stores decision logs.
- The game, dashboard, and bots use TypeScript.
- Human training data comes only from real people who opt in and consent.

## Core behavior

- Scores range from 0 to 1; higher scores mean more bot-like behavior.
- Scores below 0.3 pass.
- Scores from 0.3 through 0.7 receive a two-round challenge.
- Scores from 0.7 through 0.9 receive a three-round challenge.
- Scores above 0.9 are blocked or slowed down.
- A valid API key skips the game but retains its own configurable Redis-backed fixed-window rate limit; it does not bypass high-risk blocks or throttles.
- Pass tokens are JWTs with a 10-minute default lifetime, bound to the IP and session, and must be single use.

## Safety and quality

- Never trust the client.
- Never place secrets in Git.
- Never fake test results or invent measurements.
- Every feature requires tests.
- Report real command output.
- Do only the current task.
