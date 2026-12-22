package pl.jclab.refio.core.security.sandbox

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.security.ExecutionIntent
import pl.jclab.refio.core.security.ExecutionIsolationMode
import pl.jclab.refio.core.security.ExecutionIsolationUnavailable
import pl.jclab.refio.core.security.ExecutionPolicy
import pl.jclab.refio.core.security.IsolationLevel
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Which backend a machine gets and what each isolation mode does with code the model wrote. The
 * probes are replaced, so nothing here depends on the machine running the tests.
 */
@DisabledOnOs(OS.WINDOWS)
class ExecutionSandboxesTest {

    @TempDir
    lateinit var root: Path

    private val project: Path get() = Files.createDirectories(root.resolve("project"))
    private val command = listOf("/bin/sh", "-c", "echo hi")

    private fun modelCode() = ExecutionPolicy.forModelCode(project, Files.createDirectories(root.resolve("home")))

    private fun toolchain() = ExecutionPolicy(
        intent = ExecutionIntent.PROJECT_TOOLCHAIN,
        workingDirectory = project,
        writableRoots = listOf(project),
        networkAllowed = true,
    )

    private val seatbelt = SandboxDetection(
        SeatbeltExecutionSandbox(Path.of("/usr/bin/sandbox-exec"), tempRoot = Path.of(System.getProperty("java.io.tmpdir"))),
        SeatbeltExecutionSandbox.NAME,
        "sandbox-exec works",
    )

    private val bwrapLocation = Path.of("/usr/bin/bwrap")

    @Test
    fun `required mode refuses model code when the probe fails and names the reason`() {
        val probed = mutableListOf<List<String>>()
        val detection = ExecutionSandboxes.detect(
            osName = "Linux",
            probe = { probed += it; 1 },
            isExecutable = { it == bwrapLocation },
        )
        assertNull(detection.backend)
        assertEquals(bwrapLocation.toString(), probed.single().first(), "the probe runs the system bwrap")

        val sandbox = IsolatingExecutionSandbox({ ExecutionIsolationMode.REQUIRED }, { detection })
        val error = assertFailsWith<ExecutionIsolationUnavailable> { sandbox.prepare(command, modelCode()) }

        assertTrue(error.message!!.contains("user namespace"), "the user needs the reason to fix it: ${error.message}")
        assertTrue(error.message!!.contains("execution_isolation=required"), "${error.message}")
    }

    @Test
    fun `missing bwrap is a reason of its own, and nothing is probed`() {
        var probes = 0
        val detection = ExecutionSandboxes.detect("Linux", probe = { probes++; 0 }, isExecutable = { false })

        assertNull(detection.backend)
        assertTrue(detection.reason.contains("not installed"), detection.reason)
        assertEquals(0, probes)
    }

    @Test
    fun `auto mode falls back to the host and warns once per session`() {
        val detection = SandboxDetection(null, null, "bubblewrap is not installed")
        val warnings = mutableListOf<String>()
        val sandbox = IsolatingExecutionSandbox({ ExecutionIsolationMode.AUTO }, { detection }, warn = { warnings += it })

        val first = sandbox.prepare(command, modelCode())
        val second = sandbox.prepare(command, modelCode())

        assertEquals(command, first.processBuilder.command(), "runs unchanged on the host")
        assertNull(first.confinement)
        assertNull(second.confinement)
        assertEquals(1, warnings.size, "once per session, not per call: $warnings")
        assertTrue(warnings.single().contains("bubblewrap is not installed"), warnings.single())
    }

    @Test
    fun `exit code 71 on macOS means already sandboxed, not broken`() {
        val detection = ExecutionSandboxes.detect("Mac OS X", probe = { ExecutionSandboxes.ALREADY_SANDBOXED_EXIT_CODE }, isExecutable = { true })

        assertNull(detection.backend)
        assertTrue(detection.reason.contains("already runs inside a sandbox"), detection.reason)
    }

    @Test
    fun `a working sandbox-exec on macOS becomes the seatbelt backend`() {
        val probed = mutableListOf<List<String>>()
        val detection = ExecutionSandboxes.detect("Mac OS X", probe = { probed += it; 0 }, isExecutable = { true })

        assertNotNull(detection.backend)
        assertEquals(SeatbeltExecutionSandbox.NAME, detection.backendName)
        assertEquals("/usr/bin/sandbox-exec", probed.single().first())
    }

    @Test
    fun `windows has no backend and says so`() {
        val detection = ExecutionSandboxes.detect("Windows 11", probe = { 0 }, isExecutable = { true })

        assertNull(detection.backend)
        assertTrue(detection.reason.contains("no sandbox backend"), detection.reason)
    }

