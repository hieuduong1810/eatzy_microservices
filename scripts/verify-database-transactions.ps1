param([string]$JavaHome = 'C:\Program Files\Java\jdk-17', [switch]$WithRedis,
    [ValidateSet('eatzy-common','eatzy-auth-service','eatzy-cart-service','eatzy-order-service','eatzy-payment-service','eatzy-restaurant-service','eatzy-interaction-service','eatzy-communication-service')][string]$Service,
    [string]$Tests)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path $PSScriptRoot -Parent
$originalJava = $env:JAVA_HOME
$originalAuditDatabase = $env:EATZY_AUDIT_MARIADB
$containerId = $null
$redisContainerId = $null
$originalAuditRedis = $env:EATZY_AUDIT_REDIS
$containerName = 'eatzy-audit-db-' + [guid]::NewGuid().ToString('N').Substring(0, 12)

function Assert-Success([string]$Operation) {
    if ($LASTEXITCODE -ne 0) { throw "$Operation failed with exit code $LASTEXITCODE" }
}

Push-Location $repoRoot
try {
    if($Tests -and -not $Service){throw 'Tests requires a single Service'}
    $release = Join-Path $JavaHome 'release'
    if (-not (Test-Path -LiteralPath $release) -or
        -not (Select-String -LiteralPath $release -Pattern '^JAVA_VERSION="17\.' -Quiet)) {
        throw 'Provide an installed JDK 17 using -JavaHome.'
    }
    $env:JAVA_HOME = $JavaHome
    $bootMatch=[regex]::Match((Get-Content -LiteralPath build.gradle.kts -Raw),'id\("org.springframework.boot"\) version "([^"]+)"')
    if(-not $bootMatch.Success){throw 'Cannot identify the verified Spring Boot baseline'}
    & docker image inspect mariadb:10.11 --format '{{.Id}}' | Out-Null
    Assert-Success 'Inspect local mariadb:10.11 image (pull it explicitly first if absent)'

    # Disposable test-only credentials. No env file, existing database or host directory is mounted.
    $containerId = & docker create --name $containerName --label purpose=eatzy-isolated-audit `
        --publish 127.0.0.1:13317:3306 --memory=512m --cpus=2 `
        --tmpfs /var/lib/mysql:rw,nosuid,size=256m `
        --env MARIADB_DATABASE=eatzy_audit --env MARIADB_USER=audit `
        --env MARIADB_PASSWORD=audit-local-only --env MARIADB_ROOT_PASSWORD=audit-root-local-only mariadb:10.11
    Assert-Success 'Create disposable test database'
    $containerId = $containerId.Trim()
    if ($containerId -notmatch '^[a-f0-9]{64}$') { throw 'Unexpected container ID; refusing to continue.' }
    & docker start $containerId | Out-Null
    Assert-Success 'Start disposable test database (port 13317 must be free)'

    $ready = $false
    for ($attempt = 0; $attempt -lt 45; $attempt++) {
        # Windows PowerShell treats native stderr as a terminating error under Stop, even when redirected.
        # Connection refusal is expected while the new database initializes; only this probe may fail.
        $probeErrorPolicy = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            & docker exec $containerId healthcheck.sh --connect --innodb_initialized *> $null
            $probeExitCode = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $probeErrorPolicy
        }
        if ($probeExitCode -eq 0) { $ready = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw 'Disposable MariaDB did not become ready in time.' }
    & docker exec $containerId mariadb -uroot -paudit-root-local-only -e `
        "CREATE DATABASE eatzy_audit_communication; GRANT ALL ON eatzy_audit_communication.* TO 'audit'@'%';"
    Assert-Success 'Initialize disposable communication migration schema'
    if ($WithRedis) {
        & docker image inspect redis:7-alpine --format '{{.Id}}' | Out-Null
        Assert-Success 'Inspect local Redis test image'
        $redisContainerId = & docker create --name ($containerName + '-redis') --label purpose=eatzy-isolated-audit `
            --publish 127.0.0.1:16379:6379 --memory=96m --cpus=1 redis:7-alpine
        Assert-Success 'Create disposable Redis'
        $redisContainerId = $redisContainerId.Trim()
        if ($redisContainerId -notmatch '^[a-f0-9]{64}$') { throw 'Invalid Redis container ID' }
        & docker start $redisContainerId | Out-Null
        Assert-Success 'Start disposable Redis'
        $env:EATZY_AUDIT_REDIS = 'true'
    }
    $env:EATZY_AUDIT_MARIADB = 'true'
    # Sequential tasks: fixtures own create-drop tables in the same disposable schema.
    $selectedModules=if($Service){@($Service)}else{@('eatzy-common','eatzy-auth-service','eatzy-cart-service','eatzy-order-service','eatzy-payment-service','eatzy-restaurant-service','eatzy-interaction-service','eatzy-communication-service')}
    $testArguments=@($selectedModules|ForEach-Object{":${_}:test"})
    if($Tests){$testArguments+=@('--tests',$Tests)}
    $testArguments+=@('--rerun-tasks','--no-parallel','--no-daemon','--console=plain')
    & .\gradlew.bat @testArguments
    Assert-Success 'MariaDB transaction/regression tests'
    $testEvidence=@()
    foreach($module in $selectedModules) {
        $total=0;$failed=0;$skipped=0
        foreach($resultFile in Get-ChildItem -LiteralPath (Join-Path $module 'build/test-results/test') -Filter 'TEST-*.xml') {
            [xml]$result=Get-Content -LiteralPath $resultFile.FullName -Raw
            $total += [int]$result.testsuite.tests
            $failed += [int]$result.testsuite.failures + [int]$result.testsuite.errors
            $skipped += [int]$result.testsuite.skipped
        }
        $testEvidence+=@{module=$module;tests=$total;failed=$failed;skipped=$skipped}
    }
    $evidence=@{baseline=$bootMatch.Groups[1].Value;capturedAt=[DateTime]::UtcNow.ToString('o');mariadb=$true;redis=[bool]$WithRedis;testFilter=$Tests;modules=$testEvidence}
    $evidenceName=if($Service){'database-verification-'+$Service+'.json'}else{'database-verification.json'}
    [IO.File]::WriteAllText((Join-Path $repoRoot ('build/review/'+$evidenceName)),($evidence|ConvertTo-Json -Depth 5),[Text.UTF8Encoding]::new($false))
    Write-Output 'MariaDB transaction tests passed. This is not a load or end-to-end test.'
} finally {
    $env:JAVA_HOME = $originalJava
    $env:EATZY_AUDIT_MARIADB = $originalAuditDatabase
    $env:EATZY_AUDIT_REDIS = $originalAuditRedis
    if ($redisContainerId -match '^[a-f0-9]{64}$') {
        & docker rm --force $redisContainerId | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning "Could not remove disposable Redis $redisContainerId" }
    }
    if ($containerId -match '^[a-f0-9]{64}$') {
        # Only the exact container created by this invocation is removed; tmpfs contains test data only.
        & docker rm --force $containerId | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning "Could not remove disposable container $containerId" }
    }
    Pop-Location
}
