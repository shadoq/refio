package pl.jclab.refio.core.security.sandbox

import pl.jclab.refio.core.security.ExecutionIntent
import pl.jclab.refio.core.security.ExecutionIsolationScope
import pl.jclab.refio.core.security.ExecutionPolicy
import pl.jclab.refio.core.tools.security.ShellCommandAnalyzer
import java.nio.file.Path

/**
 * Decides the [ExecutionPolicy] of a terminal command or background process the model started.
 *
 * With scope `model_code` every command gets [hostPolicy], exactly as before the sandbox could
 * confine commands. With `all_commands` a command gets [ExecutionPolicy.forProjectCommands], unless
 * it matches one of the user's excluded commands: those run on the host, still behind the usual
 * approval.
 *
 * An exclusion matches like an ALLOW command rule: the pattern has to match the whole command, case
 * ignored, and a command that chains, pipes, substitutes or redirects never matches, so
 * `gradle build; curl ...` cannot ride out of the sandbox on an exclusion written for `gradle`.
 *
 * Every value is read per call, so run-scope config overrides apply.
 *
 * @param excludedCommands regular expressions; one that does not compile is skipped.
 * @param networkAllowed false when no-egress is on.
 * @param extraWritableRoots absolute directories the user allowed besides the project.
 */
class CommandIsolationPolicy(
    private val projectRoot: Path,
    private val scope: () -> ExecutionIsolationScope,
    private val excludedCommands: () -> List<String> = { emptyList() },
    private val networkAllowed: () -> Boolean = { true },
    private val extraWritableRoots: () -> List<Path> = { emptyList() },
    private val home: Path = Path.of(System.getProperty("user.home")),
) {

    /** The policy for [command] started in [workingDirectory]. */
    fun forCommand(command: String, workingDirectory: Path): ExecutionPolicy {
        if (scope() != ExecutionIsolationScope.ALL_COMMANDS || isExcluded(command)) {
            return hostPolicy(workingDirectory)
        }
        return ExecutionPolicy.forProjectCommands(
            projectRoot = projectRoot,
            networkAllowed = networkAllowed(),
            home = home,
            extraWritableRoots = extraWritableRoots().filter { it.isAbsolute },
            workingDirectory = workingDirectory,
        )
    }

    /** True when [command] is one of the user's exclusions and so runs on the host. */
    fun isExcluded(command: String): Boolean {
        if (ShellCommandAnalyzer.hasControlOperators(command)) return false
        return excludedCommands().any { pattern ->
            val regex = runCatching { Regex(pattern.trim(), RegexOption.IGNORE_CASE) }.getOrNull()
            regex != null && regex.matches(command)
        }
    }

    companion object {
        /** The policy a terminal command has on the host: the user's toolchain, unconfined. */
        fun hostPolicy(workingDirectory: Path): ExecutionPolicy = ExecutionPolicy(
            intent = ExecutionIntent.PROJECT_TOOLCHAIN,
            workingDirectory = workingDirectory,
            writableRoots = listOf(workingDirectory),
            networkAllowed = true,
        )
    }
}
