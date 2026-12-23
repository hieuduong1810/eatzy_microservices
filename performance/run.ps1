[CmdletBinding()]
param(
    [ValidateSet('smoke','load','arrival','stress','spike','soak')][string]$Profile = 'smoke',
    [ValidateSet('read','authenticated','cart-write')][string]$Workload = 'read',
    [ValidateRange(1,1000)][int]$MaxVUs = 100,
    [string]$BaseUrl = 'http://localhost:8080',
    [string]$FixtureFile = 'private/fixtures.json',
    [string]$K6Path = 'k6',
    [switch]$AllowCartWrites,
    [switch]$InspectOnly,
    [switch]$CleanupCarts
)
$ErrorActionPreference = 'Stop'
$loadRoot = $PSScriptRoot
$fixturePath = if ([System.IO.Path]::IsPathRooted($FixtureFile)) { $FixtureFile } else { Join-Path $loadRoot $FixtureFile }
if (-not (Test-Path -LiteralPath $fixturePath -PathType Leaf)) { throw 'Create performance/private/fixtures.json from fixtures.example.json first; do not commit credentials.' }
if ($CleanupCarts -and -not $AllowCartWrites) { throw 'Cleanup needs -AllowCartWrites and dedicated test accounts.' }
if ($Workload -eq 'cart-write' -and -not $AllowCartWrites) { throw 'Cart-write needs -AllowCartWrites and isolated Kafka/data.' }
$tool = Get-Command $K6Path -ErrorAction Stop
$results = Join-Path $loadRoot 'results'
New-Item -ItemType Directory -Force -Path $results | Out-Null
$k6Args = @('run','--no-usage-report','-e',"PROFILE=$Profile",'-e',"WORKLOAD=$Workload",'-e',"MAX_VUS=$MaxVUs",'-e',"BASE_URL=$BaseUrl",'-e',"FIXTURE_FILE=$fixturePath")
if ($AllowCartWrites) { $k6Args += @('-e','ALLOW_CART_WRITES=true') }
if ($InspectOnly) { $k6Args[0] = 'inspect'; $k6Args = @($k6Args | Where-Object { $_ -ne '--no-usage-report' }) }
$script = if ($CleanupCarts) { 'cleanup-carts.k6.js' } else { 'eatzy.k6.js' }
$k6Args += $script
Push-Location $loadRoot
try {
    if (-not $InspectOnly -and -not $CleanupCarts) {
        $runId = Get-Date -Format 'yyyyMMdd-HHmmss'
        $k6Args = @($k6Args[0..($k6Args.Length - 2)]) + @('--out',"json=results/$runId-$Profile-$Workload.json",$script)
    }
    & $tool.Source @k6Args
    $loadExit = $LASTEXITCODE
    if ($loadExit -ne 0) { throw "k6 exited with code $loadExit; inspect thresholds/preflight errors. No capacity conclusion." }
} finally { Pop-Location }
