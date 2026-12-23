param(
    # Retained for compatibility; local Docker builds select their own Java 17.
    [string]$JavaHome,
    [switch]$SkipBuild,
    [switch]$BuildOnly
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot

function Assert-NativeCommand([string]$Step) {
    if ($LASTEXITCODE -ne 0) {
        throw "$Step failed (exit code $LASTEXITCODE)."
    }
}

Push-Location $repoRoot
try {
    if (-not (Test-Path -LiteralPath '.env' -PathType Leaf)) {
        throw 'Missing .env. Configure database, Redis password and application credentials first.'
    }

    & docker info --format '{{.ServerVersion}}' | Out-Null
    Assert-NativeCommand 'Docker Desktop connection'
    & docker compose config --quiet
    Assert-NativeCommand 'Compose configuration'

    $composeJson = & docker compose config --format json | Out-String
    Assert-NativeCommand 'Reading Compose configuration'
    $composeConfig = $composeJson | ConvertFrom-Json
    $keyMount = $composeConfig.services.'eatzy-auth-service'.volumes |
        Where-Object { $_.target -eq '/app/eatzy.jks' } |
        Select-Object -First 1
    if (-not $keyMount -or -not (Test-Path -LiteralPath $keyMount.source -PathType Leaf)) {
        throw 'JWT keystore is missing. Set JWT_KEYSTORE_FILE to an existing .jks file.'
    }

    if (-not $SkipBuild) {
        # Java 17 and Gradle run inside Dockerfile.local; no host JAR preparation is needed.
        Write-Host 'Building local images from source with Docker...'
        & docker compose build
        Assert-NativeCommand 'Docker Compose source build'
    }

    if (-not $BuildOnly) {
        Write-Host 'Starting local services and waiting for health checks...'
        & docker compose up -d --no-build --wait --wait-timeout 900
        Assert-NativeCommand 'Docker Compose startup'
        & docker compose ps
        Assert-NativeCommand 'Docker Compose status'
    }
}
finally {
    Pop-Location
}
