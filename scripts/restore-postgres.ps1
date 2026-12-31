param(
    [Parameter(Mandatory = $true)]
    [string]$BackupFile
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path -LiteralPath $BackupFile)) {
    throw "Backup file not found: $BackupFile"
}

$resolvedBackup = (Resolve-Path -LiteralPath $BackupFile).Path

Write-Output "Restoring $resolvedBackup"
Get-Content -LiteralPath $resolvedBackup -Raw |
    docker compose --env-file .env.example -f infra/docker-compose.yml exec -T postgres `
        psql -U koikoi -d koikoi
