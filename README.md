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

Stop the services with `docker compose -f infra/docker-compose.yml down`; add `-v` only when you intend to remove the local Redis and PostgreSQL data.
