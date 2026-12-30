# Koi-Koi Gate

Koi-Koi Gate is an open API gateway that challenges suspicious traffic with a flower-card game and explains each decision.

## Repository layout

- `gateway/` — Java and Spring Cloud Gateway service
- `demo-api/` — Java and Spring Boot mock API
- `game/` — TypeScript and HTML Canvas browser game
- `dashboard/` — React and Recharts administration dashboard
- `bots/` — Playwright and k6 attack tools
- `ml/` — Python XGBoost model and FastAPI service
- `infra/` — Docker Compose and infrastructure configuration
- `docs/` — project specification and reports

## Project rules

The gateway and verifier are Java and Spring Boot. Python is used only for the ML model. Redis holds counters and challenge state, while PostgreSQL stores decision logs.

Implementation starts from the API contract in `docs/api-contract.md` and follows the staged build playbook. No real institution branding or film names or art should be used.

## Local backend

Requirements: Docker Desktop with the Linux container engine running.

Start the gateway, demo API, Redis, and PostgreSQL:

```powershell
docker compose --env-file .env.example -f infra/docker-compose.yml up --build
```

Then open `http://localhost:8080/api/v1/ping`. The gateway should return the demo API status and database readiness. The services are also available directly at `http://localhost:8081` (demo API), `http://localhost:8080/actuator/health` (gateway health), and `http://localhost:8081/actuator/health` (demo API health).

The local mock API provides:

- `POST /api/v1/auth/login` — accepts non-empty mock credentials and returns a short-lived demo session ID.
- `POST /api/v1/otp/send` — validates an email address and returns a mock delivery acknowledgement; it does not send email.
- `GET /api/v1/trains?from=Pune&to=Mumbai` — searches seeded fictional services and available seats.
- `POST /api/v1/bookings` — reserves 1–6 seats atomically; returns `409 Conflict` if the requested seats are no longer available.

The gateway records request counts, timing gaps, path diversity, and header-presence signals in Redis with a 30-minute default TTL. Identity values and normalized paths are keyed with HMAC-SHA-256 before they are used as Redis keys or path fingerprints. Set `KOIKOI_COUNTER_HASH_SECRET` to a long random secret outside this local demo configuration. `X-Forwarded-For` is ignored unless the connecting proxy matches a CIDR in `KOIKOI_TRUSTED_PROXIES` (comma-separated).

For each request, the gateway also calculates a normalized, explainable bot score from request speed, timing regularity, unusually short gaps, path diversity, and browser-header presence. The score and up to three plain-language reasons are attached to the request exchange for later policy stages; this stage does not block or challenge traffic. Scoring thresholds and feature weights are configurable under `koikoi.scoring`.

The escalation policy attaches a `PASS`, `CHALLENGE` (2 or 3 rounds), `THROTTLE`, or `BLOCK` decision to the exchange based on configurable score thresholds. The default policy passes scores below `0.3`, assigns two rounds from `0.3` to below `0.7`, three rounds from `0.7` through `0.9`, and throttles scores above `0.9`. Challenge decisions now return the contract-compatible `429` response and save active challenge state in Redis for 10 minutes. `GET /_koi/challenges/{id}` returns that state until it expires; expired state is retained for one hour to return `410 Gone`. Override the high-risk verdict with `KOIKOI_HIGH_RISK_VERDICT=BLOCK` or `THROTTLE`; high-risk enforcement remains a later stage.

The challenge response points to the Match the Month canvas at `/_koi/`. Open it with the challenge ID from the `X-KoiKoi-Challenge` response header, for example `http://localhost:8080/_koi/?challengeId=<id>`. The game submits timestamped mouse, touch, or pen events to `POST /_koi/challenges/{id}/solve`; the gateway reproduces the round from its seed, checks the drag and timing, and advances the challenge in Redis. Each round has a 15-second server-side limit and three attempts. Pass-token issuance and ML scoring remain later stages. Build and test the frontend with `cd game`, `npm ci`, `npm test`, and `npm run build`. Docker builds the game assets into the gateway automatically.

Stop the services with `docker compose -f infra/docker-compose.yml down`; add `-v` only when you intend to remove the local Redis and PostgreSQL data.
