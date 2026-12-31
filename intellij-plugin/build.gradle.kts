import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.intellij.platform")
    id("jacoco")
}

group = "pl.jclab.refio"
version = providers.gradleProperty("refioVersion").get()

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

// Standard module layout — plugin-specific code in intellij-plugin/src/
// Core logic comes from :core dependency.

dependencies {
    // Core module (pure Kotlin/JVM, no IntelliJ)
    implementation(project(":core"))

    intellijPlatform {
        intellijIdea("2026.1")
        bundledPlugin("org.jetbrains.plugins.terminal")
        bundledPlugin("com.intellij.java")
    }

    // Kotlin Coroutines are already provided by IntelliJ Platform
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("org.commonmark:commonmark:0.21.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.21.0")

    // Ktor Server (embedded, optional HTTP wrapper)
    implementation("io.ktor:ktor-server-core:2.3.7")
    implementation("io.ktor:ktor-server-netty:2.3.7")
    implementation("io.ktor:ktor-server-content-negotiation:2.3.7")
    implementation("io.ktor:ktor-serialization-gson:2.3.7")
    implementation("io.ktor:ktor-server-cors:2.3.7")
    implementation("io.ktor:ktor-server-call-logging:2.3.7")
    implementation("io.ktor:ktor-server-status-pages:2.3.7")

    // Ktor Client (for LLM providers)
    implementation("io.ktor:ktor-client-core:2.3.7")
    implementation("io.ktor:ktor-client-cio:2.3.7")
    implementation("io.ktor:ktor-client-content-negotiation:2.3.7")
    implementation("io.ktor:ktor-client-logging:2.3.7")

    // Database (Exposed ORM + SQLite)
    implementation("org.jetbrains.exposed:exposed-core:0.46.0")
    implementation("org.jetbrains.exposed:exposed-dao:0.46.0")
    implementation("org.jetbrains.exposed:exposed-jdbc:0.46.0")
    implementation("org.xerial:sqlite-jdbc:3.44.1.0")

    // Serialization
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.2")
    implementation("com.charleskorn.kaml:kaml:0.55.0")

    // HTML parsing for documentation crawling
    implementation("org.jsoup:jsoup:1.17.2")
    implementation("org.htmlunit:htmlunit:4.20.0")
    implementation("org.apache.pdfbox:pdfbox:2.0.30")

    // Caching
    implementation("com.github.ben-manes.caffeine:caffeine:3.1.8")

    // Logging
    implementation("io.github.microutils:kotlin-logging-jvm:3.0.5")
    implementation("ch.qos.logback:logback-classic:1.4.14")

    // Exclude conflicting SLF4J implementations
    configurations.all {
        exclude(group = "org.slf4j", module = "slf4j-simple")
        exclude(group = "org.slf4j", module = "slf4j-jdk14")
        exclude(group = "org.slf4j", module = "slf4j-log4j12")
        exclude(group = "org.slf4j", module = "slf4j-jul")
    }

    // Keep kotlinx-coroutines OUT of the plugin distribution. Many runtime deps (:core, ktor,
    // exposed, serialization) pull kotlinx-coroutines-core transitively; the IntelliJ Platform
    // already provides it at runtime. Bundling a second copy triggers a ServiceLoader clash
    // (CoroutineExceptionHandlerImpl "not a subtype" -> NoClassDefFoundError) that breaks coroutine
    // dispatch/exception handling: StateFlow collectors silently stall - chat bubbles fail to render
    // without a manual resize and streaming counters freeze. Exclude only from runtimeClasspath
    // (packaging/sandbox), NOT from every configuration: excluding it from the Kotlin compiler's own
    // classpath breaks the build. Compilation still resolves coroutines from the platform. The
    // standalone CLI module is unaffected and keeps bundling its own coroutines.
    configurations.all {
        if (name.endsWith("untimeClasspath")) {
            exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core")
            exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core-jvm")
        }
    }

    // Testing
    testImplementation("io.ktor:ktor-server-tests:2.3.7")
    testImplementation("io.ktor:ktor-client-mock:2.3.7")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
    testImplementation("io.mockk:mockk:1.13.8")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
}

