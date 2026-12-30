package pl.jclab.refio.core.tools.check

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.services.turn.VerificationCommandRunner
import pl.jclab.refio.core.services.turn.VerificationExecution
import pl.jclab.refio.core.services.turn.WrapperScriptLauncher
import pl.jclab.refio.core.tools.security.CommandRuleDefaults
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

class ToolchainCheckerTest {

    @TempDir
    lateinit var root: Path

    private class FakeRunner(private val reply: (String) -> VerificationExecution) : VerificationCommandRunner {
        val commands = mutableListOf<Pair<String, File>>()
        override fun run(command: String, workingDir: File, timeoutSeconds: Int): VerificationExecution {
            commands += command to workingDir
            return reply(command)
        }
    }

    private fun checker(runner: VerificationCommandRunner, onPath: Set<String>, windows: Boolean = false) =
        ToolchainChecker(root, CommandRuleDefaults.createDefaultMatcher(), runner, isOnPath = { it in onPath }, isWindows = windows, projectTrusted = { true })

    private fun write(path: String, text: String = "") {
        val file = root.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    @Test
    fun `a failing compiler is an error with the compiler's own lines, whatever words they use`() {
        write("main.c", "int main() { return 0 }")
        val runner = FakeRunner {
            VerificationExecution(1, "main.c: In function 'main':\nmain.c:1:23: error: expected ';' before '}' token\n")
        }

        val results = checker(runner, setOf("gcc")).check(listOf("main.c"), 60)

        val step = results.single()
        assertEquals(CheckStatus.ERRORS, step.status)
        assertTrue(step.problems.any { it.message.contains("expected ';'") }, "problems: ${step.problems}")
        assertTrue(runner.commands.single().first.contains("-fsyntax-only"))
    }

    @Test
    fun `exit code zero is clean even when the output mentions errors`() {
        write("app.py", "print('error: none')")
        val runner = FakeRunner { VerificationExecution(0, "error: this is just program output") }

        val step = checker(runner, setOf("python3")).check(listOf("app.py"), 60).single()

        assertEquals(CheckStatus.CLEAN, step.status)
    }

    @Test
    fun `a missing compiler is not checked, never clean`() {
        write("main.rs", "fn main() {}")
        val runner = FakeRunner { error("must not run") }

        val step = checker(runner, emptySet()).check(listOf("main.rs"), 60).single()

        assertEquals(CheckStatus.NOT_CHECKED, step.status)
        assertTrue(step.note!!.contains("rustc"))
        assertTrue(runner.commands.isEmpty())
    }

    @Test
    fun `a command that cannot start is not checked`() {
        write("app.js", "const a = 1;")
        val runner = object : VerificationCommandRunner {
            override fun run(command: String, workingDir: File, timeoutSeconds: Int): VerificationExecution = throw IOException("boom")
        }

        val step = checker(runner, setOf("node")).check(listOf("app.js"), 60).single()

        assertEquals(CheckStatus.NOT_CHECKED, step.status)
    }

    @Test
    fun `a timeout is not checked`() {
        write("app.js", "const a = 1;")
        val runner = FakeRunner { VerificationExecution(-1, "", timedOut = true) }

        val step = checker(runner, setOf("node")).check(listOf("app.js"), 5).single()

        assertEquals(CheckStatus.NOT_CHECKED, step.status)
    }

    @Test
    fun `kotlin and java files of a gradle multi-module build run one build from the wrapper's folder`() {
        write("gradlew.bat")
        write("settings.gradle.kts")
        write("app/build.gradle.kts")
        write("app/src/main/kotlin/A.kt", "class A")
        write("app/src/main/java/B.java", "class B {}")
        val runner = FakeRunner { VerificationExecution(0, "") }

        val results = checker(runner, emptySet(), windows = true)
            .check(listOf("app/src/main/kotlin/A.kt", "app/src/main/java/B.java"), 60)

        val (command, dir) = runner.commands.single()
        assertEquals(root.toFile().canonicalPath, dir.canonicalPath)
        assertTrue(command.startsWith("& '.\\gradlew.bat' testClasses"), command)
        assertEquals(listOf("app/src/main/kotlin/A.kt", "app/src/main/java/B.java"), results.single().files)
    }

    @Test
    @DisabledOnOs(OS.WINDOWS, disabledReason = "the exec bit is a POSIX file permission")
    fun `a gradlew without the exec bit is run through sh instead of failing with permission denied`() {
        write("gradlew", "#!/bin/sh\n")
        root.resolve("gradlew").toFile().setExecutable(false, false)
        write("settings.gradle.kts")
        write("src/main/kotlin/A.kt", "class A")
        val runner = FakeRunner { VerificationExecution(1, "e: A.kt:1:1 Unresolved reference") }

        val result = checker(runner, emptySet()).check(listOf("src/main/kotlin/A.kt"), 60).single()

        val command = runner.commands.single().first
        assertTrue(command.startsWith("sh './gradlew' testClasses"), command)
        assertTrue(result.note!!.contains(WrapperScriptLauncher.NOTE)) { result.note }
    }

    @Test
    fun `a project the user did not trust has none of its build code run`() {
        write("gradle-app/gradlew.bat")
        write("gradle-app/gradlew")
        write("gradle-app/A.kt")
        write("maven-app/pom.xml")
        write("maven-app/B.java")
        write("crate/Cargo.toml")
        write("crate/src/main.rs")
        write("lone/x.rs")
        write("web/tsconfig.json")
        write("web/node_modules/typescript/package.json")
        write("web/a.ts")
        val runner = FakeRunner { VerificationExecution(0, "") }
        val untrusted = ToolchainChecker(root, CommandRuleDefaults.createDefaultMatcher(), runner, isOnPath = { true })

        val steps = untrusted.check(
            listOf("gradle-app/A.kt", "maven-app/B.java", "crate/src/main.rs", "lone/x.rs", "web/a.ts"), 60,
        )

        assertTrue(runner.commands.isEmpty(), "ran: ${runner.commands}")
        assertTrue(steps.all { it.status == CheckStatus.NOT_CHECKED })
        assertTrue(steps.all { it.note!!.contains("not trusted") }, steps.toString())
    }

    @Test
    fun `checking a single file loads no code lying next to it`() {
        write("app.py", "x = 1")
        write("Lone.java", "class Lone {}")
        val runner = FakeRunner { VerificationExecution(0, "") }

        ToolchainChecker(root, CommandRuleDefaults.createDefaultMatcher(), runner, isOnPath = { it in setOf("python", "python3", "javac") })
            .check(listOf("app.py", "Lone.java"), 60)

        val commands = runner.commands.map { it.first }
        assertTrue(commands.any { " -I -m py_compile" in it }, "python must not import modules from the project: $commands")
        assertTrue(commands.any { "-proc:none" in it }, "javac must not run annotation processors from the project: $commands")
        assertTrue(commands.any { "-processorpath" in it }, "javac must not look for its plugins in the project: $commands")
    }

    @Test
    fun `kotlin files outside a build are compiled together, so one may use what another declares`() {
        write("src/Config.kt", "object Config { const val RETRIES = 5 }")
        write("src/HttpClient.kt", "class HttpClient { val retries = Config.RETRIES }")
        val runner = FakeRunner { VerificationExecution(0, "") }

        val step = checker(runner, setOf("kotlinc")).check(listOf("src/Config.kt", "src/HttpClient.kt"), 60).single()

        assertEquals(CheckStatus.CLEAN, step.status)
        assertEquals(listOf("src/Config.kt", "src/HttpClient.kt"), step.files)
        assertEquals(1, runner.commands.size, "one compilation: ${runner.commands}")
    }

    /** kotlinc as it behaves for real: it knows a declaration only when the file with it is on the command line. */
    private fun kotlincNeeding(file: String, errorWithout: String, outputWith: VerificationExecution) = FakeRunner { command ->
        if (file in command) outputWith else VerificationExecution(1, "$errorWithout\n    fun load() = fetchRecord()\n")
    }

    @Test
    fun `a name declared in a kotlin file nobody asked to check is not an error`() {
        write("src/Api.kt", "fun fetchRecord() = 1")
        write("src/Client.kt", "class Client { fun load() = fetchRecord() }")
        val runner = kotlincNeeding("Api.kt", "src/Client.kt:1:29: error: unresolved reference 'fetchRecord'.", VerificationExecution(0, ""))

        val step = checker(runner, setOf("kotlinc")).check(listOf("src/Client.kt"), 60).single()

        assertEquals(CheckStatus.CLEAN, step.status, "problems: ${step.problems}")
    }

    @Test
    fun `a real error in the checked kotlin file is reported without the errors of the other files`() {
        write("src/Api.kt", "fun fetchRecord() = 1")
        write("src/Client.kt", "class Client { fun load(): String = fetchRecord() }")
        write("lab/Broken.kt", "fun broken( = 1")
        val runner = kotlincNeeding(
            "Api.kt",
            "src/Client.kt:1:37: error: unresolved reference 'fetchRecord'.",
            VerificationExecution(1, "lab/Broken.kt:1:12: error: syntax error: Expecting ')'.\nsrc/Client.kt:1:37: error: return type mismatch: expected 'String', actual 'Int'.\n"),
        )

        val step = checker(runner, setOf("kotlinc")).check(listOf("src/Client.kt"), 60).single()

        assertEquals(CheckStatus.ERRORS, step.status)
        assertEquals(listOf("src/Client.kt:1:37: error: return type mismatch: expected 'String', actual 'Int'."), step.problems.map { it.message })
    }

    @Test
    fun `an error named by its full path, as in a project opened through a link, is still the checked file's`() {
        write("src/Api.kt", "fun fetchRecord() = 1")
        write("src/Client.kt", "class Client { fun load(): String = fetchRecord() }")
        val client = root.resolve("src/Client.kt")
        val runner = kotlincNeeding(
            "Api.kt",
            "$client:1:37: error: unresolved reference 'fetchRecord'.",
            VerificationExecution(1, "$client:1:37: error: return type mismatch: expected 'String', actual 'Int'.\n"),
        )

        val step = checker(runner, setOf("kotlinc")).check(listOf("src/Client.kt"), 60).single()

        assertEquals(CheckStatus.ERRORS, step.status, step.note)
    }

    @Test
    fun `when only the other kotlin files fail, the checked file is not checked, neither clean nor wrong`() {
        write("src/Client.kt", "class Client { fun load() = fetchRecord() }")
        write("lab/Broken.kt", "fun broken( = 1")
        val runner = kotlincNeeding(
            "Broken.kt",
            "src/Client.kt:1:29: error: unresolved reference 'fetchRecord'.",
            VerificationExecution(1, "lab/Broken.kt:1:12: error: syntax error: Expecting ')'.\n"),
        )

        val step = checker(runner, setOf("kotlinc")).check(listOf("src/Client.kt"), 60).single()

        assertEquals(CheckStatus.NOT_CHECKED, step.status)
        assertTrue(step.note!!.contains("unresolved reference 'fetchRecord'"), step.note)
    }

    @Test
    fun `kotlin files of a build in a subfolder and build output are not compiled with a lone file`() {
        write("Main.kt", "fun main() = missing()")
        write("app/build.gradle.kts")
        write("app/src/A.kt", "class A")
        write("out/Old.kt", "class Old")
        val runner = FakeRunner { VerificationExecution(1, "Main.kt:1:14: error: unresolved reference 'missing'.\n") }

        val step = checker(runner, setOf("kotlinc")).check(listOf("Main.kt"), 60).single()

        assertEquals(CheckStatus.ERRORS, step.status)
        assertEquals(1, runner.commands.size, "nothing else to compile it with: ${runner.commands}")
    }

    @Test
    fun `cargo project uses cargo check from the crate folder`() {
        write("crate/Cargo.toml")
        write("crate/src/main.rs", "fn main() {}")
        val runner = FakeRunner { VerificationExecution(101, "error[E0425]: cannot find value `y` in this scope\n  --> src/main.rs:2:5") }

        val step = checker(runner, setOf("cargo")).check(listOf("crate/src/main.rs"), 60).single()

        assertEquals(CheckStatus.ERRORS, step.status)
        assertTrue(runner.commands.single().first.contains("cargo' check"))
        assertTrue(runner.commands.single().second.path.endsWith("crate"))
    }

    @Test
    fun `typescript without a tsconfig is not checked instead of guessing compiler options`() {
        write("app.ts", "const a: number = 1;")

        val step = checker(FakeRunner { error("must not run") }, setOf("npx")).check(listOf("app.ts"), 60).single()

        assertEquals(CheckStatus.NOT_CHECKED, step.status)
    }

    @Test
    fun `file paths are quoted for the shell`() {
        write("my dir/it's.py", "x = 1")
        val runner = FakeRunner { VerificationExecution(0, "") }

        checker(runner, setOf("python3")).check(listOf("my dir/it's.py"), 60)

        assertTrue(runner.commands.single().first.contains("'\\''"), runner.commands.single().first)
    }

    @Test
    fun `error lines skip warnings and fall back to the end of the output`() {
        assertEquals(listOf("main.c:3:1: error: x"), ToolchainChecker.errorLines("main.c:2:1: warning: y\nmain.c:3:1: error: x\n"))
        assertEquals(listOf("something went wrong"), ToolchainChecker.errorLines("\nsomething went wrong\n"))
        assertEquals(
            listOf("C:\\p\\app.js:2", "SyntaxError: Unexpected token ';'"),
            ToolchainChecker.errorLines("C:\\p\\app.js:2\nconst b = [1, 2;\n               ^\n\nSyntaxError: Unexpected token ';'\n    at wrapSafe (node:internal)\n"),
        )
    }

    private fun gradleProject() {
        write("gradlew")
        write("gradlew.bat")
        write("settings.gradle.kts")
        write("build.gradle.kts")
        write("src/main/kotlin/A.kt", "class A")
    }

    @Test
    fun `a build definition changed after the project was opened keeps the build from running`() {
        listOf("build.gradle.kts", "gradle.properties", "gradle/libs.versions.toml", "buildSrc/src/main/kotlin/build/Evil.kt")
            .forEachIndexed { index, changed ->
                val project = "p$index"
                write("$project/gradlew")
                write("$project/settings.gradle.kts")
                write("$project/A.kt", "class A")
                val runner = FakeRunner { VerificationExecution(0, "") }
                val checker = ToolchainChecker(
                    root.resolve(project), CommandRuleDefaults.createDefaultMatcher(), runner,
                    isOnPath = { false }, isWindows = false, projectTrusted = { true },
                )

                write("$project/$changed", "// written by the agent")
                val step = checker.check(listOf("A.kt"), 60).single()

                assertTrue(runner.commands.isEmpty(), "$changed: ${runner.commands}")
                assertEquals(CheckStatus.NOT_CHECKED, step.status)
                assertTrue(step.note!!.contains(changed) && step.note!!.contains("run_terminal_command"), step.note)
            }
    }

    @Test
    fun `changed sources and build output leave the project build running`() {
        gradleProject()
        val runner = FakeRunner { VerificationExecution(0, "") }
        val checker = checker(runner, emptySet())

        write("src/main/kotlin/A.kt", "class A { val x = 1 }")
        write("build/generated/x.gradle")
        write("buildSrc/build/classes/X.class")
        val step = checker.check(listOf("src/main/kotlin/A.kt"), 60).single()

        assertEquals(CheckStatus.CLEAN, step.status, step.note)
        assertEquals(1, runner.commands.size)
    }

    @Test
    fun `a changed build file does not stop a syntax check that runs no project code`() {
        write("pom.xml")
        write("main.c", "int main() { return 0; }")
        val runner = FakeRunner { VerificationExecution(0, "") }
        val checker = checker(runner, setOf("gcc"))

        write("pom.xml", "<project/>")
        val step = checker.check(listOf("main.c"), 60).single()

        assertEquals(CheckStatus.CLEAN, step.status)
    }
}
