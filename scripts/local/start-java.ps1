# Chạy các service Java trên máy (tiết kiệm RAM hơn chạy hết trong Docker).
# Yêu cầu: docker compose -f docker-compose.yml -f docker-compose.local.yml up -d zookeeper kafka redis mariadb
#          .\gradlew.bat build -x test
param([string[]]$Services = @('discovery-server','config-server','auth-service','restaurant-service','order-service','interaction-service','payment-service','cart-service','communication-service','system-config-service','api-gateway'),
      [string]$Heap = '-Xmx256m')
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$logs = Join-Path $root '.local\logs'; New-Item -ItemType Directory -Force $logs | Out-Null
$jks = (Join-Path $root '.local\eatzy-dev.jks').Replace([string][char]92, '/')
$env:JWT_KEYSTORE_PATH = "file:$jks"
$env:MAPBOX_ACCESS_TOKEN = 'local-dev-placeholder'
$env:AUTH_JWKS_URI = 'http://localhost:8081/.well-known/jwks.json'  # local: JWKS của auth-service trên máy
$env:APP_JWKS_URI = $env:AUTH_JWKS_URI  # system-config-service dùng tên biến này
$env:EATZY_PAYMENT_TREASURY_USER_ID = '1'  # ví của sàn: tài khoản quản trị do bộ mô phỏng tạo

# Token nội bộ và khóa mã hóa OTP: sinh ngẫu nhiên một lần, giữ ở .local (không commit).
$secretFile = Join-Path $root '.local\dev-secrets.json'
if (-not (Test-Path $secretFile)) {
  $rng = [Security.Cryptography.RandomNumberGenerator]::Create(); $new = [ordered]@{}
  foreach ($n in 'AUTH','ORDER','RESTAURANT','CART','PAYMENT','COMMUNICATION','INTERACTION','METRICS','OTP') { $b = New-Object byte[] 32; $rng.GetBytes($b); $new[$n] = [Convert]::ToBase64String($b) }
  $new | ConvertTo-Json | Set-Content $secretFile -Encoding ascii
}
$secrets = Get-Content $secretFile -Raw | ConvertFrom-Json
$env:OTP_DELIVERY_KEY = $secrets.OTP; $env:EATZY_METRICS_TOKEN = $secrets.METRICS
foreach ($n in 'AUTH','ORDER','RESTAURANT','CART','PAYMENT','COMMUNICATION','INTERACTION') {
  Set-Item "env:INTERNAL_${n}_TOKEN" $secrets.$n; Set-Item "env:EATZY_${n}_SERVICE_TOKEN" $secrets.$n
}
$env:EUREKA_INSTANCE_HOSTNAME = 'localhost'  # local: tên máy Windows không phân giải được qua DNS của gateway
$wait = @{ 'discovery-server' = 8761; 'config-server' = 8888 }
foreach ($s in ($Services -join ',' -split ',')) {
  $jar = Get-ChildItem (Join-Path $root "eatzy-$s\build\libs") -Filter '*SNAPSHOT.jar' | Select-Object -First 1
  if (-not $jar) { Write-Warning "Chưa build eatzy-$s"; continue }
  # mỗi service chỉ nhận token của chính nó để kiểm tra lời gọi đến
  $own = ($s -replace '-service$','').ToUpper()
  if ($secrets.PSObject.Properties.Name -contains $own) { $env:EATZY_INTERNAL_TOKEN = $secrets.$own } else { Remove-Item env:EATZY_INTERNAL_TOKEN -ErrorAction SilentlyContinue }
  $p = Start-Process java -ArgumentList @($Heap, '-XX:+UseSerialGC', '-jar', $jar.FullName) -WorkingDirectory $root `
        -RedirectStandardOutput (Join-Path $logs "$s.log") -RedirectStandardError (Join-Path $logs "$s.err.log") -PassThru -WindowStyle Hidden
  Set-Content (Join-Path $logs "$s.pid") $p.Id
  Write-Host "started $s (pid $($p.Id))"
  if ($wait.ContainsKey($s)) {
    for ($i = 0; $i -lt 150; $i++) {
      try { $c = New-Object Net.Sockets.TcpClient; $c.Connect('127.0.0.1', $wait[$s]); $c.Close(); break } catch { Start-Sleep 2 }
    }
  }
}
