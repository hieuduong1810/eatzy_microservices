param([string]$EnvFile = '.env')
$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path -Parent $PSScriptRoot
$taskEnvPath = [IO.Path]::GetFullPath((Join-Path $taskRoot $EnvFile))
if (-not $taskEnvPath.StartsWith($taskRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'EnvFile must be inside this repository.'
}
if (-not (Test-Path -LiteralPath $taskEnvPath)) {
    Copy-Item -LiteralPath (Join-Path $taskRoot '.env.example') -Destination $taskEnvPath
}
$taskText = [IO.File]::ReadAllText($taskEnvPath)
function Get-LocalValue([string]$Name) {
    $taskMatch = [regex]::Match($taskText, '(?m)^' + [regex]::Escape($Name) + '=(.*)\r?$')
    if ($taskMatch.Success) { return $taskMatch.Groups[1].Value.Trim().Trim('"').Trim("'") }
    return ''
}
$taskKeyFile = Get-LocalValue 'JWT_KEYSTORE_FILE'
if (-not $taskKeyFile) {
    # Match Compose's legacy default without replacing an existing signing identity.
    $taskLegacyKey = 'eatzy-auth-service/src/main/resources/eatzy.jks'
    if (Test-Path -LiteralPath (Join-Path $taskRoot $taskLegacyKey) -PathType Leaf) {
        $taskKeyFile = $taskLegacyKey
    } else {
        throw 'Set JWT_KEYSTORE_FILE in the local env file.'
    }
}
$taskKeyPath = [IO.Path]::GetFullPath((Join-Path $taskRoot $taskKeyFile))
if (-not $taskKeyPath.StartsWith($taskRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Generated keystore must be inside this repository.'
}
if ((Test-Path -LiteralPath $taskKeyPath) -and -not (Get-LocalValue 'JWT_KEYSTORE_PASSWORD')) {
    throw 'Existing keystore requires its matching JWT_KEYSTORE_PASSWORD. Refusing to generate a new password for it; no existing env values were changed.'
}
$taskKeys = @('JWT_KEYSTORE_PASSWORD','OTP_DELIVERY_KEY','INTERNAL_AUTH_TOKEN','INTERNAL_ORDER_TOKEN',
    'INTERNAL_RESTAURANT_TOKEN','INTERNAL_CART_TOKEN','INTERNAL_PAYMENT_TOKEN',
    'INTERNAL_COMMUNICATION_TOKEN','INTERNAL_INTERACTION_TOKEN','EATZY_METRICS_TOKEN')
$taskRng = [Security.Cryptography.RandomNumberGenerator]::Create()
try {
    foreach ($taskKey in $taskKeys) {
        if (-not [string]::IsNullOrWhiteSpace((Get-LocalValue $taskKey))) { continue }
        $taskBytes = New-Object byte[] 32
        $taskRng.GetBytes($taskBytes)
        $taskValue = [Convert]::ToBase64String($taskBytes)
        $taskPattern = '(?m)^' + [regex]::Escape($taskKey) + '=.*\r?$'
        if ([regex]::IsMatch($taskText, $taskPattern)) {
            $taskText = [regex]::Replace($taskText, $taskPattern, "$taskKey=$taskValue")
        } else { $taskText += "`n$taskKey=$taskValue`n" }
    }
} finally { $taskRng.Dispose() }
[IO.File]::WriteAllText($taskEnvPath, $taskText, (New-Object Text.UTF8Encoding($false)))
$taskMonitoringName = if ([IO.Path]::GetFileName($taskEnvPath) -eq '.env') { 'monitoring' } else { [IO.Path]::GetFileName($taskEnvPath) + '.monitoring' }
$taskMonitoringDirectory = Join-Path (Split-Path -Parent $taskEnvPath) ('local/' + $taskMonitoringName)
$taskMetricsToken = Get-LocalValue 'EATZY_METRICS_TOKEN'
if ($taskMetricsToken.Length -lt 32 -or $taskMetricsToken.Length -gt 512) { throw 'EATZY_METRICS_TOKEN must contain 32..512 characters; existing values were not replaced.' }
New-Item -ItemType Directory -Force -Path $taskMonitoringDirectory | Out-Null
[IO.File]::WriteAllText((Join-Path $taskMonitoringDirectory 'metrics-token'), $taskMetricsToken, (New-Object Text.UTF8Encoding($false)))
$taskGrafanaPasswordFile = Join-Path $taskMonitoringDirectory 'grafana-admin-password'
if (-not (Test-Path -LiteralPath $taskGrafanaPasswordFile)) {
    $taskMonitoringRng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $taskMonitoringBytes = New-Object byte[] 32
        $taskMonitoringRng.GetBytes($taskMonitoringBytes)
        [IO.File]::WriteAllText($taskGrafanaPasswordFile, [Convert]::ToBase64String($taskMonitoringBytes), (New-Object Text.UTF8Encoding($false)))
    } finally { $taskMonitoringRng.Dispose() }
}
if (-not (Test-Path -LiteralPath $taskKeyPath)) {
    $taskDirectory = Split-Path -Parent $taskKeyPath
    New-Item -ItemType Directory -Force -Path $taskDirectory | Out-Null
    $taskOldPassword = $env:JWT_KEYSTORE_PASSWORD
    try {
        $env:JWT_KEYSTORE_PASSWORD = Get-LocalValue 'JWT_KEYSTORE_PASSWORD'
        & docker run --rm --env JWT_KEYSTORE_PASSWORD `
            --mount "type=bind,source=$taskDirectory,target=/keys" `
            --entrypoint keytool eclipse-temurin:17-jre-noble `
            -genkeypair -alias eatzy -keyalg RSA -keysize 2048 -validity 3650 -storetype JKS `
            -keystore ("/keys/" + [IO.Path]::GetFileName($taskKeyPath)) `
            -storepass:env JWT_KEYSTORE_PASSWORD -keypass:env JWT_KEYSTORE_PASSWORD `
            -dname CN=Eatzy-Local-Dev -noprompt
        if ($LASTEXITCODE -ne 0) { throw 'Local keystore generation failed; check the Docker daemon.' }
    } finally { $env:JWT_KEYSTORE_PASSWORD = $taskOldPassword }
}
Write-Host 'Local env and RSA keystore are ready. Existing non-empty credentials were preserved.'
Write-Host 'Check DB_USERNAME / DB_PASSWORD / LOCAL_DB_PORT, import database/eatzy-dev-seed.sql, then docker compose up -d --build.'
