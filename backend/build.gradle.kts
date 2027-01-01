import com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask
import io.gitlab.arturbosch.detekt.Detekt
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.io.File
import java.util.concurrent.TimeUnit

plugins {
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
    id("io.kotest") version "6.2.7"
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
    id("com.github.ben-manes.versions") version "0.67.0"
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.spring") version "2.5.0"
}

group = "com.rafaelfo"
version = "0.0.1-SNAPSHOT"
java.sourceCompatibility = JavaVersion.VERSION_17

repositories {
    mavenCentral()
}

// Flyway 12's tools.jackson:jackson-databind:3.x needs jackson-annotations 2.21+
// (JsonSerializeAs) — without this override, io.spring.dependency-management's BOM pins
// the whole com.fasterxml.jackson.core family, this one included, to 2.19.x and Flyway
// dies at runtime with a NoClassDefFoundError. A plain Gradle constraints{} block does
// NOT win against Spring's forced BOM resolution — has to go through its own DSL. Stays
// compatible with the older jackson-core/-databind Spring still manages (annotations
// rarely breaks against nearby core versions).
dependencyManagement {
    dependencies {
        dependency("com.fasterxml.jackson.core:jackson-annotations:2.21")
    }
}

val exposedVersion = "1.6.2"
val flywayVersion = "12.11.0"
// OpenTelemetry versions come from the environments/kotlin catalog, not Spring Boot's BOM:
// the BOM pins an older line whose metrics API predates the explicit-bucket view options and
// whose instrumentation does not match. Both groups are forced below so they move together.
val otelVersion = "1.68.0"
val otelInstrumentationVersion = "2.34.0-alpha"

// The build version lands on the classpath so the telemetry resource can read service.version
// from it (docs/observability.md §1, "Resource attributes") without a generated-code dependency.
val writeBuildInfo by tasks.registering(WriteProperties::class) {
    destinationFile.set(layout.buildDirectory.file("generated/build-info/build-info.properties"))
    property("version", project.version.toString())
}

sourceSets.main {
    resources.srcDir(layout.buildDirectory.dir("generated/build-info"))
}

tasks.processResources {
    dependsOn(writeBuildInfo)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.google.code.gson:gson:2.15.0")

    // Telemetry — OpenTelemetry logs + metrics over OTLP, no traces (see docs/observability.md).
    // The OTel API is plain; the SDK, exporters, appenders and framework instrumentation stay in
    // this config/ edge, never in usecases/. Versions track environments/kotlin's catalog.
    implementation("io.opentelemetry:opentelemetry-sdk:$otelVersion")
    implementation("io.opentelemetry:opentelemetry-exporter-otlp:$otelVersion")
    implementation("io.opentelemetry:opentelemetry-exporter-logging:$otelVersion")
    implementation("io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0:$otelInstrumentationVersion")
    implementation("io.opentelemetry.instrumentation:opentelemetry-runtime-telemetry:$otelInstrumentationVersion")
    implementation("io.opentelemetry.instrumentation:opentelemetry-spring-webmvc-6.0:$otelInstrumentationVersion")
    implementation("io.opentelemetry.instrumentation:opentelemetry-okhttp-3.0:$otelInstrumentationVersion")
    implementation("net.logstash.logback:logstash-logback-encoder:9.0")

    // Persistence — MySQL via Exposed, same stack as the sibling Kotlin services
    // (portfolio-2/chameidor). Single Gradle module here (see backend/AGENTS.md "Architecture"),
    // so tables/repositories live under integrations/database/ instead of a
    // separate `persistence` module.
    implementation("org.jetbrains.exposed:exposed-core:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-dao:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-jdbc:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-java-time:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-json:$exposedVersion")
    implementation("com.mysql:mysql-connector-j:26.10.0")

    // Schema migrations. Exposed's migration module only *generates* and *diffs* SQL (see
    // MigrationScripts.kt and the MigrationSchemaTest guard); Flyway is what actually applies
    // the V*.sql files under db/migration. Flyway stays on 12.x — 13 requires Java 21 and this
    // module compiles for 17.
    implementation("org.jetbrains.exposed:exposed-migration-core:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-migration-jdbc:$exposedVersion")
    implementation("org.flywaydb:flyway-core:$flywayVersion")
    implementation("org.flywaydb:flyway-mysql:$flywayVersion")

    // Flyway 12 pulls tools.jackson:jackson-databind:3.x, which needs jackson-annotations
    // 2.21+ (JsonSerializeAs) — see the dependencyManagement override below.

    developmentOnly("org.springframework.boot:spring-boot-devtools")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("io.kotest:kotest-assertions-core:6.2.7")
    testImplementation("io.kotest:kotest-framework-engine-jvm:6.2.7")
    testImplementation("io.kotest:kotest-extensions-spring:6.2.7")
    testImplementation("io.kotest:kotest-runner-junit5:6.2.7")
    testImplementation("io.mockk:mockk:1.14.13")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("org.testcontainers:mysql:1.21.4")
    testImplementation("com.lemonappdev:konsist:0.18.1")
    testImplementation("io.opentelemetry:opentelemetry-sdk-testing:$otelVersion")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")
    detektPlugins("io.gitlab.arturbosch.detekt:detekt-formatting:1.23.8")
}

