param([switch]$SkipBuild, [switch]$InfrastructureOnly)
$ErrorActionPreference = 'Stop'
$taskDemoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $taskDemoRoot
try {
    if (-not (Test-Path -LiteralPath '.env.demo')) {
        # Start from the public template, never copy the owner's integration credentials.
        $taskDemoText = [IO.File]::ReadAllText((Join-Path $taskDemoRoot '.env.example'))
        $taskDemoText = [regex]::Replace($taskDemoText, '(?m)^JWT_KEYSTORE_FILE=.*$', 'JWT_KEYSTORE_FILE=./local/demo-secrets/eatzy.jks')
        [IO.File]::WriteAllText((Join-Path $taskDemoRoot '.env.demo'), $taskDemoText, [Text.UTF8Encoding]::new($false))
    }
    & (Join-Path $PSScriptRoot 'init-local.ps1') -EnvFile '.env.demo' | Out-Null
    $taskDemoCompose = @('compose','--env-file','.env.demo','-p','eatzy-demo','-f','docker-compose.yml','-f','docker-compose.demo.yml')
    & docker @taskDemoCompose config --quiet
    if ($LASTEXITCODE -ne 0) { throw 'Demo Compose validation failed. Docker Compose >= 2.24.4 is required.' }
    # Validate the resolved merge, not just YAML syntax. Keep secrets in memory only.
    $taskDemoConfigText = & docker @taskDemoCompose config --no-env-resolution --format json | Out-String
    if ($LASTEXITCODE -ne 0) { throw 'Cannot validate demo isolation.' }
    $taskDemoConfig = $taskDemoConfigText | ConvertFrom-Json
    $taskDemoExpectedEnv = @{}
    foreach ($taskDemoLine in [IO.File]::ReadAllLines((Join-Path $taskDemoRoot '.env.demo'))) {
        if ($taskDemoLine -match '^([A-Za-z_][A-Za-z0-9_]*)=(.*)$') {
            $taskDemoExpectedEnv[$Matches[1]] = $Matches[2].Trim().Trim('"').Trim("'")
        }
    }
    foreach ($taskDemoProperty in $taskDemoConfig.services.PSObject.Properties) {
        $taskDemoService = $taskDemoProperty.Value
        if ($taskDemoProperty.Name.StartsWith('eatzy-')) {
            if (-not $taskDemoService.container_name.StartsWith('eatzy-demo-')) { throw 'Refusing demo app with an owner container name.' }
            # Some Compose versions inline env_file even with --no-env-resolution in JSON output.
            # Verify the effective values against the separate demo file without printing them.
            foreach ($taskDemoKey in $taskDemoExpectedEnv.Keys) {
                if ([string]$taskDemoService.environment.$taskDemoKey -cne $taskDemoExpectedEnv[$taskDemoKey]) { throw 'Refusing demo app with credentials/config outside the demo environment.' }
            }
        }
        foreach ($taskDemoPort in $taskDemoService.ports) {
            if ($taskDemoPort.host_ip -ne '127.0.0.1' -or $taskDemoPort.published -notin @('18880','13327','18025')) { throw 'Refusing unintended demo port publication.' }
        }
    }
    if ($InfrastructureOnly) {
        & docker @taskDemoCompose up -d --wait --wait-timeout 180 demo-db demo-mail
    } elseif ($SkipBuild) {
        & docker @taskDemoCompose up -d --no-build --wait --wait-timeout 900
    } else {
        & docker @taskDemoCompose up -d --build --wait --wait-timeout 900
    }
    if ($LASTEXITCODE -ne 0) { throw 'Demo startup failed. Inspect only the eatzy-demo project; existing data was not reset.' }
    Write-Host 'Demo DB: 127.0.0.1:13327. Local SMTP inbox: http://localhost:18025. Gateway: http://localhost:18880 (after application startup).'
    Write-Host 'The seed is imported only when the new demo DB volume is empty. Existing local DB and volumes are preserved.'
} finally { Pop-Location }
