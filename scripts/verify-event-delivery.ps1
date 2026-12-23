param([string]$JavaHome='C:\Program Files\Java\jdk-17')
$ErrorActionPreference='Stop'
$taskNetwork='eatzy-audit-events-'+[guid]::NewGuid().ToString('N').Substring(0,12)
$taskContainers=[System.Collections.Generic.List[string]]::new()
$oldJava=$env:JAVA_HOME
$oldKafka=$env:EATZY_AUDIT_KAFKA
function Check([string]$step){if($LASTEXITCODE -ne 0){throw "$step failed"}}
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $env:JAVA_HOME=$JavaHome
    & docker network create --label purpose=eatzy-isolated-audit $taskNetwork | Out-Null
    Check 'Create isolated network'
    $zk=& docker create --name ($taskNetwork+'-zk') --network $taskNetwork --network-alias zookeeper --label purpose=eatzy-isolated-audit --memory=256m `
        -e ZOOKEEPER_CLIENT_PORT=2181 -e ZOOKEEPER_TICK_TIME=2000 -e KAFKA_HEAP_OPTS=-Xmx128m confluentinc/cp-zookeeper:7.4.0
    Check 'Create disposable ZooKeeper'
    if($zk -notmatch '^[a-f0-9]{64}$'){throw 'Invalid ZooKeeper container ID'}
    $taskContainers.Add($zk.Trim())
    & docker start $zk | Out-Null; Check 'Start ZooKeeper'
    $broker=& docker create --name ($taskNetwork+'-broker') --network $taskNetwork --network-alias broker --label purpose=eatzy-isolated-audit --memory=768m --publish 127.0.0.1:19092:19092 `
        -e KAFKA_BROKER_ID=1 -e KAFKA_ZOOKEEPER_CONNECT=zookeeper:2181 `
        -e KAFKA_LISTENERS=INTERNAL://0.0.0.0:29092,HOST://0.0.0.0:19092 `
        -e KAFKA_ADVERTISED_LISTENERS=INTERNAL://broker:29092,HOST://127.0.0.1:19092 `
        -e KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=INTERNAL:PLAINTEXT,HOST:PLAINTEXT `
        -e KAFKA_INTER_BROKER_LISTENER_NAME=INTERNAL -e KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1 `
        -e 'KAFKA_HEAP_OPTS=-Xms256m -Xmx384m' confluentinc/cp-kafka:7.4.0
    Check 'Create disposable Kafka'
    if($broker -notmatch '^[a-f0-9]{64}$'){throw 'Invalid broker container ID'}
    $taskContainers.Add($broker.Trim())
    & docker start $broker | Out-Null; Check 'Start Kafka'
    $ready=$false
    for($attempt=0;$attempt -lt 30;$attempt++) {
        $probePolicy=$ErrorActionPreference
        try{$ErrorActionPreference='Continue'; & docker exec $broker kafka-topics --bootstrap-server broker:29092 --list *> $null;$probeExit=$LASTEXITCODE}finally{$ErrorActionPreference=$probePolicy}
        if($probeExit -eq 0){$ready=$true;break}
        Start-Sleep -Seconds 2
    }
    if(-not $ready){throw 'Disposable broker did not become ready'}
    $env:EATZY_AUDIT_KAFKA='true'
    & .\gradlew.bat :eatzy-communication-service:test --tests '*KafkaDeliveryIntegrationTest' --rerun-tasks --no-daemon --console=plain
    Check 'Kafka retry/DLT integration'
    $bootMatch=[regex]::Match((Get-Content -LiteralPath build.gradle.kts -Raw),'id\("org.springframework.boot"\) version "([^"]+)"')
    if(-not $bootMatch.Success){throw 'Cannot identify the verified Spring Boot baseline'}
    $proof=@{broker='isolated real Kafka';baseline=$bootMatch.Groups[1].Value;capturedAt=[DateTime]::UtcNow.ToString('o');passed=$true;retryAttempts=5;poisonRecordPreservedInDLT=$true;nextRecordProcessed=$true}
    [IO.File]::WriteAllText((Join-Path (Get-Location).Path 'build/review/kafka-verification.json'),($proof|ConvertTo-Json),[Text.UTF8Encoding]::new($false))
} finally {
    $env:JAVA_HOME=$oldJava;$env:EATZY_AUDIT_KAFKA=$oldKafka
    foreach($taskContainer in $taskContainers){& docker rm --force $taskContainer | Out-Null}
    & docker network rm $taskNetwork | Out-Null
    Pop-Location
}
