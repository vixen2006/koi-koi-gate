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
