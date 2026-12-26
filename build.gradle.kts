import java.security.MessageDigest
import java.util.zip.ZipFile

// File: eatzy-microservices/build.gradle.kts
plugins {
    java
    id("org.springframework.boot") version "4.0.11" apply false
    id("io.spring.dependency-management") version "1.1.7"
}

// Các version dùng chung
val springCloudVersion = "2025.1.4"

// Cấu hình áp dụng cho TẤT CẢ các module con
subprojects {
    apply(plugin = "java")
    apply(plugin = "org.springframework.boot")
    apply(plugin = "io.spring.dependency-management")

    group = "com.eatzy"
    version = "0.0.1-SNAPSHOT"

    // Security patches within compatible major lines; audit resolved artifacts, not declared versions.
    mapOf(
        "jackson-2-bom.version" to "2.21.9",
        "netty.version" to "4.2.22.Final",
        "tomcat.version" to "11.0.30",
        "kafka.version" to "4.2.2",
        "httpclient5.version" to "5.6.5",
        "httpcore5.version" to "5.4.4",
        "log4j2.version" to "2.26.1",
        "mariadb.version" to "3.5.11",
        "freemarker.version" to "2.3.35",
        "commons-lang3.version" to "3.18.0"
    ).forEach { (key, value) -> extra[key] = value }
    extensions.configure<io.spring.gradle.dependencymanagement.dsl.DependencyManagementExtension> {
        dependencies {
            dependency("com.google.guava:guava:33.7.2-jre")
            dependency("org.apache.httpcomponents:httpclient:4.5.14")
            dependency("org.xerial.snappy:snappy-java:1.1.10.12")
            dependency("at.yawk.lz4:lz4-java:1.12.1")
            dependency("org.bouncycastle:bcprov-jdk18on:1.86")
            dependency("org.bouncycastle:bcpkix-jdk18on:1.86")
            dependency("org.bouncycastle:bcutil-jdk18on:1.86")
        }
    }
    // Config uses the native classpath backend; RS256 and Java 17 do not require this abandoned SSH EdDSA provider.
    configurations.configureEach { exclude(group = "net.i2p.crypto", module = "eddsa") }

    java {
        sourceCompatibility = JavaVersion.VERSION_17
    }

    repositories {
        mavenCentral()
    }

    // Import Spring Cloud BOM bằng tính năng platform() của Gradle
    dependencies {
        // Platform BOM dùng để đồng bộ version Spring Cloud cho toàn bộ module con
        implementation(platform("org.springframework.cloud:spring-cloud-dependencies:${springCloudVersion}"))

        // Thư viện cơ bản module nào cũng cần
        compileOnly("org.projectlombok:lombok")
        annotationProcessor("org.projectlombok:lombok")
        
        // dotenv for environment variables
        implementation("me.paulschwarz:spring-dotenv:4.0.0")

        // Observability (Metrics, Tracing, Logging)
        implementation("org.springframework.boot:spring-boot-starter-actuator")
        implementation("org.springframework.boot:spring-boot-jackson2")
        implementation("io.micrometer:micrometer-registry-prometheus")
        implementation("io.micrometer:micrometer-tracing-bridge-brave")
        implementation("io.zipkin.reporter2:zipkin-reporter-brave")
        implementation("net.logstash.logback:logstash-logback-encoder:7.4")
    }

    tasks.withType<Test> {
        useJUnitPlatform()
    }

    // Signing keys belong in runtime mounts, including when a developer builds from a legacy checkout.
    val privateResources = listOf("**/*.jks", "**/*.p12", "**/*.pfx", "**/*.pem", "**/*.key", "**/.env", "**/.env.*")
    tasks.withType<org.gradle.language.jvm.tasks.ProcessResources>().configureEach {
        exclude(privateResources)
    }
    tasks.withType<org.gradle.api.tasks.bundling.Jar>().configureEach {
        // Also exclude stale resource outputs left by a previous build.
        exclude(privateResources)
    }
}


