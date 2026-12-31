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
Invoke-RestMethod http://127.0.0.1:8080/actuator/health
Invoke-RestMethod http://127.0.0.1:8081/actuator/health
Invoke-RestMethod http://127.0.0.1:9090/-/healthy
Invoke-RestMethod http://127.0.0.1:9093/-/healthy
Invoke-RestMethod http://127.0.0.1:3000/api/health
```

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

## Alert response

1. Check Prometheus targets.
2. Check gateway and demo API health.
3. Inspect PostgreSQL and Redis container health.
4. Use Grafana to correlate JVM, request, and decision volume.
5. Use Alertmanager for active and resolved alert state.
6. Preserve logs and metric snapshots before restarting services.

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
