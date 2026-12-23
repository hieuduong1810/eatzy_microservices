param([int[]]$VirtualUsers=@(100,1000),[string]$Duration='60s',[int]$Port=18080,[int]$RestaurantCpus=1,[int]$RestaurantMemoryMb=512,[int]$RestaurantHeapMb=192,[int]$GatewayCpus=1,
    [ValidateSet('soak','stress','spike','arrival')][string]$Profile='soak',
    [string]$StepDuration='30s',[string]$HoldDuration='60s',[ValidateRange(1,1000)][int]$Rate=100)
$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
$taskProject='eatzy-audit-load-'+[guid]::NewGuid().ToString('N').Substring(0,10)
$taskFolder=Join-Path $repoRoot ('build/review/'+$taskProject)
New-Item -ItemType Directory -Path $taskFolder -Force | Out-Null
$taskCompose=Join-Path $taskFolder 'compose.yml'
$performancePath=(Join-Path $repoRoot 'performance').Replace('\','/')
$resultsPath=$taskFolder.Replace('\','/')
$failedLoads=[System.Collections.Generic.List[int]]::new()
$services=@('eatzy-discovery-server','eatzy-config-server','eatzy-restaurant-service','eatzy-api-gateway')
function Check([string]$step){if($LASTEXITCODE -ne 0){throw "$step failed"}}
function Compose([string[]]$arguments){& docker compose -p $taskProject -f $taskCompose @arguments;Check ('Compose '+($arguments -join ' '))}
function DurationSeconds([string]$value){
    if($value -notmatch '^([1-9][0-9]*)([sm])$'){throw 'Durations must be positive whole seconds or minutes'}
    $seconds=[long]$Matches[1];if($Matches[2] -eq 'm'){$seconds*=60}
    if($seconds -gt 3600){throw 'An isolated stage may not exceed one hour'}
    return $seconds
}
Push-Location $repoRoot
try {
    foreach($vu in $VirtualUsers){if($vu -lt 1 -or $vu -gt 1000){throw 'VirtualUsers must be 1..1000'}}
    if($RestaurantCpus -lt 1 -or $RestaurantCpus -gt 4 -or $RestaurantHeapMb -lt 128 -or $RestaurantHeapMb -gt 1024 -or $RestaurantMemoryMb -lt ($RestaurantHeapMb+256) -or $RestaurantMemoryMb -gt 2048){throw 'Invalid isolated Restaurant resource budget'}
    $null=DurationSeconds $Duration;$null=DurationSeconds $StepDuration;$null=DurationSeconds $HoldDuration
    if($Port -lt 1024 -or $Port -gt 65535){throw 'Invalid loopback port'}
    if($GatewayCpus -lt 1 -or $GatewayCpus -gt 4){throw 'GatewayCpus must be 1..4'}
    foreach($service in $services){
        if(-not(Test-Path ('docker-artifacts/'+$service+'.jar'))){throw 'Run prepareDockerArtifacts first'}
        & docker build -f ($service+'/Dockerfile') -t ('eatzy-audit/'+$service+':local') .
        Check ('Build isolated '+$service)
    }
    $bootMatch=[regex]::Match((Get-Content -LiteralPath build.gradle.kts -Raw),'id\("org.springframework.boot"\) version "([^"]+)"')
    if(-not $bootMatch.Success){throw 'Cannot identify the capacity baseline'}
    $artifactHashes=@{}
    foreach($service in $services){$artifactHashes[$service]=(Get-FileHash -Algorithm SHA256 -LiteralPath ('docker-artifacts/'+$service+'.jar')).Hash.ToLowerInvariant()}
    $metadata=@{baseline=$bootMatch.Groups[1].Value;capturedAt=[DateTime]::UtcNow.ToString('o');scope='Disposable public catalog only';profile=$Profile;virtualUsers=$VirtualUsers;duration=$Duration;stepDuration=$StepDuration;holdDuration=$HoldDuration;rate=$Rate;gatewayCpus=$GatewayCpus;gatewayMemoryMb=512;gatewayHeapMb=192;restaurantCpus=$RestaurantCpus;restaurantMemoryMb=$RestaurantMemoryMb;restaurantHeapMb=$RestaurantHeapMb;syntheticRestaurants=100;syntheticDishes=2000;artifactSha256=$artifactHashes}
    [IO.File]::WriteAllText((Join-Path $taskFolder 'baseline.json'),($metadata|ConvertTo-Json -Depth 5),[Text.UTF8Encoding]::new($false))
    $yaml=@"
services:
  database:
    image: mariadb:10.11
    labels: {purpose: eatzy-isolated-audit}
    mem_limit: 512m
    cpus: 2
    tmpfs: ['/var/lib/mysql:rw,nosuid,size=256m']
    environment:
      MARIADB_ROOT_PASSWORD: synthetic-capacity-only
  redis:
    image: redis:7-alpine
    labels: {purpose: eatzy-isolated-audit}
    mem_limit: 96m
    cpus: 1
"@
    foreach($service in $services){
        $serviceMemory=512;$serviceCpus=1;$serviceHeap=192
        if($service -eq 'eatzy-restaurant-service'){$serviceMemory=$RestaurantMemoryMb;$serviceCpus=$RestaurantCpus;$serviceHeap=$RestaurantHeapMb}
        if($service -eq 'eatzy-api-gateway'){$serviceCpus=$GatewayCpus}
        $yaml+=@"

  ${service}:
    image: eatzy-audit/${service}:local
    labels: {purpose: eatzy-isolated-audit}
    mem_limit: ${serviceMemory}m
    cpus: $serviceCpus
    environment:
      JAVA_TOOL_OPTIONS: -Xms128m -Xmx${serviceHeap}m -XX:MaxMetaspaceSize=192m
      EUREKA_CLIENT_SERVICEURL_DEFAULTZONE: http://eatzy-discovery-server:8761/eureka/
      EUREKA_URL: http://eatzy-discovery-server:8761/eureka/
      EUREKA_INSTANCE_PREFER_IP_ADDRESS: 'true'
      DB_HOST: database
      DB_PORT: '3306'
      DB_USERNAME: root
      DB_PASSWORD: synthetic-capacity-only
      SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE: '10'
      SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT: '3000'
      SERVER_TOMCAT_THREADS_MAX: '100'
      SERVER_TOMCAT_ACCEPT_COUNT: '100'
      SPRING_DATA_REDIS_HOST: redis
      SPRING_DATA_REDIS_PORT: '6379'
      SPRING_DATA_REDIS_PASSWORD: ''
      MAPBOX_ACCESS_TOKEN: synthetic-unused
      SPRING_KAFKA_LISTENER_AUTO_STARTUP: 'false'
      TRACING_SAMPLE_PROBABILITY: '0.0'
"@
        if($service -eq 'eatzy-restaurant-service'){$yaml+="`n      SPRING_CONFIG_IMPORT: configserver:http://eatzy-config-server:8888`n"}
        if($service -eq 'eatzy-api-gateway'){$yaml+="`n    ports: ['127.0.0.1:${Port}:8080']`n"}
    }
    $yaml+="`nnetworks:`n  default:`n    name: $taskProject`n"
    [IO.File]::WriteAllText($taskCompose,$yaml,[Text.UTF8Encoding]::new($false))
    Compose @('up','-d','database','redis','eatzy-discovery-server','eatzy-config-server')
    $configReady=$false
    for($i=0;$i -lt 90;$i++) {
        $probePolicy=$ErrorActionPreference
        try{$ErrorActionPreference='Continue'; & docker compose -p $taskProject -f $taskCompose exec -T eatzy-config-server wget -q -O /dev/null http://localhost:8888/actuator/health 2>$null;$probeExit=$LASTEXITCODE}finally{$ErrorActionPreference=$probePolicy}
        if($probeExit -eq 0){$configReady=$true;break};Start-Sleep -Seconds 2
    }
    if(-not $configReady){throw 'Isolated Config Server did not become ready'}
    Compose @('up','-d','eatzy-restaurant-service','eatzy-api-gateway')
    $ready=$false
    for($i=0;$i -lt 120;$i++){
        try{$probe=Invoke-RestMethod -Uri "http://127.0.0.1:$Port/api/v1/restaurants?page=1&size=1" -TimeoutSec 3;if($probe.statusCode -eq 200){$ready=$true;break}}catch{}
        Start-Sleep -Seconds 2
    }
    if(-not $ready){throw 'Isolated public catalog did not become ready'}
    $sql="USE eatzy_restaurant_db;`n"
    $fixtures=[System.Collections.Generic.List[object]]::new()
    for($r=1;$r -le 100;$r++){
        $sql+="INSERT INTO restaurants(id,owner_id,name,slug,status,latitude,longitude,commission_rate,average_rating) VALUES($r,1,'Synthetic restaurant $r','audit-$r','OPEN',10.7769,106.7009,20,0);`n"
        $sql+="INSERT INTO dish_categories(id,restaurant_id,name,slug,display_order) VALUES($r,$r,'Synthetic category','category-$r',1);`n"
        for($d=1;$d -le 20;$d++){
            $id=($r-1)*20+$d
            $sql+="INSERT INTO dishes(id,version,restaurant_id,category_id,name,price,availability_quantity) VALUES($id,0,$r,$r,'Synthetic dish $id',50000,1000);`n"
        }
        $fixtures.Add(@{id=$r;dishId=($r-1)*20+1})
    }
    $sql | & docker compose -p $taskProject -f $taskCompose exec -T database mariadb -uroot -psynthetic-capacity-only
    Check 'Seed synthetic catalog in disposable DB'
    [IO.File]::WriteAllText((Join-Path $taskFolder 'fixtures.json'),(@{restaurants=$fixtures.ToArray()}|ConvertTo-Json -Depth 6),[Text.UTF8Encoding]::new($false))
    foreach($vu in $VirtualUsers){
        $runFolder=Join-Path $taskFolder ($vu.ToString()+'-vus');New-Item -ItemType Directory -Path (Join-Path $runFolder 'results') -Force | Out-Null
        $runPath=$runFolder.Replace('\','/')
        # Sample this project's containers during load; a post-run snapshot cannot establish peak CPU/RAM.
        $statsJob=Start-Job -ArgumentList $taskProject,$taskCompose,(Join-Path $runFolder 'container-stats-during.jsonl') -ScriptBlock {
            param($project,$compose,$output)
            while($true){
                $captured=[DateTime]::UtcNow.ToString('o')
                & docker compose -p $project -f $compose stats --no-stream --format json 2>$null |
                    ForEach-Object { @{capturedAt=$captured;stats=($_|ConvertFrom-Json)}|ConvertTo-Json -Compress -Depth 5 } |
                    Add-Content -LiteralPath $output -Encoding UTF8
                Start-Sleep -Seconds 3
            }
        }
        try {
        # k6 HTTP target is this disposable Compose project only. No owner env/secrets or app data are read.
        & docker run --rm --network $taskProject --label purpose=eatzy-isolated-audit `
            --mount "type=bind,source=$performancePath,target=/scripts,readonly" `
            --mount "type=bind,source=$resultsPath,target=/fixtures,readonly" `
            --mount "type=bind,source=$runPath,target=/work" --workdir /work `
            -e BASE_URL=http://eatzy-api-gateway:8080 -e TARGET_ENV=isolated -e ALLOW_NONLOCAL=true `
            -e FIXTURE_FILE=/fixtures/fixtures.json -e PROFILE=$Profile -e WORKLOAD=read `
            -e MAX_VUS=$vu -e VUS=$vu -e DURATION=$Duration -e INCLUDE_NEARBY=false `
            -e STEP_DURATION=$StepDuration -e HOLD_DURATION=$HoldDuration -e RATE=$Rate `
            grafana/k6:1.4.0 run /scripts/eatzy.k6.js
        $k6Exit=$LASTEXITCODE
        } finally {
            Stop-Job -Job $statsJob
            Receive-Job -Job $statsJob *> (Join-Path $runFolder 'stats-monitor.log')
            Remove-Job -Job $statsJob
        }
        if($k6Exit -ne 0){$failedLoads.Add($vu)}
        Compose @('stats','--no-stream','--format','json') | Set-Content (Join-Path $runFolder 'container-stats.json')
        $k6Exit | Set-Content (Join-Path $runFolder 'exit-code.txt')
        # Preserve threshold failures as evidence and still execute the next requested plateau.
    }
    Write-Output "Isolated public-read results: $taskFolder. No order/payment/auth capacity claim."
    if($failedLoads.Count -gt 0){throw ('Capacity thresholds failed at VUs: '+($failedLoads -join ', ')+'; inspect saved summaries')}
} finally {
    if(Test-Path $taskCompose){
        & docker compose -p $taskProject -f $taskCompose logs --no-color *> (Join-Path $taskFolder 'service.log')
        & docker compose -p $taskProject -f $taskCompose down --volumes --remove-orphans | Out-Null
    }
    Pop-Location
}
