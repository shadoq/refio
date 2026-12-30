package pl.jclab.refio.core.tools.check

import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.turn.ProcessVerificationCommandRunner
import pl.jclab.refio.core.services.turn.VerificationCommandRunner
import pl.jclab.refio.core.services.turn.WrapperScriptLauncher
import pl.jclab.refio.core.tools.security.CommandRuleMatcher
import pl.jclab.refio.core.tools.security.RuleAction
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

private val logger = dualLogger("ToolchainChecker")

/**
 * Runs the compiler, type checker or build tool that fits the checked files, when it is installed.
 *
 * A project build (Gradle, Maven, Cargo, Go modules, tsc with a tsconfig) wins over checking a
 * single file, because only the build knows the classpath and the other files. A file outside any
 * build is checked alone (gcc/g++ -fsyntax-only, javac, rustc, go vet, node --check, py_compile).
 * Kotlin files outside any build are compiled together, and when that fails once more with the
 * project's other Kotlin files, because kotlinc knows only the files it is given. The verdict comes
 * from the exit code, never from searching the output for "error".
 *
 * A project build runs the build definition files, which the agent can edit without the approval a
 * terminal command asks for. So once any of them differs from what it was when the project was
 * first opened in this process, the build is not run here.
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

    /** Build files as first seen by this process, before any tool could have written them. */
    private val buildFilesAtOpen: Map<String, String> =
        openedProjects.computeIfAbsent(projectRoot.toAbsolutePath().normalize()) { buildFiles(it) }

    private fun tempDir(): Path = newTempDir().also { synchronized(tempDirs) { tempDirs.add(it) } }

    /** One command to run, in [workingDir], covering [files] (project-relative, '/' separated). */
    internal data class Plan(val label: String, val command: String, val workingDir: Path, val files: List<String>) {
        /** The command as named in a report; one that lists many files would fill it. */
        val shownCommand: String get() = if (command.length > MAX_SHOWN_COMMAND) command.take(MAX_SHOWN_COMMAND) + "..." else command
    }

    fun check(files: List<String>, timeoutSeconds: Int): List<CheckStepResult> {
        val root = projectRoot.toAbsolutePath().normalize()
        val (plans, unplanned) = plan(files)
        val results = try {
            plans.map { if (it.label == KOTLINC) runKotlinc(it, timeoutSeconds) else run(it, timeoutSeconds) }.toMutableList()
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
        val kotlinFiles = mutableListOf<String>()
        val trusted = projectTrusted()
        val changed by lazy { changedBuildFiles(root) }

        fun addTo(label: String, command: String, dir: Path, file: String) {
            val key = command to dir
            val existing = plans[key]
            plans[key] = existing?.copy(files = existing.files + file) ?: Plan(label, command, dir, listOf(file))
        }

        /** A step that runs code from the repository. */
        fun addProjectBuild(label: String, command: String, dir: Path, file: String) {
            when {
                !trusted -> unplanned += file to "$label would run the project's own code and the project is not trusted"
                changed.isNotEmpty() -> unplanned += file to
                    "$label was skipped: build files changed since the project was opened " +
                    "(${changed.take(MAX_LISTED_BUILD_FILES).joinToString()}) and the build would execute them. " +
                    "Run the build with run_terminal_command instead"
                else -> addTo(label, command, dir, file)
            }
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
                        ext == "kt" && isOnPath(KOTLINC) -> kotlinFiles += file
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
        val kotlinPlan = kotlinFiles.takeIf { it.isNotEmpty() }
            ?.let { Plan(KOTLINC, kotlincCommand(it.map { file -> root.resolve(file).normalize() }), root, it) }
        return (plans.values + listOfNotNull(kotlinPlan)) to unplanned
    }

    private fun kotlincCommand(sources: List<Path>) =
        "${invoke(KOTLINC)} -d ${quote(tempDir().toString())} ${sources.joinToString(" ") { quote(it.toString()) }}"

    /**
     * Compiles the files of [plan], and when that fails, compiles them again with the project's other
     * Kotlin files: a name declared in a file nobody asked to check is not an error. What the other
     * files get wrong themselves is not reported as a problem of the checked ones.
     */
    private fun runKotlinc(plan: Plan, timeoutSeconds: Int): CheckStepResult =
        run(plan, timeoutSeconds) { output, note ->
            val checked = plan.files.map { plan.workingDir.resolve(it).normalize() }
            val others = kotlinFilesOutsideBuilds(plan.workingDir) - checked.toSet()
            fun undecided(why: String) = CheckStepResult.notChecked(
                plan.label, plan.files, "$why; compiled without them: ${errorLines(output).take(MAX_LISTED_ERRORS).joinToString("; ") { it.trim() }}",
            )
            when {
                others.isEmpty() -> errors(plan, output, note)
                others.size > MAX_OTHER_SOURCES -> undecided("the project has ${others.size} other Kotlin files and no build to compile them with")
                else -> run(plan.copy(command = kotlincCommand(checked + others)), timeoutSeconds) { together, togetherNote ->
                    val own = errorLines(together, plan)
                    if (own.isEmpty()) {
                        undecided("other Kotlin files of the project do not compile")
                    } else {
                        CheckStepResult(plan.label, plan.files, CheckStatus.ERRORS, problems(plan, own), note = togetherNote)
                    }
                }
            }
        }

    /** Kotlin sources under [root] that no Gradle or Maven build covers, without tool and output folders. */
    private fun kotlinFilesOutsideBuilds(root: Path): List<Path> {
        // Walked from the real folder: a project opened through a link would be seen as one file.
        val real = runCatching { root.toRealPath() }.getOrDefault(root)
        val found = mutableListOf<Path>()
        Files.walkFileTree(real, emptySet(), MAX_BUILD_FILE_DEPTH, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (dir == real) return FileVisitResult.CONTINUE
                val skipped = dir.fileName.toString() == "node_modules" || isToolOrOutputFolder(real, dir) || JVM_BUILD_FILES.any { exists(dir, it) }
                return if (skipped) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (attrs.isRegularFile && file.fileName.toString().endsWith(".kt")) found.add(root.resolve(real.relativize(file).toString()))
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
        })
        return found.sorted()
    }

    /** Runs [plan]; [onErrors] turns the output of a failed command and the note about it into the result. */
    private fun run(
        plan: Plan,
        timeoutSeconds: Int,
        onErrors: (output: String, note: String) -> CheckStepResult = { output, note -> errors(plan, output, note) },
    ): CheckStepResult {
        val step = plan.label
        val rule = commandRuleMatcher.match(plan.command)
        if (rule.action == RuleAction.BLOCK) {
            return CheckStepResult.notChecked(step, plan.files, "command blocked by a security rule: ${plan.shownCommand}")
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
            return CheckStepResult.notChecked(step, plan.files, "could not start '${plan.shownCommand}': ${e.message}")
        }
        if (execution.timedOut) {
            return CheckStepResult.notChecked(step, plan.files, "'${plan.shownCommand}' did not finish within $timeoutSeconds s")
        }
        if (execution.exitCode == 0) {
            return CheckStepResult.of(step, plan.files, emptyList())
        }
        return onErrors(execution.output, listOfNotNull("exit code ${execution.exitCode}", launch.note).joinToString("; "))
    }

    private fun errors(plan: Plan, output: String, note: String): CheckStepResult {
        val problems = problems(plan, errorLines(output))
            .ifEmpty { listOf(CodeProblem("", null, null, "'${plan.shownCommand}' failed: $note")) }
        return CheckStepResult(plan.label, plan.files, CheckStatus.ERRORS, problems, note = note)
    }

    private fun problems(plan: Plan, lines: List<String>) =
        lines.map { CodeProblem(file = plan.files.singleOrNull() ?: "", line = null, column = null, message = it) }

    private fun changedBuildFiles(root: Path): List<String> {
        val now = buildFiles(root)
        return (buildFilesAtOpen.keys + now.keys).filter { buildFilesAtOpen[it] != now[it] }.sorted()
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
        private const val MAX_LISTED_BUILD_FILES = 5
        private const val MAX_BUILD_FILE_DEPTH = 16
        private const val MAX_SHOWN_COMMAND = 400
        private const val MAX_LISTED_ERRORS = 3
        private const val KOTLINC = "kotlinc"

        /** More files than this are not one small program, and compiling them would hold up the turn. */
        private const val MAX_OTHER_SOURCES = 200

        private val JVM_BUILD_FILES = listOf(
            "gradlew", "gradlew.bat", "settings.gradle.kts", "settings.gradle", "build.gradle.kts", "build.gradle", "pom.xml",
        )

        private val openedProjects = ConcurrentHashMap<Path, Map<String, String>>()

        private val BUILD_FILE_NAMES = setOf(
            "gradle.properties", "gradlew", "gradlew.bat", "pom.xml", "mvnw", "mvnw.cmd",
            "Cargo.toml", "build.rs", "rust-toolchain", "rust-toolchain.toml", "package.json", ".npmrc",
        )

        /** Folders whose every file takes part in a build. */
        private val BUILD_FOLDERS = setOf("buildSrc", "build-logic", ".mvn", ".cargo")

        /** Output and tool folders; inside a source tree (`src/.../build`) the name is a package. */
        private val OUTPUT_FOLDERS = setOf("build", "target", "out", ".gradle", ".kotlin")
        private val SKIPPED_FOLDERS = setOf(".git", ".idea", ".refio")

        /** The compiler `npx --no-install tsc` starts, the one part of `node_modules` looked at. */
        private val TSC_FILES = listOf(".bin/tsc", ".bin/tsc.cmd", "typescript/bin/tsc", "typescript/lib/tsc.js")

        private fun isToolOrOutputFolder(root: Path, dir: Path): Boolean {
            val name = dir.fileName.toString()
            return name in SKIPPED_FOLDERS || (name in OUTPUT_FOLDERS && root.relativize(dir).none { it.toString() == "src" })
        }

        /** Project-relative path to content digest of every file a build step executes or obeys. */
        private fun buildFiles(projectRoot: Path): Map<String, String> {
            // A project opened through a link must still be walked, not seen as one file.
            val root = runCatching { projectRoot.toRealPath() }.getOrDefault(projectRoot)
            val found = mutableMapOf<String, String>()
            fun relative(path: Path) = root.relativize(path).joinToString("/")
            fun add(file: Path) {
                found[relative(file)] = runCatching {
                    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)).joinToString("") { "%02x".format(it) }
                }.getOrDefault("unreadable")
            }
            val visitor = object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (dir == root) return FileVisitResult.CONTINUE
                    val name = dir.fileName.toString()
                    if (name == "node_modules") {
                        TSC_FILES.map { dir.resolve(it) }.filter { Files.isRegularFile(it) }.forEach { add(it) }
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    return if (isToolOrOutputFolder(root, dir)) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    val segments = relative(file).split('/')
                    val name = segments.last()
                    val folders = segments.dropLast(1)
                    val gradleFolder = "gradle" in folders && (name.endsWith(".toml") || "wrapper" in folders)
                    if (name in BUILD_FILE_NAMES || name.endsWith(".gradle") || name.endsWith(".gradle.kts") ||
                        gradleFolder || folders.any { it in BUILD_FOLDERS }
                    ) {
                        add(file)
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            }
            if (Files.isDirectory(root)) {
                Files.walkFileTree(root, emptySet(), MAX_BUILD_FILE_DEPTH, visitor)
            }
            return found
        }

        private val ERROR_LINE = Regex(
            // node --check and javac name the location on a line of its own ("file.js:2"), Python as
            // 'File "x.py", line 2'.
            """(?i)(^e: |\berror\b|SyntaxError|\bundefined reference\b|^\s*-->\s|:\d+:\d+:|:\d+: |\.\w+:\d+$|, line \d+)""",
        )

        /** Lines that look like diagnostics; when none do, the end of the output. */
        internal fun errorLines(output: String): List<String> {
            val lines = output.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            return diagnostics(lines).ifEmpty { lines.takeLast(15) }.take(MAX_ERROR_LINES).map { it.take(400) }
        }

        /**
         * Diagnostics about the files of [plan], so none about other files. kotlinc names a file by its
         * path in the working folder, or by the full path when the project was opened through a link.
         */
        private fun errorLines(output: String, plan: Plan): List<String> {
            val names = plan.files + plan.files.map { plan.workingDir.resolve(it).toString().replace('\\', '/') }
            return diagnostics(output.lines().map { it.trimEnd() })
                .filter { line -> names.any { line.replace('\\', '/').startsWith("$it:") } }
                .take(MAX_ERROR_LINES).map { it.take(400) }
        }

        private fun diagnostics(lines: List<String>) =
            lines.filter { ERROR_LINE.containsMatchIn(it) && !it.contains("warning", ignoreCase = true) }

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
