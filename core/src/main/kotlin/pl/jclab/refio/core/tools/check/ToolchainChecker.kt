package pl.jclab.refio.core.tools.check

import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.turn.ProcessVerificationCommandRunner
import pl.jclab.refio.core.services.turn.VerificationCommandRunner
import pl.jclab.refio.core.services.turn.WrapperScriptLauncher
import pl.jclab.refio.core.tools.security.CommandRuleMatcher
import pl.jclab.refio.core.tools.security.RuleAction
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

private val logger = dualLogger("ToolchainChecker")

/**
 * Runs the compiler, type checker or build tool that fits the checked files, when it is installed.
 *
 * A project build (Gradle, Maven, Cargo, Go modules, tsc with a tsconfig) wins over checking a
 * single file, because only the build knows the classpath and the other files. A file outside any
 * build is checked alone (gcc/g++ -fsyntax-only, javac, rustc, go vet, node --check, py_compile,
 * kotlinc). The verdict comes from the exit code, never from searching the output for "error".
 *
 * Commands run through the agent's own shell (PowerShell on Windows), which also finds
 * `gradlew.bat` and `npx.cmd`, and are subject to the same command rules as the agent's terminal.
 */
class ToolchainChecker(
    private val projectRoot: Path,
    private val commandRuleMatcher: CommandRuleMatcher,
    private val runner: VerificationCommandRunner = ProcessVerificationCommandRunner(),
    private val isOnPath: (String) -> Boolean = ::defaultIsOnPath,
    private val isWindows: Boolean = System.getProperty("os.name").lowercase().contains("windows"),
    private val newTempDir: () -> Path = { Files.createTempDirectory("refio-check-out") },
    /**
     * Whether the user trusts the project's own commands. A build runs code from the repository
     * (wrapper, build scripts, plugins, a compiler from `node_modules` or `rust-toolchain.toml`),
     * so without trust only compilers that run nothing from the repository are started.
     */
    private val projectTrusted: () -> Boolean = { false },
) {

    /** Output folders for single-file compilers, removed after each check. */
    private val tempDirs = mutableListOf<Path>()

    private fun tempDir(): Path = newTempDir().also { synchronized(tempDirs) { tempDirs.add(it) } }

    /** One command to run, in [workingDir], covering [files] (project-relative, '/' separated). */
    internal data class Plan(val label: String, val command: String, val workingDir: Path, val files: List<String>)

    fun check(files: List<String>, timeoutSeconds: Int): List<CheckStepResult> {
        val root = projectRoot.toAbsolutePath().normalize()
        val (plans, unplanned) = plan(files)
        val results = try {
            plans.map { run(it, timeoutSeconds) }.toMutableList()
        } finally {
            synchronized(tempDirs) {
                tempDirs.forEach { it.toFile().deleteRecursively() }
                tempDirs.clear()
            }
        }
        unplanned.forEach { (file, reason) -> results += CheckStepResult.notChecked(STEP, listOf(file), reason) }
        logger.debug { "[CHECK] toolchain in $root: ${results.joinToString { "${it.step}=${it.status}" }}" }
        return results
    }

    /** The commands for [files], plus the files no command covers with the reason why. */
    internal fun plan(files: List<String>): Pair<List<Plan>, List<Pair<String, String>>> {
        val root = projectRoot.toAbsolutePath().normalize()
        val plans = linkedMapOf<Pair<String, Path>, Plan>()
        val unplanned = mutableListOf<Pair<String, String>>()
        val trusted = projectTrusted()

        fun addTo(label: String, command: String, dir: Path, file: String) {
            val key = command to dir
            val existing = plans[key]
            plans[key] = existing?.copy(files = existing.files + file) ?: Plan(label, command, dir, listOf(file))
        }

        /** A step that runs code from the repository. */
        fun addProjectBuild(label: String, command: String, dir: Path, file: String) {
            if (trusted) addTo(label, command, dir, file)
            else unplanned += file to "$label would run the project's own code and the project is not trusted"
        }

        for (file in files) {
            val absolute = root.resolve(file).normalize()
            val ext = file.substringAfterLast('.', "").lowercase()
            val dir = absolute.parent ?: root
            when (ext) {
                "kt", "kts", "java" -> {
                    val gradleDir = topmost(dir, root) { d -> exists(d, gradleWrapper()) || exists(d, "settings.gradle.kts") || exists(d, "settings.gradle") }
                        ?: nearest(dir, root) { d -> exists(d, "build.gradle.kts") || exists(d, "build.gradle") }
                    val mavenDir = nearest(dir, root) { d -> exists(d, "pom.xml") }
                    when {
                        gradleDir != null && exists(gradleDir, gradleWrapper()) ->
                            addProjectBuild("gradle", "${invoke(if (isWindows) ".\\gradlew.bat" else "./gradlew")} testClasses -q --console=plain", gradleDir, file)
                        gradleDir != null && isOnPath("gradle") ->
                            addProjectBuild("gradle", "${invoke("gradle")} testClasses -q --console=plain", gradleDir, file)
                        mavenDir != null && exists(mavenDir, if (isWindows) "mvnw.cmd" else "mvnw") ->
                            addProjectBuild("maven", "${invoke(if (isWindows) ".\\mvnw.cmd" else "./mvnw")} -q test-compile", mavenDir, file)
                        mavenDir != null && isOnPath("mvn") ->
                            addProjectBuild("maven", "${invoke("mvn")} -q test-compile", mavenDir, file)
                        gradleDir != null || mavenDir != null ->
                            unplanned += file to "the project builds with ${if (gradleDir != null) "Gradle" else "Maven"}, but neither a wrapper nor the tool is available"
                        ext == "java" && isOnPath("javac") ->
                            // Without a processor path javac takes its plugins from the class path, which is
                            // the project folder, and runs them even with annotation processing off.
                            quote(tempDir().toString()).let { out ->
                                addTo("javac", "${invoke("javac")} -proc:none -processorpath $out -d $out ${quote(absolute.toString())}", root, file)
                            }
                        ext == "kt" && isOnPath("kotlinc") ->
                            addTo("kotlinc", "${invoke("kotlinc")} -d ${quote(tempDir().toString())} ${quote(absolute.toString())}", root, file)
                        ext == "kts" -> unplanned += file to "a Gradle script outside a Gradle build"
                        else -> unplanned += file to "no build file and no ${if (ext == "java") "javac" else "kotlinc"} on PATH"
                    }
                }
                "rs" -> {
                    val cargoDir = nearest(dir, root) { d -> exists(d, "Cargo.toml") }
                    when {
                        cargoDir != null && isOnPath("cargo") ->
                            addProjectBuild("cargo", "${invoke("cargo")} check --all-targets --message-format short -q", cargoDir, file)
                        cargoDir == null && isOnPath("rustc") ->
                            addProjectBuild("rustc", "${invoke("rustc")} --edition 2021 --emit=metadata --out-dir ${quote(tempDir().toString())} ${quote(absolute.toString())}", root, file)
                        else -> unplanned += file to "no ${if (cargoDir != null) "cargo" else "rustc"} on PATH"
                    }
                }
                "go" -> {
                    val moduleDir = nearest(dir, root) { d -> exists(d, "go.mod") }
                    when {
                        !isOnPath("go") -> unplanned += file to "no go on PATH"
                        moduleDir != null -> addTo("go vet", "${invoke("go")} vet ./...", moduleDir, file)
                        else -> addTo("go vet", "${invoke("go")} vet ${quote(absolute.toString())}", root, file)
                    }
                }
                "ts", "tsx", "mts", "cts" -> {
                    val tsDir = nearest(dir, root) { d -> exists(d, "tsconfig.json") }
                    when {
                        tsDir == null -> unplanned += file to "no tsconfig.json, so the TypeScript compiler options are unknown"
                        Files.isDirectory(tsDir.resolve("node_modules/typescript")) && isOnPath("npx") ->
                            addProjectBuild("tsc", "${invoke("npx")} --no-install tsc --noEmit -p .", tsDir, file)
                        else -> unplanned += file to "TypeScript is not installed in node_modules (run the project's install first)"
                    }
                }
                "c", "cpp", "cc", "cxx" -> {
                    val cpp = ext != "c"
                    val compiler = (if (cpp) listOf("g++", "clang++") else listOf("gcc", "clang")).firstOrNull(isOnPath)
                    if (compiler == null) {
                        unplanned += file to "no ${if (cpp) "g++ or clang++" else "gcc or clang"} on PATH"
                    } else {
                        val std = if (cpp) "-std=c++17" else "-std=c11"
                        addTo(compiler, "${invoke(compiler)} -fsyntax-only $std ${quote(absolute.toString())}", dir, file)
                    }
                }
                "js", "mjs", "cjs" -> {
                    if (isOnPath("node")) {
                        addTo("node --check", "${invoke("node")} --check ${quote(absolute.toString())}", root, file)
                    } else {
                        unplanned += file to "no node on PATH"
                    }
                }
                "py" -> {
                    val python = (if (isWindows) listOf("python", "python3") else listOf("python3", "python")).firstOrNull(isOnPath)
                    if (python == null) {
                        unplanned += file to "no python on PATH"
                    } else {
                        addTo("py_compile", "${invoke(python)} -I -m py_compile ${quote(absolute.toString())}", root, file)
                    }
                }
                else -> unplanned += file to "no compiler step for this file type"
            }
        }
        return plans.values.toList() to unplanned
    }

    private fun run(plan: Plan, timeoutSeconds: Int): CheckStepResult {
        val step = plan.label
        val rule = commandRuleMatcher.match(plan.command)
        if (rule.action == RuleAction.BLOCK) {
            return CheckStepResult.notChecked(step, plan.files, "command blocked by a security rule: ${plan.command}")
        }
        // The rule above judges the build command itself; a wrapper without its exec bit then runs through sh.
        val launch = WrapperScriptLauncher.launch(plan.command, plan.workingDir.toFile(), isWindows)
        if (launch.note != null) {
            logger.warn { "[CHECK] ${launch.note}: running '${launch.command}' in ${plan.workingDir}" }
        } else {
            logger.info { "[CHECK] running '${plan.command}' in ${plan.workingDir}" }
        }
        val execution = try {
            runner.run(launch.command, plan.workingDir.toFile(), timeoutSeconds)
        } catch (e: IOException) {
            return CheckStepResult.notChecked(step, plan.files, "could not start '${plan.command}': ${e.message}")
        }
        if (execution.timedOut) {
            return CheckStepResult.notChecked(step, plan.files, "'${plan.command}' did not finish within $timeoutSeconds s")
        }
        if (execution.exitCode == 0) {
            return CheckStepResult.of(step, plan.files, emptyList())
        }
        val lines = errorLines(execution.output)
        val problems = lines.map { CodeProblem(file = plan.files.singleOrNull() ?: "", line = null, column = null, message = it) }
            .ifEmpty {
                listOf(CodeProblem("", null, null, "'${plan.command}' exited with code ${execution.exitCode}"))
            }
        val note = listOfNotNull("exit code ${execution.exitCode}", launch.note).joinToString("; ")
        return CheckStepResult(step, plan.files, CheckStatus.ERRORS, problems, note = note)
    }

    private fun gradleWrapper() = if (isWindows) "gradlew.bat" else "gradlew"

    private fun exists(dir: Path, name: String) = Files.exists(dir.resolve(name))

    /** Nearest directory from [start] up to [root] (inclusive) that satisfies [test]. */
    private fun nearest(start: Path, root: Path, test: (Path) -> Boolean): Path? {
        var dir: Path? = start
        while (dir != null && dir.startsWith(root)) {
            if (test(dir)) return dir
            dir = dir.parent
        }
        return null
    }

    /** Highest directory from [start] up to [root] (inclusive) that satisfies [test]: the build root of a multi-module build. */
    private fun topmost(start: Path, root: Path, test: (Path) -> Boolean): Path? {
        var dir: Path? = start
        var found: Path? = null
        while (dir != null && dir.startsWith(root)) {
            if (test(dir)) found = dir
            dir = dir.parent
        }
        return found
    }

    /** PowerShell runs a quoted program only after `&`; sh needs nothing. */
    private fun invoke(program: String) = if (isWindows) "& ${quote(program)}" else quote(program)

    private fun quote(arg: String) = if (isWindows) {
        "'" + arg.replace("'", "''") + "'"
    } else {
        "'" + arg.replace("'", "'\\''") + "'"
    }

    companion object {
        const val STEP = "compiler"
        private const val MAX_ERROR_LINES = 40

        private val ERROR_LINE = Regex(
            // node --check and javac name the location on a line of its own ("file.js:2"), Python as
            // 'File "x.py", line 2'.
            """(?i)(^e: |\berror\b|SyntaxError|\bundefined reference\b|^\s*-->\s|:\d+:\d+:|:\d+: |\.\w+:\d+$|, line \d+)""",
        )

        /** Lines that look like diagnostics; when none do, the end of the output. */
        internal fun errorLines(output: String): List<String> {
            val lines = output.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            val matched = lines.filter { ERROR_LINE.containsMatchIn(it) && !it.contains("warning", ignoreCase = true) }
            return (matched.ifEmpty { lines.takeLast(15) }).take(MAX_ERROR_LINES).map { it.take(400) }
        }

        fun defaultIsOnPath(program: String): Boolean {
            val path = System.getenv("PATH") ?: return false
            val windows = System.getProperty("os.name").lowercase().contains("windows")
            val extensions = if (windows) {
                listOf("") + (System.getenv("PATHEXT") ?: ".EXE;.CMD;.BAT").split(';').map { it.lowercase() }
            } else {
                listOf("")
            }
            return path.split(File.pathSeparatorChar).filter { it.isNotBlank() }
                // Windows ships "python" stubs there that open the Store instead of running anything.
                .filterNot { windows && program.startsWith("python") && it.contains("WindowsApps", ignoreCase = true) }
                .any { dir ->
                extensions.any { ext ->
                    val candidate = File(dir, program + ext)
                    candidate.isFile && (windows || candidate.canExecute())
                }
            }
        }
    }
}
