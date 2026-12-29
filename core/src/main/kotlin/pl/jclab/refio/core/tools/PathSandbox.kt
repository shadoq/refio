package pl.jclab.refio.core.tools

import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.logging.dualLogger
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.*

private val logger = dualLogger("PathSandbox")

/** More links than this in one path is taken for a loop. */
private const val MAX_LINK_HOPS = 40

/**
 * Where [path] really leads: every symbolic link is followed, also one whose target does not exist
 * yet (writing through such a link creates the target). The part that does not exist is kept as
 * written; existing paths get their real form (e.g. macOS /var -> /private/var).
 *
 * @throws SecurityException if the links form a loop
 */
internal fun resolveLinks(path: Path, hops: Int = 0): Path {
    if (path.exists()) {
        return try {
            path.toRealPath()
        } catch (_: Exception) {
            path
        }
    }
    val parent = path.parent ?: return path
    val realParent = resolveLinks(parent, hops)
    when (path.fileName.toString()) {
        "." -> return realParent
        ".." -> return realParent.parent ?: realParent
    }
    val entry = realParent.resolve(path.fileName)
    if (!Files.isSymbolicLink(entry)) return entry
    if (hops >= MAX_LINK_HOPS) throw SecurityException("Too many symbolic links: $path")
    return resolveLinks(realParent.resolve(Files.readSymbolicLink(entry)), hops + 1)
}

/**
 * Whether a file the project itself supplies (instructions, memory, skills, agents) may be read or
 * written: with every link followed it lies inside [projectRoot] and outside git's own folder. A
 * cloned repository can ship any of these as a link to a file of the user's machine.
 */
internal fun staysInProject(projectRoot: Path, path: Path): Boolean = try {
    val root = resolveLinks(projectRoot.toAbsolutePath())
    val real = resolveLinks(path.toAbsolutePath())
    real.startsWith(root) && root.relativize(real).none { it.toString().equals(".git", ignoreCase = true) }
} catch (e: SecurityException) {
    false
}

/**
 * Security sandbox for file operations
 * Restricts all file operations to project working directory
 */