    @Test
    fun `the user's toolchain is never wrapped, even where a sandbox exists`() {
        val sandbox = IsolatingExecutionSandbox({ ExecutionIsolationMode.REQUIRED }, { seatbelt })

        val prepared = sandbox.prepare(command, toolchain())

        assertEquals(command, prepared.processBuilder.command())
        assertNull(prepared.confinement)
        assertEquals(command, sandbox.newProcessBuilder(command, toolchain()).command())
    }

    @Test
    fun `model code goes into the sandbox in auto and required mode`() {
        listOf(ExecutionIsolationMode.AUTO, ExecutionIsolationMode.REQUIRED).forEach { mode ->
            IsolatingExecutionSandbox({ mode }, { seatbelt }).prepare(command, modelCode()).use { prepared ->
                assertEquals("/usr/bin/sandbox-exec", prepared.processBuilder.command().first(), "mode $mode")
                assertEquals(command, prepared.processBuilder.command().takeLast(command.size))
                assertEquals(SeatbeltExecutionSandbox.NAME, prepared.confinement?.backend)
                assertTrue(prepared.confinement!!.networkBlocked)
            }
        }
    }

    @Test
    fun `off runs model code on the host even where a sandbox exists`() {
        val sandbox = IsolatingExecutionSandbox({ ExecutionIsolationMode.OFF }, { seatbelt })

        val prepared = sandbox.prepare(command, modelCode())

        assertEquals(command, prepared.processBuilder.command())
        assertNull(prepared.confinement)
        assertEquals(IsolationLevel.NONE, sandbox.isolationLevel)
    }

    @Test
    fun `isolation level reports the sandbox only when model code will really be confined`() {
        val none = SandboxDetection(null, null, "no sandbox backend on this operating system")

        assertEquals(IsolationLevel.OS_SANDBOX, IsolatingExecutionSandbox({ ExecutionIsolationMode.AUTO }, { seatbelt }).isolationLevel)
        assertEquals(IsolationLevel.NONE, IsolatingExecutionSandbox({ ExecutionIsolationMode.AUTO }, { none }).isolationLevel)
    }

    private fun confinedCommand() =
        ExecutionPolicy.forProjectCommands(project, networkAllowed = true, home = Files.createDirectories(root.resolve("home")))

    @Test
    fun `a confined terminal command goes into the sandbox with the network it was given`() {
        IsolatingExecutionSandbox({ ExecutionIsolationMode.AUTO }, { seatbelt }).prepare(command, confinedCommand()).use { prepared ->
            assertEquals("/usr/bin/sandbox-exec", prepared.processBuilder.command().first())
            assertEquals(command, prepared.processBuilder.command().takeLast(command.size))
            assertEquals(false, prepared.confinement?.networkBlocked)
        }
    }

    @Test
    fun `required mode refuses a confined terminal command without a backend and names the way out`() {
        val none = SandboxDetection(null, null, "bubblewrap is not installed")
        val sandbox = IsolatingExecutionSandbox({ ExecutionIsolationMode.REQUIRED }, { none })

        val error = assertFailsWith<ExecutionIsolationUnavailable> { sandbox.prepare(command, confinedCommand()) }

        assertTrue(error.message!!.contains("bubblewrap is not installed"), "${error.message}")
        assertTrue(error.message!!.contains("execution_isolation.excluded_commands"), "${error.message}")
    }

    @Test
    fun `auto mode runs a confined command on the host without a backend and warns once, apart from model code`() {
        val none = SandboxDetection(null, null, "bubblewrap is not installed")
        val warnings = mutableListOf<String>()
        val sandbox = IsolatingExecutionSandbox({ ExecutionIsolationMode.AUTO }, { none }, warn = { warnings += it })

        val first = sandbox.prepare(command, confinedCommand())
        sandbox.prepare(command, confinedCommand())
        sandbox.prepare(command, modelCode())

        assertEquals(command, first.processBuilder.command())
        assertNull(first.confinement)
        assertEquals(2, warnings.size, "one warning for commands, one for model code: $warnings")
        assertTrue(warnings.first().contains("all_commands"), warnings.first())
    }

    @Test
    fun `a command stays out of the ide terminal only when it will be confined or refused`() {
        val none = SandboxDetection(null, null, "no sandbox backend on this operating system")

        assertTrue(IsolatingExecutionSandbox({ ExecutionIsolationMode.AUTO }, { seatbelt }).requiresLocalProcess(confinedCommand()))
        assertTrue(IsolatingExecutionSandbox({ ExecutionIsolationMode.REQUIRED }, { none }).requiresLocalProcess(confinedCommand()))
        assertFalse(IsolatingExecutionSandbox({ ExecutionIsolationMode.AUTO }, { none }).requiresLocalProcess(confinedCommand()))
        assertFalse(IsolatingExecutionSandbox({ ExecutionIsolationMode.OFF }, { seatbelt }).requiresLocalProcess(confinedCommand()))
        assertFalse(IsolatingExecutionSandbox({ ExecutionIsolationMode.REQUIRED }, { seatbelt }).requiresLocalProcess(toolchain()))
    }
}