tasks.withType<KotlinCompile> {
    compilerOptions {
        freeCompilerArgs.add("-Xjsr305=strict")
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// The Docker-free verification lane. The pre-commit hook runs this: specs tagged `integration`
// are excluded, so committing never needs a Docker daemon. `integrationTest` is the Docker-backed
// lane for those specs, and `test` runs both lanes for CI (dockerPreflight + integrationTest then
// the unit specs) — the harness config only loads in the integration JVM so its Spring extension
// never intercepts the Docker-free specs.
val unitTest by tasks.registering(Test::class) {
    group = "verification"
    description = "Runs the test source set with `integration`-tagged specs excluded — no Docker needed."
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    dependsOn(tasks.named("testClasses"))
    useJUnitPlatform {
        excludeTags("integration")
    }
    // Kotest filters on its own `@Tags`, not on the JUnit platform tags `excludeTags` reads,
    // so the same marker has to be honoured through Kotest's tag expression as well.
    systemProperty("kotest.tags", "!integration")
}

val integrationTest by tasks.registering(Test::class) {
    group = "verification"
    description = "Runs integration-tagged specs against the shared Testcontainers MySQL — needs Docker."
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    dependsOn(tasks.named("testClasses"))
    useJUnitPlatform {
        includeTags("integration")
    }
    systemProperty("kotest.tags", "integration")
}

// Testcontainers only discovers an unreachable daemon once a spec starts its first container,
// which surfaces as an opaque DockerClientProviderStrategy error buried in the HTML report.
// Probe the daemon first so the Docker-backed lanes fail in seconds with a message that says what
// to do — including the Docker-free lane that never needs it.
val dockerPreflight by tasks.registering {
    group = "verification"
    description = "Fails fast, with an actionable message, when the Docker daemon is unavailable."

    doLast {
        fun failDockerUnavailable(reason: String, detail: String = "", cause: Throwable? = null): Nothing =
            throw GradleException(
                """
                The Docker-backed test lanes need $reason
                Make Docker available and retry, or run the Docker-free lane: ./gradlew unitTest --no-daemon
                $detail
                """.trimIndent(),
                cause,
            )

        // Drain to a file rather than a pipe: a noisy `docker info` that filled the pipe buffer
        // would block the child and turn a healthy daemon into a false 30s timeout.
        val outputFile = File.createTempFile("docker-preflight", ".log")
        try {
            val process = try {
                ProcessBuilder("docker", "info")
                    .redirectErrorStream(true)
                    .redirectOutput(outputFile)
                    .start()
            } catch (exception: java.io.IOException) {
                failDockerUnavailable("Docker, but the `docker` CLI is not on PATH.", cause = exception)
            }
            // A wedged daemon would otherwise hang the preflight itself — the failure mode this
            // task exists to cut short.
            val finished = process.waitFor(30, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                process.waitFor(5, TimeUnit.SECONDS)
            }
            val output = outputFile.readText()
            val exitCode = if (finished) process.exitValue() else null
            if (exitCode != 0) {
                val detail = output.lines()
                    .filter { it.contains("error", ignoreCase = true) }
                    .take(3)
                    .ifEmpty { output.trim().lines().takeLast(3) }
                    .joinToString("\n")
                failDockerUnavailable(
                    reason = if (exitCode == null) {
                        "a running Docker daemon, but `docker info` did not return in 30s."
                    } else {
                        "a running Docker daemon, but `docker info` exited $exitCode."
                    },
                    detail = detail,
                )
            }
        } finally {
            outputFile.delete()
        }
    }
}

integrationTest.configure {
    dependsOn(dockerPreflight)
    // Kotest 6 no longer scans for an AbstractProjectConfig, so the shared MySQL container
    // extension and Spring test extension only load when the class is named here.
    systemProperty(
        "kotest.framework.config.fqn",
        "com.rafaelfo.labelfollower.integration.KotestConfig",
    )
    // Testcontainers 1.21.3's shaded docker-java speaks Docker API 1.32 by default, which
    // Docker 29+ rejects: "client version 1.32 is too old. Minimum supported API version is
    // 1.40". docker-java takes its client version from the `api.version` property, so pin it
    // to whatever the running daemon advertises instead of hardcoding a number that goes stale
    // again. The `unitTest` lane stays Docker-free — this probe only runs on the Docker-backed
    // lane, after `dockerPreflight` has already confirmed the CLI and daemon are usable.
    doFirst {
        val daemonApiVersion = project.providers.exec {
            commandLine("docker", "version", "--format", "{{.Server.APIVersion}}")
        }.standardOutput.asText.get().trim()
        if (daemonApiVersion.isNotEmpty()) {
            systemProperty("api.version", daemonApiVersion)
        }
    }
}

tasks.test {
    dependsOn(dockerPreflight, integrationTest)
    // The unit-spec half of the full lane stays out of the integration JVM, where KotestConfig's
    // Spring extension and shared MySQL container are loaded.
    useJUnitPlatform {
        excludeTags("integration")
    }
    systemProperty("kotest.tags", "!integration")
}

// Only ship the executable Spring Boot jar — skip the extra `-plain.jar`.
tasks.named<Jar>("jar") {
    enabled = false
}

// config/migration/{Migrator,MigrationScripts}.kt each declare their own fun main() (run
// via the generateMigrationScript/migrate JavaExec tasks below, not this one) — without this,
// Boot can't auto-resolve which of the three is the actual app entry point for bootJar/bootRun.
springBoot {
    mainClass.set("com.rafaelfo.labelfollower.application.BootKt")
}

// Local dev convenience: load secrets from the repo-root .env (gitignored) into
// `./gradlew bootRun` so they don't have to be exported by hand. In Docker the
// real environment variables are injected by docker-compose instead. Values
// already present in the environment are left untouched.
tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    val dotenv = file("../.env")
    if (dotenv.exists()) {
        dotenv.readLines()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("=") }
            .forEach { line ->
                val (key, rawValue) = line.split("=", limit = 2)
                val value = rawValue.trim().trim('"')
                if (value.isNotEmpty() && System.getenv(key.trim()) == null) {
                    environment(key.trim(), value)
                }
            }
    }
}

