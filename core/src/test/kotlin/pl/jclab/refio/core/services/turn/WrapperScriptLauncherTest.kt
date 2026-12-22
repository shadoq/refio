package pl.jclab.refio.core.services.turn

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A wrapper script that lost its exec bit (cloned from Windows, unpacked from an archive) must not
 * turn the build check into a "permission denied" that says nothing about the code.
 */
@DisabledOnOs(OS.WINDOWS, disabledReason = "the exec bit is a POSIX file permission")
class WrapperScriptLauncherTest {

    @TempDir
    lateinit var projectDir: Path

    private fun script(name: String, executable: Boolean): File =
        projectDir.resolve(name).toFile().apply {
            writeText("#!/bin/sh\necho build\n")
            check(setExecutable(executable, false))
        }

    @Test
    fun `a gradlew without the exec bit runs through sh and says so`() {
        script("gradlew", executable = false)

        val launch = WrapperScriptLauncher.launch("./gradlew build -q", projectDir.toFile(), isWindows = false)

        assertEquals("sh ./gradlew build -q", launch.command)
        assertEquals(WrapperScriptLauncher.NOTE, launch.note)
    }

    @Test
    fun `an executable gradlew keeps its own command`() {
        script("gradlew", executable = true)

        val launch = WrapperScriptLauncher.launch("./gradlew build -q", projectDir.toFile(), isWindows = false)

        assertEquals("./gradlew build -q", launch.command)
        assertNull(launch.note)
    }

    @Test
    fun `a quoted wrapper as the toolchain check writes it also runs through sh`() {
        script("mvnw", executable = false)

        val launch = WrapperScriptLauncher.launch("'./mvnw' -q test-compile", projectDir.toFile(), isWindows = false)

        assertEquals("sh './mvnw' -q test-compile", launch.command)
    }

    @Test
    fun `on Windows the command is never changed`() {
        script("gradlew", executable = false)

        val launch = WrapperScriptLauncher.launch("./gradlew build -q", projectDir.toFile(), isWindows = true)

        assertEquals("./gradlew build -q", launch.command)
        assertNull(launch.note)
    }

    @Test
    fun `a missing wrapper or a command from PATH is left alone`() {
        assertEquals("./gradlew build -q", WrapperScriptLauncher.launch("./gradlew build -q", projectDir.toFile(), isWindows = false).command)
        assertEquals("npm test --silent", WrapperScriptLauncher.launch("npm test --silent", projectDir.toFile(), isWindows = false).command)
    }
}
