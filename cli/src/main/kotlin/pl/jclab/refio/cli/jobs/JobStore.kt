package pl.jclab.refio.cli.jobs

import pl.jclab.refio.core.config.RefioHome
import pl.jclab.refio.core.security.ChildEnvironment
import pl.jclab.refio.core.tools.DiffUtils
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.StandardOpenOption.*
import java.nio.file.attribute.PosixFilePermissions
import java.util.Properties
import java.util.UUID
import java.util.concurrent.TimeUnit

internal enum class JobState { QUEUED, RUNNING, CANCELLED, FAILED, INTERRUPTED, READY, CONFLICT, APPLIED, DISCARDED }

internal class JobStore(project: Path) {
    val root = project.toRealPath()
    // The real path, since git and the file system report a job's worktree by it.
    private val home = RefioHome.resolve().toAbsolutePath().normalize().let { home ->
        require(!home.resolve("jobs/v1").startsWith(root)) { "Job storage must be outside the project" }
        Files.createDirectories(home).toRealPath()
    }
    val dir = home.resolve("jobs/v1").resolve(DiffUtils.sha256(root.toString()))

    init {
        require(!dir.startsWith(root)) { "Job storage must be outside the project" }
        var current = home
        for (part in home.relativize(dir)) {
            current = current.resolve(part)
            try {
                if (Files.getFileStore(current.parent).supportsFileAttributeView("posix")) {
                    Files.createDirectory(current, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
                } else Files.createDirectory(current)
            } catch (_: FileAlreadyExistsException) {
                require(Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS))
            }
        }
        require(!dir.toRealPath().startsWith(root))
    }

    fun file(id: String, extension: String): Path {
        require(UUID.fromString(id).toString() == id)
        return dir.resolve("$id.$extension").also { require(!Files.isSymbolicLink(it)) }
    }

    fun read(id: String): Properties = Properties().apply {
        Files.newInputStream(file(id, "job"), LinkOption.NOFOLLOW_LINKS).use { load(it) }
        require(getProperty("project") == root.toString() && getProperty("id") == id && getProperty("version") == "1")
        JobState.valueOf(getProperty("state"))
        require(getProperty("base").matches(Regex("[a-f0-9]{40}|[a-f0-9]{64}")))
    }

    fun list(): List<Properties> = Files.newDirectoryStream(dir, "*.job").use { stream ->
        stream.mapNotNull { runCatching { read(it.fileName.toString().removeSuffix(".job")) }.getOrNull() }
            .sortedBy { it.getProperty("created").toLong() }
    }

    fun save(job: Properties) {
        val dest = file(job.getProperty("id"), "job")
        val temp = Files.createTempFile(dir, "pending", ".tmp")
        try {
            Files.newOutputStream(temp).use { job.store(it, null) }
            Files.move(temp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp) }
    }

    fun <T> locked(name: String, block: () -> T): T =
        FileChannel.open(dir.resolve("$name.lock"), CREATE, WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
            val lease = if (name == "state") {
                var lock: java.nio.channels.FileLock? = null
                while (lock == null) {
                    try { lock = channel.lock() }
                    catch (_: java.nio.channels.OverlappingFileLockException) { Thread.sleep(25) }
                }
                lock
            } else channel.tryLock() ?: error("Queue busy ($name)")
            lease.use { block() }
        }

    fun enqueue(prompt: String): String {
        require(prompt.isNotBlank() && prompt.length <= 64000)
        require(Path.of(git(root, "rev-parse", "--show-toplevel").trimEnd()).toRealPath() == root)
        val base = git(root, "rev-parse", "--verify", "HEAD^{commit}").trim()
        val id = UUID.randomUUID().toString()
        save(Properties().apply {
            setProperty("id", id)
            setProperty("version", "1")
            setProperty("project", root.toString())
            setProperty("base", base)
            setProperty("prompt", prompt)
            setProperty("created", System.currentTimeMillis().toString())
            setProperty("state", JobState.QUEUED.name)
        })
        return id
    }

    fun git(cwd: Path, vararg args: String): String {
        val builder = ProcessBuilder("git", "-c", "core.hooksPath=/dev/null", "-c", "core.fsmonitor=false",
            "-c", "core.quotePath=false", "-c", "core.longpaths=true", "-c", "status.showUntrackedFiles=all",
            "-c", "diff.noprefix=false", "-c", "diff.mnemonicPrefix=false", *args).directory(cwd.toFile())
        ChildEnvironment().scrub(builder.environment())
        builder.environment().keys.removeIf { it.startsWith("GIT_", true) }
        builder.environment()["GIT_TERMINAL_PROMPT"] = "0"
        val output = Files.createTempFile(dir, "git", ".out")
        try {
            val process = builder.redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            process.outputStream.close()
            try {
                check(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0) { "Git operation failed: ${args.first()}" }
                require(Files.size(output) <= 8_000_000) { "Job output too large" }
                return Files.readString(output)
            } finally { if (process.isAlive) process.destroyForcibly() }
        } finally { Files.deleteIfExists(output) }
    }
}
