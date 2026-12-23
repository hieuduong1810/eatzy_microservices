plugins {
    java
}

tasks.test {
    inputs.property("auditMariaDb", providers.environmentVariable("EATZY_AUDIT_MARIADB").orElse("false"))
    inputs.property("auditRedis", providers.environmentVariable("EATZY_AUDIT_REDIS").orElse("false"))
}

dependencies {
    // Web
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation(project(":eatzy-common"))

    // JPA + Database
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    runtimeOnly("org.mariadb.jdbc:mariadb-java-client")

    // Security + JWT
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")

    // Eureka Client
    implementation("org.springframework.cloud:spring-cloud-starter-netflix-eureka-client")

    // Config Client
    implementation("org.springframework.cloud:spring-cloud-starter-config")

    // Validation
    implementation("org.springframework.boot:spring-boot-starter-validation")

    // Mail
    implementation("org.springframework.boot:spring-boot-starter-mail")

    // Kafka
    implementation("org.springframework.boot:spring-boot-starter-kafka")

    // Redis (via eatzy-common RedisGeoService for driver location tracking)
    implementation("org.springframework.boot:spring-boot-starter-data-redis")

    // Spring Filter (ho tro @Filter Specification tren Controller)
    implementation("com.turkraft.springfilter:jpa:3.1.7")

    // Jackson
    implementation("com.fasterxml.jackson.core:jackson-annotations")

    // DevTools (auto-restart khi save file)
    developmentOnly("org.springframework.boot:spring-boot-devtools")

    // OpenAPI / Swagger
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.0.3")

    // Test
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("com.h2database:h2")
}
