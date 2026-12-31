$ErrorActionPreference = "Stop"

function Assert-HttpOk {
    param([string]$Name, [string]$Uri)
    $response = Invoke-WebRequest -UseBasicParsing -Uri $Uri -TimeoutSec 10
    if ($response.StatusCode -lt 200 -or $response.StatusCode -ge 300) {
        throw "$Name returned HTTP $($response.StatusCode)"
    }
    Write-Output "$Name=HTTP $($response.StatusCode)"
}

Assert-HttpOk "Gateway" "http://127.0.0.1:8080/api/v1/ping"
Assert-HttpOk "Decision dashboard" "http://127.0.0.1:8080/dashboard/"
Assert-HttpOk "Demo API" "http://127.0.0.1:8081/api/v1/ping"
Assert-HttpOk "Prometheus" "http://127.0.0.1:9090/-/healthy"
Assert-HttpOk "Alertmanager" "http://127.0.0.1:9093/-/healthy"
Assert-HttpOk "Grafana" "http://127.0.0.1:3000/api/health"

$prometheusTargets = Invoke-RestMethod "http://127.0.0.1:9090/api/v1/targets"
$upTargets = @($prometheusTargets.data.activeTargets | Where-Object { $_.health -eq "up" })
if ($upTargets.Count -lt 2) {
    throw "Prometheus has only $($upTargets.Count) healthy targets"
}
Write-Output "Prometheus targets=$($upTargets.Count)"