// io.spring.dependency-management manages every configuration by default, including
// detekt-gradle-plugin's own analysis-engine classpath — bumping its bundled Kotlin
// compiler to whatever this project uses (2.2.x) and breaking detekt's own runtime
// version check. Pin that one configuration back to what detekt was actually built
// against; see https://detekt.dev/docs/gettingstarted/gradle#dependencies.
configurations.named("detekt") {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin") {
            useVersion("2.0.21")
        }
    }
}

tasks.withType<Detekt> {
    parallel = true
    disableDefaultRuleSets = true
    buildUponDefaultConfig = true
    autoCorrect = true
    ignoreFailures = false
    setSource(files(projectDir))
    include("**/*.kt", "**/*.kts")
    config.setFrom(files("$rootDir/config/detekt/config.yml", "$rootDir/config/detekt/format.yml"))
    reports {
        xml.required.set(false)
        html.required.set(true)
    }
}

tasks.withType<DependencyUpdatesTask> {
    rejectVersionIf {
        isNonStable(candidate.version) && !isNonStable(currentVersion)
    }
}

tasks.named<DependencyUpdatesTask>("dependencyUpdates").configure {
    // optional parameters
    checkForGradleUpdate = true
    outputFormatter = "csv"
    outputDir = "build/dependencyUpdates"
    reportfileName = "report"
}