intellijPlatform {
    instrumentCode = false

    pluginConfiguration {
        ideaVersion {
            // 242 (2024.2) is the first IDE line shipping JBR 21; this module emits Java 21 bytecode.
            sinceBuild.set("242")
            untilBuild.set("263.*")
        }
    }

    pluginVerification {
        ides {
            // Latest patch release of each IDE version in the since/until range, or of one IDE line
            // with -PverifierBranch=261: CI checks each line in a job of its own, because all of them
            // together do not fit on the disk of one runner.
            val branch = providers.gradleProperty("verifierBranch").orNull
            if (branch == null) {
                recommended()
            } else {
                select {
                    sinceBuild.set(branch)
                    untilBuild.set("$branch.*")
                }
            }
        }
    }
}

tasks {
    withType<JavaCompile> {
        sourceCompatibility = "21"
        targetCompatibility = "21"
    }
    withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            // Pin to a Kotlin language/API level available in the runtime of the oldest supported IDE (2024.2).
            // Prevents emitting references to stdlib APIs (e.g. SpillingKt from Kotlin 2.2)
            // that don't exist in the Kotlin runtime shipped by older IntelliJ builds.
            apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_1_9)
            languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_1_9)
        }
    }

    signPlugin {
        certificateChain.set(System.getenv("CERTIFICATE_CHAIN"))
        privateKey.set(System.getenv("PRIVATE_KEY"))
        password.set(System.getenv("PRIVATE_KEY_PASSWORD"))
    }

    publishPlugin {
        token.set(System.getenv("PUBLISH_TOKEN"))
    }

    test {
        useJUnitPlatform()
        extensions.configure(JacocoTaskExtension::class) {
            isIncludeNoLocationClasses = true
            excludes = listOf("jdk.internal.*")
        }
        testLogging {
            events("passed", "skipped", "failed")
            showStandardStreams = true
        }
        finalizedBy(jacocoTestReport)
    }

    jacocoTestReport {
        dependsOn(test)
        reports {
            xml.required.set(true)
            html.required.set(true)
            csv.required.set(false)
        }
        classDirectories.setFrom(
            files(classDirectories.files.map {
                fileTree(it) {
                    exclude(
                        "**/generated/**",
                        "**/db/tables/**",
                        "**/ui/**",
                        "**/startup/**"
                    )
                }
            })
        )
    }

    runIde {
        jvmArgs = listOf(
            "-Didea.log.debug.categories=#pl.jclab",
            "-Didea.log.trace.categories=#pl.jclab.refio.services.core.CoreConnectionManager",
            "-Dgradle.compatibility.update.interval=0"
        )
        autoReload.set(true)
        systemProperty("idea.is.internal", "true")
        doFirst {
            val sandboxConfigDir = layout.buildDirectory.dir("idea-sandbox/config").get().asFile
            val internalStateDb = sandboxConfigDir.resolve("app-internal-state.db")
            if (internalStateDb.exists()) {
                delete(internalStateDb)
                delete(file("${internalStateDb.absolutePath}-wal"))
                delete(file("${internalStateDb.absolutePath}-shm"))
            }
        }
    }
}

tasks.register("detectSensitiveLogging") {
    description = "Detect potential API key, token, secret, or password logging in source code"
    group = "verification"
    doLast {
        val sourceFiles = fileTree("src/main") { include("**/*.kt") } +
            fileTree("../core/src/main") { include("**/*.kt") } +
            fileTree("../cli/src/main") { include("**/*.kt") }
        val unsafePatterns = listOf(
            Regex("""logger\..*\$\{?config\.apiKey"""),
            Regex("""logger\..*apiKey\s*=\s*["']?[^"'\s]+"""),
            Regex("""logger\..*Authorization.*Bearer"""),
            Regex("""logger\..*x-api-key\s*[:=]\s*\$""", RegexOption.IGNORE_CASE),
            Regex("""logger\..*\$\{?[\w.]*(apiKey|apiSecret|clientSecret|authToken|accessToken|refreshToken|bearerToken|password)\b"""),
            Regex("""println.*(apiKey|apiSecret|clientSecret|authToken|accessToken|password)"""),
            Regex("""print\(.*(apiKey|apiSecret|clientSecret|authToken|accessToken|password)""")
        )
        val violations = mutableListOf<String>()
        sourceFiles.forEach { file ->
            file.readLines().forEachIndexed { index, line ->
                val trimmed = line.trimStart()
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
                unsafePatterns.forEach { pattern ->
                    if (pattern.containsMatchIn(line)) {
                        violations.add("${file.path}:${index + 1} - $line")
                    }
                }
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException("Found ${violations.size} potential sensitive logging violations:\n" + violations.joinToString("\n"))
        }
        println("No sensitive logging detected")
    }
}

tasks.named("check") {
    dependsOn("detectSensitiveLogging")
}
