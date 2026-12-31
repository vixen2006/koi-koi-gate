# Koi-Koi Gate Operations Runbook

## Local startup

```powershell
docker compose --env-file .env.example -f infra/docker-compose.yml up --build -d
```

Verify `gateway`, `demo-api`, `postgres`, `redis`, `prometheus`, `grafana`, and `alertmanager` are healthy.

## Service URLs

- Gateway: `http://127.0.0.1:8080`
- Dashboard: `http://127.0.0.1:8080/dashboard/`
- Prometheus: `http://127.0.0.1:9090`
- Alertmanager: `http://127.0.0.1:9093`
- Grafana: `http://127.0.0.1:3000`
- Demo API: `http://127.0.0.1:8081`

## Health checks

```powershell
docker compose --env-file .env.example -f infra/docker-compose.yml ps
Invoke-RestMethod 'http://127.0.0.1:9090/api/v1/query?query=up'
Invoke-RestMethod http://127.0.0.1:9090/-/healthy
Invoke-RestMethod http://127.0.0.1:9093/-/healthy
Invoke-RestMethod http://127.0.0.1:3000/api/health
```

Spring Boot management endpoints listen on private Compose port `8082`, which is not published to the host. Check application health through the Compose health status and Prometheus targets (`http://127.0.0.1:9090/targets`).

## PostgreSQL backup

Use the named backup script before migrations or destructive recovery tests:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\backup-postgres.ps1
```

Backups are written to `backups/postgres/` and use the local Compose credentials.

## PostgreSQL restore

Restore requires an explicitly selected backup file and an existing database container:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\restore-postgres.ps1 -BackupFile "backups/postgres/koikoi-YYYYMMDD-HHMMSS.sql"
```

Restore overwrites database rows. Use it only after a data-loss incident or in an isolated environment.

## Redis recovery

Redis state is persisted through `redis-data`. Challenge state and counters are derived or retryable state. Before a full reset, stop the stack and preserve the volume:

```powershell
docker compose --env-file .env.example -f infra/docker-compose.yml stop redis
docker compose --env-file .env.example -f infra/docker-compose.yml start redis
```

Do not use `down -v` unless all local state is intentionally disposable.

Protected requests fail closed: Redis traffic-recording errors stop gateway processing, and PostgreSQL decision-log write failures prevent protected requests from being forwarded. Restore the unavailable dependency and verify health before retrying. Redis AOF persists its expiring challenge/counter state; PostgreSQL remains authoritative for decision history.

## Alert response

1. Check Prometheus targets.
2. Check gateway and demo API health.
3. Inspect PostgreSQL and Redis container health.
4. Use Grafana to correlate JVM, request, and decision volume.
5. Use Alertmanager for active and resolved alert state.
6. Preserve logs and metric snapshots before restarting services.

Alertmanager currently retains and displays alerts locally; it has no external email/chat receiver configured. Production deployments must configure a receiver, secret storage, delivery testing, and an on-call owner.

## Production boundary

The Compose configuration is for local development. It binds published ports to loopback and keeps Actuator on a private, unpublished port. For deployment, use unique managed secrets, TLS at a trusted ingress, firewall/network policies, authenticated monitoring access, restricted administrative ports, external alert routing, and managed database backups. Never deploy `.env.example` values.

## Stop and rollback

Stop containers without deleting state:

```powershell
docker compose --env-file .env.example -f infra/docker-compose.yml stop
```

For application rollback, rebuild the gateway and demo API from the selected Git commit, then restart the stack:

```powershell
git switch master
docker compose --env-file .env.example -f infra/docker-compose.yml up --build -d gateway demo-api
```
