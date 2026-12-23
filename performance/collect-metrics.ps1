[CmdletBinding()]
param(
    [ValidateRange(1,3600)][int]$DurationSeconds = 60,
    [ValidateRange(1,60)][int]$IntervalSeconds = 5,
    [int[]]$Ports = @(8080,8081,8082,8083,8084,8085,8086,8087,8088),
    [switch]$SkipDocker
)
$ErrorActionPreference = 'Stop'
$utf8 = New-Object System.Text.UTF8Encoding($false)
$metricsRoot = Join-Path $PSScriptRoot ('results/metrics-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
New-Item -ItemType Directory -Force -Path $metricsRoot | Out-Null
foreach ($port in $Ports) { if ($port -lt 1 -or $port -gt 65535) { throw 'Invalid local port' } }
$started = [DateTime]::UtcNow
do {
    $stamp = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')
    $generatorStats = @(Get-Process -Name k6 -ErrorAction SilentlyContinue | Select-Object Id,CPU,WorkingSet64,PrivateMemorySize64,HandleCount,@{Name='ThreadCount';Expression={$_.Threads.Count}})
    [System.IO.File]::WriteAllText((Join-Path $metricsRoot "$stamp-load-generator.json"), (ConvertTo-Json -InputObject $generatorStats -Depth 3), $utf8)
    if (-not $SkipDocker) {
        try {
            $dockerLines = & docker stats --no-stream --format '{{json .}}' 2>$null
            if ($LASTEXITCODE -eq 0) { [System.IO.File]::WriteAllLines((Join-Path $metricsRoot "$stamp-containers.jsonl"), [string[]]$dockerLines, $utf8) }
            else { Write-Warning 'Docker stats unavailable; record container resources separately.' }
        } catch { Write-Warning 'Docker stats unavailable; record container resources separately.' }
    }
    foreach ($port in $Ports) {
        try {
            $metricsResponse = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:$port/actuator/prometheus" -TimeoutSec 3
            # Retain relevant metric series only; do not export env/config/request bodies.
            $metricLines = @($metricsResponse.Content -split "`n" | Where-Object { $_ -match '^(http_server_requests|spring_cloud_gateway|jvm_|process_cpu|process_uptime|system_cpu|hikaricp_|tomcat_|executor_|jdbc_|kafka_|lettuce_|reactor_netty_)' })
            [System.IO.File]::WriteAllLines((Join-Path $metricsRoot "$stamp-port-$port.prom"), [string[]]$metricLines, $utf8)
        } catch { Write-Warning "Local metrics unavailable on port $port; do not expose management endpoints just to run this collector." }
    }
    $elapsedSeconds = ([DateTime]::UtcNow - $started).TotalSeconds
    if ($elapsedSeconds -lt $DurationSeconds) { Start-Sleep -Seconds ([Math]::Min($IntervalSeconds, [Math]::Ceiling($DurationSeconds - $elapsedSeconds))) }
} while (([DateTime]::UtcNow - $started).TotalSeconds -lt $DurationSeconds)
Write-Output "Metrics saved under $metricsRoot"
