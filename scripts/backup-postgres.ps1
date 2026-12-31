$ErrorActionPreference = "Stop"

$backupDirectory = Join-Path (Resolve-Path ".").Path "backups/postgres"
New-Item -ItemType Directory -Force -Path $backupDirectory | Out-Null
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$backupFile = Join-Path $backupDirectory "koikoi-$timestamp.sql"

$dump = docker compose --env-file .env.example -f infra/docker-compose.yml exec -T postgres `
    pg_dump -U koikoi -d koikoi --clean --if-exists --no-owner --no-privileges
if ($LASTEXITCODE -ne 0) {
    throw "PostgreSQL backup failed with exit code $LASTEXITCODE"
}
if (-not $dump -or -not ($dump -join "`n").StartsWith("--")) {
    throw "PostgreSQL backup output is empty or malformed"
}
[System.IO.File]::WriteAllText(
    $backupFile,
    (($dump -join "`n") + "`n"),
    [System.Text.UTF8Encoding]::new($false))

Write-Output $backupFile
