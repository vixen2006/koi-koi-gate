[CmdletBinding(SupportsShouldProcess = $true, ConfirmImpact = "High")]
param(
    [Parameter(Mandatory = $true)]
    [string]$BackupFile,
    [ValidatePattern("^[a-zA-Z_][a-zA-Z0-9_]*$")]
    [string]$TargetDatabase = "koikoi"
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path -LiteralPath $BackupFile)) {
    throw "Backup file not found: $BackupFile"
}

$resolvedBackup = (Resolve-Path -LiteralPath $BackupFile).Path
$header = Get-Content -LiteralPath $resolvedBackup -TotalCount 1
if ($header -ne "--") {
    throw "Backup file does not look like a PostgreSQL plain SQL dump"
}

if ($PSCmdlet.ShouldProcess("$TargetDatabase in the local PostgreSQL container", "Restore $resolvedBackup")) {
    $containerBackup = "/tmp/koikoi-restore-$([guid]::NewGuid().ToString('N')).sql"
    docker compose --env-file .env.example -f infra/docker-compose.yml cp `
        $resolvedBackup "postgres:$containerBackup"
    if ($LASTEXITCODE -ne 0) {
        throw "Could not copy backup into PostgreSQL container"
    }
    try {
        docker compose --env-file .env.example -f infra/docker-compose.yml exec -T postgres `
            psql -v ON_ERROR_STOP=1 -U koikoi -d $TargetDatabase -f $containerBackup
        if ($LASTEXITCODE -ne 0) {
            throw "PostgreSQL restore failed with exit code $LASTEXITCODE"
        }
    } finally {
        docker compose --env-file .env.example -f infra/docker-compose.yml exec -T postgres `
            rm -f $containerBackup | Out-Null
    }
    Write-Output "Restored $resolvedBackup into $TargetDatabase"
}