class PathSandbox(
    private val projectRoot: Path,
    private val allowSymlinksProvider: () -> Boolean = { false }
) {
    private val normalizedRoot: Path

    init {
        require(projectRoot.isAbsolute) { "Project root must be an absolute path" }
        require(projectRoot.exists()) { "Project root must exist: $projectRoot" }
        require(projectRoot.isDirectory()) { "Project root must be a directory: $projectRoot" }
        // Use toRealPath() to resolve symlinks (e.g. macOS /var -> /private/var)
        // so that sandbox root matches paths resolved by validatePath's toRealPath() call.
        normalizedRoot = projectRoot.toRealPath()
        // debug, not info: a fresh PathSandbox is constructed per context build and per context
        // reference (resolver + each @file/@folder provider), so at INFO this line floods the log
        // dozens of times per message. The construction is the signal; keep it out of INFO noise.
        logger.debug { "PathSandbox initialized: projectRoot=$projectRoot, normalizedRoot=$normalizedRoot" }
    }

    /**
     * Validates that the path is within the sandbox
     * @throws SecurityException if path is outside sandbox
     */
    fun validatePath(path: Path, followSymlinks: Boolean = true): Path {
        val normalizedPath = path.normalize().toAbsolutePath()
        if (normalizedRoot in jobRoots) {
            // The caller may name the tree through a link above it (macOS /var -> /private/var).
            val writtenRoot = if (normalizedPath.startsWith(normalizedRoot)) normalizedRoot else projectRoot.normalize()
            require(normalizedPath.startsWith(writtenRoot))
            val parts = writtenRoot.relativize(normalizedPath)
            require(parts.none {
                val name = it.toString().trimEnd('.', ' ').lowercase()
                name in protectedNames || (java.io.File.separatorChar == '\\' && '~' in name) || name.startsWith(".env.") || ':' in name
            }) { "Protected background job path" }
            rejectSymlinks(normalizedPath)
        }
        val allowSymlinks = allowSymlinksProvider()

        // Resolve the links for consistent comparison on platforms where system paths contain
        // them (e.g. macOS /var -> /private/var)
        val comparablePath = resolveLinks(normalizedPath)

        if (!comparablePath.startsWith(normalizedRoot)) {
            throw SecurityException(
                "Path outside sandbox: $normalizedPath (sandbox: $normalizedRoot)"
            )
        }

        if (!allowSymlinks) {
            // Check symlinks on the original path (preserves symlink entries)
            rejectSymlinks(normalizedPath)
        }

        val realPath = resolveRealPathIfNeeded(comparablePath, followSymlinks)
        if (!realPath.startsWith(normalizedRoot)) {
            throw SecurityException(
                "Path outside sandbox (symlink): $normalizedPath (real: $realPath, sandbox: $normalizedRoot)"
            )
        }

        if (containsSymlinks(normalizedPath)) {
            logger.warn { "Symlink detected in path: $normalizedPath" }
        }

        logger.debug { "Path validated: $comparablePath" }
        return comparablePath
    }

    /**
     * Resolves a relative path within the sandbox
     */
    fun resolve(relativePath: String): Path {
        val resolved = projectRoot.resolve(relativePath)
        return validatePath(resolved)
    }

    /**
     * Re-validates that a previously validated path still resolves within the sandbox.
     * Use this immediately before file I/O (inside a file lock) to close the TOCTOU
     * window between initial validation and actual file operation.
     *
     * @throws SecurityException if the path's real location is now outside the sandbox
     */
    fun revalidateBeforeIO(path: Path) {
        val normalized = path.normalize().toAbsolutePath()
        if (!normalized.exists()) {
            // Even when the target file does not yet exist, its nearest existing parent directory
            // could have been swapped with a symlink pointing outside the sandbox.
            var ancestor = normalized.parent
            while (ancestor != null && !ancestor.exists()) {
                ancestor = ancestor.parent
            }
            if (ancestor == null) {
                throw SecurityException("Path has no existing ancestor within sandbox: $path")
            }
            if (!allowSymlinksProvider()) {
                rejectSymlinks(normalized)
            }
            // A link whose target does not exist yet is invisible to the ancestor check below.
            val destination = resolveLinks(normalized)
            if (!destination.startsWith(normalizedRoot)) {
                throw SecurityException(
                    "Path leads outside sandbox: $path (real: $destination, sandbox: $normalizedRoot)"
                )
            }
            val realAncestor = try {
                ancestor.toRealPath()
            } catch (e: Exception) {
                throw SecurityException("Cannot resolve parent directory for $path: ${e.message}")
            }
            if (!realAncestor.startsWith(normalizedRoot)) {
                throw SecurityException(
                    "Parent directory escaped sandbox between validation and I/O: " +
                        "$path (real ancestor: $realAncestor, sandbox: $normalizedRoot)"
                )
            }
            return
        }
        if (!allowSymlinksProvider()) {
            rejectSymlinks(normalized)
        }
        val realPath = try {
            normalized.toRealPath()
        } catch (_: Exception) {
            return // Can't resolve - will fail on the actual I/O anyway
        }
        if (!realPath.startsWith(normalizedRoot)) {
            throw SecurityException(
                "Path escaped sandbox between validation and I/O (possible symlink swap): " +
                    "$path (real: $realPath, sandbox: $normalizedRoot)"
            )
        }
    }

    /**
     * Refuses [path] as the target of a file tool's write when it lies in a `.git` folder of the
     * project or a submodule, or is a `.git` file: git runs the programs its settings name and the
     * hook scripts even on `git status`, which runs without asking. Reading stays allowed.
     *
     * @throws SecurityException if the path belongs to git
     */
    fun requireWritable(path: Path) {
        val real = resolveLinks(path.normalize().toAbsolutePath())
        if (!real.startsWith(normalizedRoot)) {
            throw SecurityException("Path outside sandbox: $path (real: $real, sandbox: $normalizedRoot)")
        }
        // File systems of Windows and macOS ignore case, and Windows drops trailing dots and spaces.
        if (normalizedRoot.relativize(real).any { it.toString().trimEnd('.', ' ').equals(".git", ignoreCase = true) }) {
            throw SecurityException("Files of git itself (.git) cannot be written by a tool: $path")
        }
    }

    /**
     * Checks if a path is within the sandbox (doesn't throw)
     */
    fun isPathAllowed(path: Path): Boolean {
        return try {
            validatePath(path)
            true
        } catch (e: SecurityException) {
            false
        }
    }

    /**
     * Check if path contains any symlinks.
     */
    fun containsSymlinks(path: Path): Boolean {
        var current: Path? = path.normalize().toAbsolutePath()
        while (current != null && current != current.root) {
            if (current.isSymbolicLink()) {
                return true
            }
            current = current.parent
        }
        return false
    }

    /**
     * Validate path and log symlink warning when detected.
     */
    fun validatePathWithWarning(path: Path, followSymlinks: Boolean = true): Path {
        return validatePath(path, followSymlinks)
    }

    private fun rejectSymlinks(originalPath: Path) {
        // isSymbolicLink looks at the link itself, so a link whose target does not exist counts too.
        if (Files.isSymbolicLink(originalPath)) {
            throw SecurityException("Symbolic links are not allowed for security reasons: $originalPath")
        }

        var current = originalPath.parent
        while (current != null) {
            val holder = current.parent
            // Only links that sit in the project count; system links above it are followed.
            if (holder != null && Files.isSymbolicLink(current) && resolveLinks(holder).startsWith(normalizedRoot)) {
                throw SecurityException("Path contains symbolic link in parent directory: $current")
            }
            if (resolveLinks(current) == normalizedRoot) break
            current = holder
        }
    }

    private fun resolveRealPathIfNeeded(path: Path, followSymlinks: Boolean): Path {
        if (!followSymlinks || !path.exists()) {
            return path
        }

        return try {
            path.toRealPath()
        } catch (e: Exception) {
            logger.warn { "Failed to resolve real path for $path: ${e.message}" }
            path
        }
    }

    /**
     * Returns the project root path (for logging and diagnostics).
     */
    fun getProjectRoot(): Path = projectRoot

    /**
     * Returns the normalized (real) root path used for sandbox comparisons.
     */
    fun getNormalizedRoot(): Path = normalizedRoot

    companion object {
        private val jobRoots = java.util.concurrent.ConcurrentHashMap.newKeySet<Path>()
        private val protectedNames = setOf(".git", ".refio", ".idea", ".env", "agents.md", "claude.md", ".gitmodules", ".gitattributes")

        internal fun backgroundTree(root: Path?) = root != null && jobRoots.isNotEmpty() && root.toRealPath() in jobRoots

        fun restrictBackgroundTree(root: Path): AutoCloseable {
            val real = root.toRealPath()
            check(jobRoots.add(real))
            return AutoCloseable { jobRoots.remove(real) }
        }

        fun withConfig(projectRoot: Path, configService: ConfigService): PathSandbox {
            return PathSandbox(projectRoot) {
                configService.getTyped(ConfigKeys.SECURITY_ALLOW_SYMLINKS)
            }
        }

        /**
         * Creates a sandbox for the current working directory
         */
        fun fromCurrentDirectory(): PathSandbox {
            val cwd = Paths.get("").toAbsolutePath()
            return PathSandbox(cwd)
        }
    }
}

/**
 * Exception thrown when file operations fail
 */
class FileOperationException(message: String, cause: Throwable? = null) : Exception(message, cause)
