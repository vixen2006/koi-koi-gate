$ErrorActionPreference = "Stop"

$backupDirectory = Join-Path (Resolve-Path ".").Path "backups/postgres"
New-Item -ItemType Directory -Force -Path $backupDirectory | Out-Null
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$backupFile = Join-Path $backupDirectory "koikoi-$timestamp.sql"

docker compose --env-file .env.example -f infra/docker-compose.yml exec -T postgres `
    pg_dump -U koikoi -d koikoi --clean --if-exists |
    Set-Content -Encoding ascii $backupFile

Write-Output $backupFile