fun isNonStable(version: String): Boolean {
    val stableKeyword = listOf("RELEASE", "FINAL", "GA").any { version.uppercase().contains(it) }
    val regex = "^[0-9,.v-]+(-r)?$".toRegex()
    val isStable = stableKeyword || regex.matches(version)
    return isStable.not()
}

// Authoring half of the migration workflow (backend/AGENTS.md "Database migrations"). Diffs
// the Exposed tables in `allTables` against a local database already migrated to head, and writes
// the SQL that closes the gap into src/main/resources/db/migration/. Exposed only *generates* —
// Flyway applies.
//
//   docker compose -f docker-compose.yml up -d mysql
//   ./gradlew generateMigrationScript -Pname=V2__add_something
tasks.register<JavaExec>("generateMigrationScript") {
    group = "database"
    description = "Diff the Exposed tables against the local database into db/migration/<name>.sql"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.rafaelfo.labelfollower.config.migration.MigrationScriptsKt")
    systemProperty("migration.name", providers.gradleProperty("name").getOrElse(""))
}

// Applies db/migration/V*.sql to the local database — the same entry point deploy/entrypoint.sh
// runs in the container, so what you get locally is what production gets.
tasks.register<JavaExec>("migrate") {
    group = "database"
    description = "Apply pending migrations to the local database"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.rafaelfo.labelfollower.config.migration.MigratorKt")
}

// Flyway 12.4+ runs on Jackson 3 (`tools.jackson.*`), whose databind needs the 2.21 line of the
// shared `jackson-annotations` artifact — it reads @JsonSerializeAs while copying configuration
// extensions, on the `Flyway.configure().load()` path. io.spring.dependency-management otherwise
// pins that artifact to whatever Spring Boot manages (2.19.2 here), and Flyway dies with a
// NoClassDefFoundError before it can migrate anything. Annotations are the most compatible
// Jackson artifact and are safe to run ahead of databind, so only this one is forced; Spring's
// own Jackson 2 stack stays on the managed version.
configurations.all {
    resolutionStrategy.eachDependency {
        if (requested.group == "com.fasterxml.jackson.core" && requested.name == "jackson-annotations") {
            useVersion("2.21")
        }
        // Spring Boot's BOM also manages OpenTelemetry; keep the two groups on the catalog line
        // so the metrics API and the framework instrumentation never split versions.
        if (requested.group == "io.opentelemetry") {
            useVersion(
                if (requested.name == "opentelemetry-api-incubator") "$otelVersion-alpha" else otelVersion,
            )
        }
        if (requested.group == "io.opentelemetry.instrumentation") {
            // The stable instrumentation API is on the stable line; the modules and their
            // incubator dependency carry the -alpha suffix. Force each to its own line.
            useVersion(
                if (requested.name == "opentelemetry-instrumentation-api") "2.33.1" else otelInstrumentationVersion,
            )
        }
    }
}
