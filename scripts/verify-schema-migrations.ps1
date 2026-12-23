param([string]$JavaHome = 'C:\Program Files\Java\jdk-17')
$ErrorActionPreference = 'Stop'
$taskContainer = $null
$taskOriginalJava = $env:JAVA_HOME
$taskOriginalAudit = $env:EATZY_AUDIT_SCHEMA
$taskServices = @('auth','restaurant','order','cart','payment','communication','interaction','system-config')
function Assert-SchemaStep([string]$step) { if ($LASTEXITCODE -ne 0) { throw "$step failed ($LASTEXITCODE)" } }
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $env:JAVA_HOME = $JavaHome
    & docker image inspect mariadb:10.11 --format '{{.Id}}' | Out-Null
    Assert-SchemaStep 'Inspect local MariaDB image'
    $taskName = 'eatzy-schema-' + [guid]::NewGuid().ToString('N').Substring(0,12)
    $taskContainer = & docker create --name $taskName --label purpose=eatzy-isolated-audit `
        --publish 127.0.0.1:13318:3306 --memory=512m --cpus=2 --tmpfs /var/lib/mysql:rw,nosuid,size=256m `
        --env MARIADB_ROOT_PASSWORD=audit-schema-root-only mariadb:10.11
    Assert-SchemaStep 'Create disposable migration fixture'
    $taskContainer = $taskContainer.Trim()
    if ($taskContainer -notmatch '^[a-f0-9]{64}$') { throw 'Unexpected fixture container ID' }
    & docker start $taskContainer | Out-Null
    Assert-SchemaStep 'Start disposable migration fixture'
    $taskReady = $false
    for ($taskAttempt=0; $taskAttempt -lt 45; $taskAttempt++) {
        $taskPolicy = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            & docker exec $taskContainer healthcheck.sh --connect --innodb_initialized *> $null
            $taskProbeExit = $LASTEXITCODE
        } finally { $ErrorActionPreference = $taskPolicy }
        if ($taskProbeExit -eq 0) { $taskReady = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $taskReady) { throw 'Migration fixture did not become ready' }
    $env:EATZY_AUDIT_SCHEMA = 'true'
    $taskGradle = @($taskServices | ForEach-Object { ':eatzy-' + $_ + '-service:schemaTool' })
    & .\gradlew.bat @taskGradle -PschemaMode=verify --no-daemon --no-parallel --console=plain
    Assert-SchemaStep 'Fresh/replay/legacy refusal/checksum/entity validation across eight services'
    $taskReviewIndexes=& docker exec $taskContainer mariadb -uroot -paudit-schema-root-only --batch --skip-column-names `
        audit_interaction -e "SELECT INDEX_NAME,GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='reviews' AND INDEX_NAME IN ('idx_review_customer_created','idx_review_legacy_target_created') GROUP BY INDEX_NAME ORDER BY INDEX_NAME;"
    Assert-SchemaStep 'Read actual migrated review pagination indexes'
    if(($taskReviewIndexes -join '|') -ne "idx_review_customer_created`tcustomer_id,created_at,id|idx_review_legacy_target_created`treview_target,target_name,created_at,id") {
        throw 'Migrated review pagination indexes do not match their required column order'
    }
    $taskPreflight = Get-Content -LiteralPath scripts/sql/legacy-preflight.sql -Raw
    foreach ($taskService in $taskServices) {
        $taskPreflight = $taskPreflight.Replace(('eatzy_' + $taskService.Replace('-','_') + '_db'), ('audit_' + $taskService.Replace('-','')))
    }
    $taskPreflightResult = $taskPreflight | & docker exec -i $taskContainer mariadb -uroot -paudit-schema-root-only --batch --skip-column-names
    Assert-SchemaStep 'Exercise read-only preflight SQL against migrated synthetic schemas'
    if (@($taskPreflightResult).Count -lt 15 -or @($taskPreflightResult | Where-Object { $_ -notmatch "`t0$" }).Count -ne 0) {
        throw 'Unexpected preflight result on empty synthetic schemas'
    }
    $taskDatabases = @($taskServices | ForEach-Object { 'audit_' + $_.Replace('-','') })
    # All names and credentials below are fixed fixture-only values; no .env or owner volumes are read.
    $taskDumpCommand = 'mariadb-dump -uroot -paudit-schema-root-only --single-transaction --routines --events --databases ' + ($taskDatabases -join ' ') + ' > /tmp/schema-backup.sql'
    & docker exec $taskContainer sh -c $taskDumpCommand
    Assert-SchemaStep 'Dump all synthetic service schemas/data'
    foreach ($taskDatabase in $taskDatabases) {
        & docker exec $taskContainer mariadb -uroot -paudit-schema-root-only -e "DROP DATABASE $taskDatabase"
        Assert-SchemaStep 'Remove only the synthetic database before restore'
    }
    & docker exec $taskContainer sh -c 'mariadb -uroot -paudit-schema-root-only < /tmp/schema-backup.sql'
    Assert-SchemaStep 'Restore synthetic dump into empty databases'
    foreach ($taskDatabase in $taskDatabases) {
        $taskServiceName = $taskServices[[Array]::IndexOf($taskDatabases,$taskDatabase)]
        $taskMigrationCount = @(Get-ChildItem -LiteralPath ("eatzy-$taskServiceName-service/src/main/resources/db/migration") -Filter 'V*.sql').Count
        $taskProof = & docker exec $taskContainer mariadb -uroot -paudit-schema-root-only --batch --skip-column-names `
            $taskDatabase -e "SELECT value_text FROM audit_restore_canary WHERE id=1; SELECT COUNT(*) FROM flyway_schema_history WHERE success=1 AND version IS NOT NULL;"
        Assert-SchemaStep 'Read restored canary/history'
        if (($taskProof -join '|') -ne "synthetic-backup-proof|$taskMigrationCount") { throw "Restore verification failed: $taskDatabase" }
    }
    $taskEvidence = @{ capturedAt=[DateTime]::UtcNow.ToString('o'); modules=$taskServices; passed=$true;
        fresh=$true; replay=$true; entityValidation=$true; legacyRefused=$true; checksumRejected=$true;
        syntheticBackupRestore=$true; preflightSql=$true; reviewPaginationIndexes=$true; restaurantTypeSlugUpgrade=$true; productionSchemaAdopted=$false }
    New-Item -ItemType Directory -Force -Path build/review | Out-Null
    [IO.File]::WriteAllText((Join-Path (Get-Location).Path 'build/review/schema-verification.json'),
        ($taskEvidence | ConvertTo-Json -Depth 4), [Text.UTF8Encoding]::new($false))
    Write-Output 'Eight service migrations and synthetic backup/restore passed; existing production DB adoption remains separate.'
} finally {
    $env:JAVA_HOME = $taskOriginalJava
    $env:EATZY_AUDIT_SCHEMA = $taskOriginalAudit
    if ($taskContainer -match '^[a-f0-9]{64}$') {
        & docker rm --force $taskContainer | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning 'Could not remove exact migration fixture container' }
    }
    Pop-Location
}