// Build the executable JARs consumed by the Java Dockerfiles.
// This task is also usable by local development and either CI provider.
val dockerJavaServices = listOf(
    "eatzy-discovery-server",
    "eatzy-config-server",
    "eatzy-api-gateway",
    "eatzy-auth-service",
    "eatzy-restaurant-service",
    "eatzy-order-service",
    "eatzy-communication-service",
    "eatzy-cart-service",
    "eatzy-payment-service",
    "eatzy-interaction-service",
    "eatzy-system-config-service"
)

// Explicit tools only: never start the application or read its .env during schema verification.
val databaseServices = dockerJavaServices.filterNot {
    it in setOf("eatzy-discovery-server", "eatzy-config-server", "eatzy-api-gateway")
}
configure(databaseServices.map { project(":$it") }) {
    dependencies {
        "implementation"("org.springframework.boot:spring-boot-starter-flyway")
        "runtimeOnly"("org.flywaydb:flyway-mysql")
    }
    val schemaClasses = layout.buildDirectory.dir("schema-tool/classes")
    val compileSchemaTool = tasks.register<JavaCompile>("compileSchemaTool") {
        source(rootProject.file("scripts/java/SchemaTool.java"))
        classpath = configurations.named("compileClasspath").get()
        destinationDirectory.set(schemaClasses)
        options.encoding = "UTF-8"
    }
    tasks.register<JavaExec>("schemaTool") {
        dependsOn(compileSchemaTool, tasks.named("classes"))
        classpath = files(schemaClasses) + sourceSets["main"].runtimeClasspath
        mainClass.set("SchemaTool")
        args(providers.gradleProperty("schemaMode").orElse("verify").get(), project.name,
            layout.buildDirectory.file("schema-tool/schema.sql").get().asFile.absolutePath)
    }
}

tasks.register<Sync>("prepareDockerArtifacts") {
    group = "distribution"
    description = "Build all Java services and collect executable JARs for Docker."
    into(layout.projectDirectory.dir("docker-artifacts"))

    dockerJavaServices.forEach { serviceName ->
        val serviceJar = project(":$serviceName")
            .tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar")
        dependsOn(serviceJar)
        from(serviceJar.flatMap { it.archiveFile }) {
            rename { "$serviceName.jar" }
        }
    }
    doLast {
        // Inspect the actual archives, not just the source tree or Docker context.
        dockerJavaServices.forEach { serviceName ->
            ZipFile(layout.projectDirectory.file("docker-artifacts/$serviceName.jar").asFile).use { archive ->
                val containsPrivateResource = archive.entries().asSequence().any { entry ->
                    val name = entry.name.substringAfterLast('/').lowercase()
                    !entry.isDirectory && (name == ".env" || name.startsWith(".env.") ||
                        listOf(".jks", ".p12", ".pfx", ".pem", ".key").any { name.endsWith(it) })
                }
                check(!containsPrivateResource) { "Refusing Docker artifacts: private credential resource in $serviceName" }
            }
        }
    }
}

tasks.register("dependencyInventory") {
    group = "verification"
    description = "Inventory resolved Java runtime artifacts and SHA-256 hashes; no source or secrets."
    doLast {
        val output = layout.buildDirectory.file("security/maven-inventory.tsv").get().asFile
        output.parentFile.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        val lines = dockerJavaServices.flatMap { service ->
            project(":$service").configurations.getByName("runtimeClasspath")
                .resolvedConfiguration.resolvedArtifacts.mapNotNull { artifact ->
                    val id = artifact.moduleVersion.id
                    if (id.group == "com.eatzy") null else {
                        val hash = artifact.file.inputStream().use { stream ->
                            digest.reset()
                            val buffer = ByteArray(65536)
                            while (true) {
                                val count = stream.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                            }
                            digest.digest().joinToString("") { "%02x".format(it) }
                        }
                        listOf(service, id.group, id.name, id.version, hash).joinToString("\t")
                    }
                }
        }
        output.writeText(lines.sorted().joinToString("\n", postfix = "\n"), Charsets.UTF_8)
        logger.lifecycle("Wrote public runtime dependency inventory: ${output.relativeTo(rootDir)}")
    }
}
