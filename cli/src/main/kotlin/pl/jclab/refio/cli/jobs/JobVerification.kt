package pl.jclab.refio.cli.jobs

import pl.jclab.refio.core.config.RefioHome
import pl.jclab.refio.core.security.*
import pl.jclab.refio.core.security.sandbox.ExecutionSandboxes
import pl.jclab.refio.core.services.turn.TurnVerifier
import java.nio.file.*
import java.util.concurrent.TimeUnit

/** Verification never falls back to running the project's scripts on the host. */
internal object JobVerification {
    fun check(root: Path, tree: Path, cancel: Path, trustOverride: Boolean?): String {
        val trust = ProjectTrustService(runOverride = trustOverride)
        if (!trust.resolve(root).isTrusted) return "Not run (untrusted)"
        val sandbox = ExecutionSandboxes.detect().backend ?: return "Not run (no sandbox)"
        if (sandbox.isolationLevel != IsolationLevel.OS_SANDBOX) return "Not run (no sandbox)"
        val copy = Files.createTempDirectory("refio-job-check-").toRealPath()
        try {
            var bytes = 0L
            Files.walk(tree).use { paths ->
                paths.forEach { path ->
                    val relative = tree.relativize(path)
                    if (path == tree || relative.startsWith(".git") || relative.startsWith(".refio")) return@forEach
                    require(!Files.isSymbolicLink(path))
                    val target = copy.resolve(relative)
                    if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(target)
                    else {
                        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                        bytes += Files.size(path)
                        require(bytes <= 128L * 1024 * 1024)
                        Files.copy(path, target, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS)
                    }
                }
            }
            return verifyCopy(root, copy, cancel, sandbox, trust)
        } finally {
            Files.walk(copy).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }

    private fun verifyCopy(root: Path, tree: Path, cancel: Path, sandbox: ExecutionSandbox, trust: ProjectTrustService): String {
        val command = TurnVerifier.autodetectCommand(tree.toFile()) ?: return "Not run (no command)"
        val policy = ExecutionPolicy.forModelCode(tree)
        val denied = policy.readDeniedPaths + listOf(root, RefioHome.resolve().toRealPath())
        // The default worktree is inside the private queue. Never unmask the whole queue to run a build.
        if (denied.any { tree.startsWith(it) }) return "Not run (private job storage)"
        val restricted = policy.copy(readDeniedPaths = denied, protectedPaths = policy.protectedPaths + listOf(tree.resolve(".git")))
        return sandbox.prepare(command.split(' '), restricted).use { prepared ->
            val confinement = prepared.confinement
            if (confinement == null || !confinement.networkBlocked || tree !in confinement.writableRoots)
                return "Not run (sandbox policy)"
            val builder = prepared.processBuilder
            ChildEnvironment().scrub(builder.environment())
            if (Files.exists(cancel) || !trust.resolve(root).isTrusted) return "Not run"
            val process = builder.redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start()
            process.outputStream.close()
            try {
                repeat(120) {
                    if (process.waitFor(1, TimeUnit.SECONDS)) return if (process.exitValue() == 0) "Passed" else "Failed"
                    if (Files.exists(cancel)) return "Cancelled"
                }
                "Timeout"
            } finally {
                if (process.isAlive) {
                    process.descendants().forEach { it.destroyForcibly() }
                    process.destroyForcibly()
                }
            }
        }
    }
}
