# Koi-Koi Gate

Koi-Koi Gate is an open API gateway that challenges suspicious traffic with a flower-card game and explains each decision.

## Repository layout

- `gateway/` — Java and Spring Cloud Gateway service
- `demo-api/` — Java and Spring Boot mock API
- `game/` — TypeScript and HTML Canvas browser game
- `dashboard/` — React and Recharts administration dashboard
- `bots/` — bounded Playwright and k6 traffic simulations
- `ml/` — Python XGBoost model and FastAPI service
- `infra/` — Docker Compose and infrastructure configuration
- `docs/` — project specification and reports

## Project rules

The gateway and verifier are Java and Spring Boot. Python is used only for the ML model. Redis holds counters and challenge state, while PostgreSQL stores decision logs.

Implementation starts from the API contract in `docs/api-contract.md` and follows the staged build playbook. No real institution branding or film names or art should be used.

## Continuous integration

GitHub Actions runs tests and production builds for the game, dashboard, and bots, verifies the Java backend, then starts the Compose stack and smoke-tests gateway routing, database readiness, and dashboard authorization/privacy. ML remains outside this workflow.

## Local backend

Requirements: Docker Desktop with the Linux container engine running.

Start the gateway, demo API, Redis, and PostgreSQL:

```powershell
docker compose --env-file .env.example -f infra/docker-compose.yml up --build
```

The gateway and demo API run Spring Boot health and Prometheus endpoints on a separate, un-published management port inside the Compose network. They are not exposed on the public application ports. Prometheus scrapes them internally:

- `http://gateway:8082/actuator/prometheus`
- `http://demo-api:8082/actuator/prometheus`

The gateway records `koikoi_gateway_decisions_total` with a `verdict` label for PASS, CHALLENGE, BLOCK, and THROTTLE decisions. These endpoints provide local JVM, HTTP, database, Redis, and gateway telemetry for bounded monitoring; do not expose them publicly without access controls.

Stage 24 adds local Prometheus and Grafana services:

- Prometheus: `http://localhost:9090`
- Grafana: `http://localhost:3000`
- Provisioned dashboard: **Koi-Koi Gate Overview**
- Grafana credentials: `admin` / `koikoi-local` from `.env.example`

Prometheus scrapes gateway and demo API `/actuator/prometheus` endpoints every 15 seconds over the private Compose network. Grafana is provisioned with that datasource and the local overview dashboard automatically. The services retain only local demo data; Prometheus keeps seven days and Grafana uses a named local volume. All monitoring host ports bind to loopback. Set a unique `GRAFANA_ADMIN_PASSWORD` in a local `.env`; the checked-in example value is only for disposable local development and must never be reused in deployment.

Stage 25 adds local Prometheus alert rules and Alertmanager:

- Alertmanager: `http://localhost:9093`
- Gateway and demo API downtime alerts
- Gateway 5xx error-rate alerts
- JVM heap-usage alerts for either Java service
- Alert delivery is intentionally contained to local Alertmanager; no external notification channel or secret is configured

Then open `http://localhost:8080/api/v1/ping`. The gateway should return the demo API status and database readiness. The demo API is also available directly at `http://localhost:8081`. Actuator endpoints are not exposed on either application port; check target health through Prometheus at `http://localhost:9090/targets`.

The local mock API provides:

- `POST /api/v1/auth/login` — accepts non-empty mock credentials and returns a short-lived demo session ID.
- `POST /api/v1/otp/send` — validates an email address and returns a mock delivery acknowledgement; it does not send email.
- `GET /api/v1/trains?from=Pune&to=Mumbai` — searches seeded fictional services and available seats.
- `POST /api/v1/bookings` — reserves 1–6 seats atomically; returns `409 Conflict` if the requested seats are no longer available.

The gateway records request counts, timing gaps, path diversity, and header-presence signals in Redis with a 30-minute default TTL. Identity values and normalized paths are keyed with HMAC-SHA-256 before they are used as Redis keys or path fingerprints. Set `KOIKOI_COUNTER_HASH_SECRET` to a long random secret outside this local demo configuration. `X-Forwarded-For` is ignored unless the connecting proxy matches a CIDR in `KOIKOI_TRUSTED_PROXIES` (comma-separated).

Optional API keys are sent in `X-API-Key`. Configure their SHA-256 hex digests (not the raw keys) as a comma-separated `KOIKOI_API_KEY_SHA256` value. Valid keys bypass the game challenge but remain subject to their own Redis-backed fixed-window limit, defaulting to 60 requests per 60 seconds. Tune it with `KOIKOI_API_KEY_MAX_REQUESTS` and `KOIKOI_API_KEY_WINDOW_SECONDS`; high-risk `BLOCK` and `THROTTLE` verdicts still apply.

