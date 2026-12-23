param([string]$Image='eatzy-ai-review-locked:local')
$ErrorActionPreference='Stop'
$taskName='eatzy-audit-ai-'+[guid]::NewGuid().ToString('N').Substring(0,12)
$redisId=$null
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $redisId=& docker create --name $taskName --label purpose=eatzy-isolated-audit --memory=96m redis:7-alpine
    if($LASTEXITCODE -ne 0 -or $redisId -notmatch '^[a-f0-9]{64}$'){throw 'Could not create isolated Redis'}
    & docker start $redisId | Out-Null
    if($LASTEXITCODE -ne 0){throw 'Could not start isolated Redis'}
    $ready=$false
    for($i=0;$i -lt 15;$i++){
        $pong=& docker exec $redisId redis-cli ping
        if($LASTEXITCODE -eq 0 -and $pong -eq 'PONG'){$ready=$true;break}
        Start-Sleep -Seconds 1
    }
    if(-not $ready){throw 'Isolated Redis not ready'}
    $taskTests=(Resolve-Path 'eatzy-ai-service/tests').Path
    & docker run --rm --read-only --network ('container:'+$redisId.Trim()) --tmpfs /tmp:rw,nosuid,size=64m `
        -e EUREKA_DISABLED=true -e GEMINI_API_KEY=synthetic-test-key -e EATZY_AUDIT_REDIS=true `
        --mount "type=bind,source=$taskTests,target=/app/tests,readonly" --entrypoint python $Image -B -m unittest discover -s /app/tests -v
    if($LASTEXITCODE -ne 0){throw 'AI tests failed'}
} finally {
    if($redisId -match '^[a-f0-9]{64}$'){& docker rm --force $redisId | Out-Null}
    Pop-Location
}
