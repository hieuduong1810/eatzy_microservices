plugins {
    java
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

dependencies {
    implementation(project(":eatzy-common"))

    // Spring Boot Starters
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-websocket")
    implementation("org.springframework.boot:spring-boot-starter-mail")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")

    // Kafka
    implementation("org.springframework.boot:spring-boot-starter-kafka")

    // Eureka Client
    implementation("org.springframework.cloud:spring-cloud-starter-netflix-eureka-client")

    // Config Client
    implementation("org.springframework.cloud:spring-cloud-starter-config")

    // Database
    runtimeOnly("org.mariadb.jdbc:mariadb-java-client")

    // Lombok
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    // Jackson
    implementation("com.fasterxml.jackson.core:jackson-databind")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")

    // OpenFeign
    implementation("org.springframework.cloud:spring-cloud-starter-openfeign")

    // Spring Filter
    implementation("com.turkraft.springfilter:jpa:3.1.7")

    // OpenAPI / Swagger
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.0.3")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("com.h2database:h2")
}

tasks.test { inputs.property("auditRedis", providers.environmentVariable("EATZY_AUDIT_REDIS").orElse("false")) }
tasks.test { inputs.property("auditMariaDb", providers.environmentVariable("EATZY_AUDIT_MARIADB").orElse("false")) }

tasks.test { inputs.property("auditKafka",providers.environmentVariable("EATZY_AUDIT_KAFKA").orElse("false")) }

val replayClasses = layout.buildDirectory.dir("replay-tool/classes")
val compileReplayTool = tasks.register<JavaCompile>("compileReplayTool") {
    source(rootProject.file("scripts/java/DltReplayTool.java"))
    classpath = configurations.named("compileClasspath").get()
    destinationDirectory.set(replayClasses)
    options.encoding = "UTF-8"
}
sourceSets.test {
    compileClasspath += files(replayClasses)
    runtimeClasspath += files(replayClasses)
}
tasks.named("compileTestJava") { dependsOn(compileReplayTool) }
tasks.register<JavaExec>("replayDlt") {
    dependsOn(compileReplayTool, tasks.named("classes"))
    classpath = files(replayClasses) + sourceSets.main.get().runtimeClasspath
    mainClass.set("com.eatzy.communication.tools.DltReplayTool")
    doFirst {
        val plan = providers.gradleProperty("replayPlan").orNull
            ?: throw GradleException("Provide -PreplayPlan=<local JSON plan>; execute defaults to false")
        args(rootProject.file(plan).absolutePath)
    }
}