Protected API decisions are synchronously stored in PostgreSQL through an internal demo-API endpoint. The log stores the client IP, an IP/session binding fingerprint, an API-key digest when applicable, score, verdict, and reasons; it never stores raw session IDs, API keys, pass tokens, or full headers. A scheduled job clears the IP and identity fingerprints after 30 days while preserving decision evidence for analytics; set `KOIKOI_DECISION_IDENTITY_RETENTION` to an ISO-8601 duration to change the period. Set `KOIKOI_INTERNAL_API_TOKEN` to the same unique secret (at least 32 bytes) for the gateway and demo API outside this local example. A logging/database failure prevents the protected request from being forwarded, rather than silently dropping its audit record.

For each request, the gateway also calculates a normalized, explainable bot score from request speed, timing regularity, unusually short gaps, path diversity, and browser-header presence. The score and up to three plain-language reasons are attached to the request exchange for later policy stages; this stage does not block or challenge traffic. Scoring thresholds and feature weights are configurable under `koikoi.scoring`.

The escalation policy attaches a `PASS`, `CHALLENGE` (2 or 3 rounds), `THROTTLE`, or `BLOCK` decision to the exchange based on configurable score thresholds. The default policy passes scores below `0.3`, assigns two rounds from `0.3` to below `0.7`, three rounds from `0.7` through `0.9`, and throttles scores above `0.9`. Challenge decisions return the contract-compatible `429` response and save active challenge state in Redis for 10 minutes. `GET /_koi/challenges/{id}` returns that state until it expires; expired state is retained for one hour to return `410 Gone`. Override the high-risk verdict with `KOIKOI_HIGH_RISK_VERDICT=BLOCK` or `THROTTLE`: blocking returns `403`, while throttling returns `429` with `Retry-After: 1`. A valid single-use pass token is consumed before high-risk enforcement and allows its one protected request through.

The challenge response points to the Match the Month canvas at `/_koi/`. Open it with the challenge ID from the `X-KoiKoi-Challenge` response header, for example `http://localhost:8080/_koi/?challengeId=<id>`. The game submits timestamped mouse, touch, or pen events to `POST /_koi/challenges/{id}/solve`; the gateway reproduces the round from its seed, checks the drag and timing, and advances the challenge in Redis. Each round has a 15-second server-side limit and three attempts. Solving all rounds returns a signed, IP/session-bound pass token, which the game retains in tab-scoped session storage as `koikoiPassToken`; send it as `X-KoiKoi-Token` on the next protected API request. The gateway accepts the token once and rejects expired, stolen, or reused tokens. Configure `KOIKOI_JWT_SECRET` to a unique random value outside this local demo. ML scoring remains a later stage. Build and test the frontend with `cd game`, `npm ci`, `npm test`, and `npm run build`. Docker builds the game assets into the gateway automatically.

The read-only decision dashboard is served at `http://localhost:8080/dashboard/`. Enter the value of `KOIKOI_DASHBOARD_API_TOKEN` from your local environment to load decision analytics. Select all time, 24 hours, 7 days, or 30 days to filter totals, trends, and recent decisions, or use **Export CSV** to download up to 1,000 privacy-safe rows for the selected range. The dashboard token is separate from the gateway's internal write token and remains only in browser memory; the dashboard API and CSV export omit IP addresses and session/API-key fingerprints. Build and test it with `cd dashboard`, `npm ci`, `npm test`, and `npm run build`; Docker includes its built assets in the gateway image.

## Local traffic simulations

The TypeScript Playwright probe and bundled k6 smoke test exercise the local gateway only. From `bots/`, run `npm ci`, `npm test`, and `npm run build`. Then run `node src/traffic-simulator.ts burst 8` for a short repeated-path probe or `node src/traffic-simulator.ts paced 8` for a paced two-path probe. The simulator supports 1–12 sequential requests, stops on the first `403` or `429`, and reports status codes only; it never attempts to solve or bypass a challenge.

Run the bundled k6 check from the repository root with Docker Desktop:

```powershell
$botDist = (Resolve-Path bots\dist).Path
docker run --rm -v "${botDist}:/scripts" grafana/k6 run /scripts/k6-smoke.js
```

The k6 test is limited to two virtual users, 20 shared iterations, and 20 seconds maximum; it also stops sending requests after each virtual user observes escalation. Both tools reject non-loopback targets. The default gateway is `http://127.0.0.1:8080` for Playwright and `http://host.docker.internal:8080` for k6 in Docker. Traffic scores aggregate by client IP, so local runs can affect later requests from the same machine until the counter TTL expires.

Stop the services with `docker compose -f infra/docker-compose.yml down`; add `-v` only when you intend to remove the local Redis and PostgreSQL data.

## Final local verification

Run all bounded local health checks with:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\verify-local.ps1
```

PostgreSQL backup and operational recovery commands are documented in [docs/runbook.md](docs/runbook.md).

To exercise challenge replay and token binding/reuse locally, use the test-only Compose overlay:

```powershell
docker compose --env-file .env.example -f infra/docker-compose.yml -f infra/docker-compose.e2e.yml up --build -d
node scripts/challenge-e2e.mjs
```

The overlay challenges every protected request for the test. Return to normal thresholds with `docker compose --env-file .env.example -f infra/docker-compose.yml up -d`.
