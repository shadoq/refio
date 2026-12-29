import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.security.MessageDigest

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("jacoco")
    application
}

group = "pl.jclab.refio"
version = providers.gradleProperty("refioVersion").get()

repositories {
    mavenCentral()
    google()
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

// Standard module layout — files physically in cli/src/

dependencies {
    // Core module (pure Kotlin/JVM, no IntelliJ)
    implementation(project(":core"))

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")

    // JSON for the Agent Client Protocol mode (same version :core already uses)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.2")

    // CLI argument parsing (5.x required for Mordant 3.x compatibility)
    implementation("com.github.ajalt.clikt:clikt:5.0.2")

    // TUI rendering (same author as Clikt)
    implementation("com.github.ajalt.mordant:mordant:3.0.1")
    implementation("com.github.ajalt.mordant:mordant-markdown:3.0.1")

    // Raw terminal input (key events, arrow keys, Ctrl+combinations, autocomplete)
    implementation("org.jline:jline:3.26.3")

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

    // Testing
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
    testImplementation("io.mockk:mockk:1.13.8")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")

}

application {
    mainClass.set("pl.jclab.refio.cli.MainKt")
}

tasks {
    jar {
        manifest {
            attributes("Implementation-Title" to "refio", "Implementation-Version" to project.version)
        }
    }
    withType<JavaCompile> {
        sourceCompatibility = "17"
        targetCompatibility = "17"
    }
    withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    named<JavaExec>("run") {
        standardInput = System.`in`
    }

    test {
        useJUnitPlatform()
        maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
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
    }

    // Ensure `build` also generates the CLI start scripts
    named("build") {
        dependsOn("installDist")
    }

    register<Exec>("jpackage") {
        dependsOn("installDist")
        group = "distribution"
        description = "Creates native executable with bundled JRE using jpackage"

        val installDir = layout.buildDirectory.dir("install/cli")
        val outputDir = layout.buildDirectory.dir("jpackage")
        val appVersion = project.version.toString()
            .split(".")
            .take(3)
            .joinToString(".")  // jpackage requires max 3-part semver

        doFirst {
            outputDir.get().asFile.let { dir ->
                if (dir.exists()) dir.deleteRecursively()
                dir.mkdirs()
            }
        }

        val javaHome = java.toolchain.languageVersion.map {
            org.gradle.internal.jvm.Jvm.current().javaHome.absolutePath
        }.get()
        val jpackageExe = File(javaHome, "bin/jpackage")

        commandLine(
            jpackageExe.absolutePath,
            "--input", installDir.get().dir("lib").asFile.absolutePath,
            "--main-jar", "cli-${project.version}.jar",
            "--main-class", "pl.jclab.refio.cli.MainKt",
            "--name", "refio",
            "--app-version", appVersion,
            "--type", "app-image",
            "--dest", outputDir.get().asFile.absolutePath,
            "--java-options", "-Xmx2g"
        )
    }
}

// Self-contained CLI: the installed app plus a trimmed Java runtime (jlink), so users need no Java.
// Builds for the operating system and CPU it runs on; the release workflow runs it once per platform.
val refioOs: String = System.getProperty("os.name").lowercase().let {
    when {
        it.contains("mac") -> "macos"
        it.contains("win") -> "windows"
        else -> "linux"
    }
}
val refioArch: String = System.getProperty("os.arch").lowercase().let {
    if (it == "aarch64" || it == "arm64") "arm64" else "x64"
}
val refioPackageName = "refio-${project.version}-$refioOs-$refioArch"

// Modules the CLI needs, found with `jdeps --print-module-deps` over its jars, plus TLS curves,
// extra charsets and zip file systems that libraries load by name at run time.
val refioRuntimeModules = listOf(
    "java.base", "java.compiler", "java.desktop", "java.instrument", "java.management", "java.naming",
    "java.net.http", "java.security.jgss", "java.sql", "jdk.unsupported", "jdk.xml.dom", "jdk.crypto.ec", "jdk.charsets", "jdk.zipfs",
)

val refioRuntime = tasks.register<Exec>("refioRuntime") {
    group = "distribution"
    description = "Builds a trimmed Java runtime for the self-contained CLI with jlink"
    val outputDir = layout.buildDirectory.dir("refio-runtime")
    val javaHome = org.gradle.internal.jvm.Jvm.current().javaHome
    outputs.dir(outputDir)
    doFirst {
        val version = org.gradle.internal.jvm.Jvm.current().javaVersion?.majorVersion?.toIntOrNull() ?: 0
        if (version < 21) {
            throw GradleException("refioRuntime needs Gradle to run on JDK 21 or newer (found $version): jlink bundles that JDK.")
        }
        outputDir.get().asFile.deleteRecursively()
    }
    commandLine(
        File(javaHome, "bin/jlink").absolutePath,
        "--add-modules", refioRuntimeModules.joinToString(","),
        "--strip-debug", "--no-header-files", "--no-man-pages", "--compress=zip-6",
        "--output", outputDir.get().asFile.absolutePath,
    )
}

val refioImage = tasks.register<Sync>("refioImage") {
    group = "distribution"
    description = "Lays out the self-contained CLI: bin/refio, libexec, lib and runtime"
    dependsOn("installDist", refioRuntime)
    // jlink writes its legal notices read-only, so a sync cannot overwrite them: start from an empty folder.
    doFirst { delete(layout.buildDirectory.dir("refio-image")) }
    into(layout.buildDirectory.dir("refio-image/$refioPackageName"))
    from(layout.buildDirectory.dir("install/cli/lib")) { into("lib") }
    from(layout.buildDirectory.dir("install/cli/bin")) {
        into("libexec")
        rename("cli(\\.bat)?", "refio$1")
        filePermissions { unix("rwxr-xr-x") }
    }
    from(layout.buildDirectory.dir("refio-runtime")) { into("runtime") }
    from("packaging") {
        into("bin")
        filePermissions { unix("rwxr-xr-x") }
    }
    from(rootProject.file("LICENSE"))
}

val refioArchive = if (refioOs == "windows") {
    tasks.register<Zip>("refioArchive") {
        from(layout.buildDirectory.dir("refio-image"))
    }
} else {
    tasks.register<Tar>("refioArchive") {
        compression = Compression.GZIP
        archiveExtension.set("tar.gz")
        from(layout.buildDirectory.dir("refio-image"))
    }
}
refioArchive.configure {
    group = "distribution"
    description = "Packs the self-contained CLI for this platform into build/refio-dist with a SHA-256 file"
    dependsOn(refioImage)
    // Gradle 9 writes every file as 0644 by default; keep the start scripts and the java binary executable.
    useFileSystemPermissions()
    archiveFileName.set(if (refioOs == "windows") "$refioPackageName.zip" else "$refioPackageName.tar.gz")
    destinationDirectory.set(layout.buildDirectory.dir("refio-dist"))
    doLast {
        val file = archiveFile.get().asFile
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val hex = digest.digest().joinToString("") { b -> "%02x".format(b) }
        File(file.parentFile, "${file.name}.sha256").writeText("$hex  ${file.name}\n")
    }
}
