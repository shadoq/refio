package pl.jclab.refio.core.services.turn

import java.io.File
import java.nio.file.Files

/**
 * Runs a project-local wrapper script (`./gradlew`, `./mvnw`) through `sh` when the file has lost
 * its exec bit, which is common in repositories cloned from Windows or unpacked from an archive.
 * Started directly, such a script fails with exit 126 ("permission denied") before the build even
 * begins, and the verification result then says nothing about the code.
 *
 * The user's file is never changed (no chmod). On Windows the command is returned as it is: the
 * shell there runs `gradlew.bat` / `mvnw.cmd` and has no exec bit to miss.
 */
object WrapperScriptLauncher {

    /** Shown in the log and in `run.json` when the fallback was used. */
    const val NOTE = "wrapper not executable, ran with sh"

    /** The command to run and, when it differs from the one asked for, why. */
    data class Launch(val command: String, val note: String? = null)

    /** First word of the command: `./name` or `'./name'` (as quoted by the toolchain check). */
    private val LEADING_SCRIPT = Regex("""^(['"]?)\./([A-Za-z0-9._-]+)\1(?=\s|$)""")

    private val IS_WINDOWS = System.getProperty("os.name").lowercase().contains("windows")

    fun launch(command: String, workingDir: File, isWindows: Boolean = IS_WINDOWS): Launch {
        if (isWindows) {
            return Launch(command)
        }
        val trimmed = command.trimStart()
        val match = LEADING_SCRIPT.find(trimmed) ?: return Launch(command)
        val script = File(workingDir, match.groupValues[2]).toPath()
        if (!Files.isRegularFile(script) || Files.isExecutable(script)) {
            return Launch(command)
        }
        return Launch("sh $trimmed", NOTE)
    }
}
