package pl.jclab.refio.core.services.attempts

import pl.jclab.refio.core.tools.DiffUtils
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

/**
 * Attempts run one after another in the project itself. Before the first one the project's files
 * are copied aside; after each attempt its changes are saved and the project is put back from that
 * copy. Build outputs and tool folders ([isSkipped]) are neither copied nor put back.
 */
class SequentialCopyIsolation(
    private val projectRoot: Path,
    /** Where each attempt's changed files are kept after the run, e.g. `.refio/attempts/<taskId>`. */
    private val savedDir: Path,
    private val maxCopyBytes: Long,
    private val tempParent: Path? = null,
) : AttemptIsolation {
    override val name = "sequential"
    override val parallel = false

    private var backup: Path? = null
    private var restoreFailed = false
    private val deletedByAttempt = mutableMapOf<Int, List<String>>()

    override fun prepare(count: Int): List<Path> {
        val files = projectFiles(projectRoot)
        val size = files.sumOf { Files.size(projectRoot.resolve(it)) }
        if (size > maxCopyBytes) {
            throw AttemptSetupException(
                "the project has ${size / MB} MB of files outside build directories, more than the ${maxCopyBytes / MB} MB " +
                    "sequential attempts copy (attempts.max_copy_mb)"
            )
        }
        val copy = tempParent?.let { Files.createTempDirectory(it, "refio-attempts-") } ?: Files.createTempDirectory("refio-attempts-")
        files.forEach { copyFile(projectRoot.resolve(it), copy.resolve(it)) }
        backup = copy
        return List(count) { projectRoot }
    }

    override fun collect(index: Int): AttemptChanges {
        val original = backup ?: throw IllegalStateException("prepare was not called")
        var restored = false
        try {
            val now = projectFiles(projectRoot).toSet()
            val before = projectFiles(original).toSet()
            val changed = now.filter { it !in before || !sameContent(projectRoot.resolve(it), original.resolve(it)) }.sorted()
            val deleted = before.filter { it !in now }.sorted()
            val keep = attemptDir(index)
            keep.toFile().deleteRecursively()
            val diff = StringBuilder()
            changed.forEach { path ->
                val file = projectRoot.resolve(path)
                copyFile(file, keep.resolve(FILES).resolve(path))
                diff.append(diffOf(path, original.resolve(path).takeIf { Files.exists(it) }, file))
            }
            deleted.forEach { path -> diff.append(diffOf(path, original.resolve(path), null)) }
            Files.createDirectories(keep)
            Files.write(keep.resolve(DELETED), deleted)
            deletedByAttempt[index] = deleted
            restore(original, changed, deleted, before)
            restored = true
            return AttemptChanges(diff.toString(), changed + deleted, keep)
        } finally {
            // The next attempt starts in this same project: it must not start on top of this one,
            // even when saving the attempt's change failed halfway.
            if (!restored) {
                try {
                    restoreAll(original)
                } catch (e: Exception) {
                    restoreFailed = true
                    throw AttemptRestoreException(
                        "the project could not be put back after attempt ${index + 1} (${e.message}); " +
                            "its files from before the attempts are kept in $original",
                        e,
                    )
                }
            }
        }
    }

    override fun apply(index: Int) {
        val keep = attemptDir(index)
        val files = keep.resolve(FILES)
        if (Files.isDirectory(files)) {
            projectFiles(files).forEach { copyFile(files.resolve(it), projectRoot.resolve(it)) }
        }
        deletedByAttempt[index].orEmpty().forEach { Files.deleteIfExists(projectRoot.resolve(it)) }
    }

    override fun cleanup() {
        // After a failed put-back this copy is the only clean state of the project: keep it.
        if (!restoreFailed) {
            backup?.let { dir -> runCatching { dir.toFile().deleteRecursively() } }
        }
        backup = null
    }

    /** Puts every file back from [original] and removes the ones it did not have, without knowing what changed. */
    private fun restoreAll(original: Path) {
        val before = projectFiles(original).toSet()
        projectFiles(projectRoot).filter { it !in before }.forEach { Files.deleteIfExists(projectRoot.resolve(it)) }
        before.forEach { path ->
            val target = projectRoot.resolve(path)
            if (!Files.exists(target) || !sameContent(target, original.resolve(path))) {
                copyFile(original.resolve(path), target)
            }
        }
    }

    /** Puts the project back as it was before the attempt. */
    private fun restore(original: Path, changed: List<String>, deleted: List<String>, before: Set<String>) {
        changed.forEach { path ->
            if (path in before) {
                copyFile(original.resolve(path), projectRoot.resolve(path))
            } else {
                Files.deleteIfExists(projectRoot.resolve(path))
            }
        }
        deleted.forEach { copyFile(original.resolve(it), projectRoot.resolve(it)) }
    }

    private fun attemptDir(index: Int): Path = savedDir.resolve("attempt-${index + 1}")

    private fun diffOf(path: String, before: Path?, after: Path?): String {
        val old = before?.let(::textOrNull)
        val new = after?.let(::textOrNull)
        if ((before != null && old == null) || (after != null && new == null)) {
            return "Binary file $path changed\n"
        }
        return DiffUtils.generateUnifiedDiff(old.orEmpty(), new.orEmpty(), path) + "\n"
    }

    private fun textOrNull(file: Path): String? {
        val bytes = Files.readAllBytes(file)
        if (bytes.any { it == 0.toByte() }) {
            return null
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun sameContent(a: Path, b: Path): Boolean =
        Files.exists(b) && Files.size(a) == Files.size(b) && Files.mismatch(a, b) == -1L

    private fun copyFile(from: Path, to: Path) {
        Files.createDirectories(to.parent)
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        private const val MB = 1024L * 1024L
        private const val FILES = "files"
        private const val DELETED = "deleted.txt"

        /** Version control, Refio's own folder, tool caches and installed packages: skipped wherever they are. */
        private val TOOL_DIRS = setOf(".git", ".refio", ".gradle", ".idea", "node_modules", ".venv", "venv", "__pycache__")

        /**
         * Build output folder names. Only a build's output is skipped: such a folder at the project
         * root or next to a build file; a source package that happens to be named `build` is project code.
         */
        private val OUTPUT_DIRS = setOf("build", "out", "target", "dist")

        /** Files whose folder is a module that writes its output into one of [OUTPUT_DIRS]. */
        private val BUILD_FILES = listOf(
            "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts", "pom.xml", "package.json",
            "Cargo.toml", "pyproject.toml", "setup.py", "build.xml", "build.sbt", "CMakeLists.txt", "Makefile",
        )

        /** Every folder name that may be left out; for paths of files git ignores, which are never sources. */
        val SKIPPED_DIRS = TOOL_DIRS + OUTPUT_DIRS

        /** Whether [dir] below [root] is a tool folder or a build output, see [TOOL_DIRS] and [OUTPUT_DIRS]. */
        internal fun isSkipped(root: Path, dir: Path): Boolean {
            val name = dir.fileName?.toString() ?: return false
            if (dir == root) {
                return false
            }
            if (name in TOOL_DIRS) {
                return true
            }
            if (name !in OUTPUT_DIRS) {
                return false
            }
            val parent = dir.parent ?: return false
            return parent == root || BUILD_FILES.any { Files.isRegularFile(parent.resolve(it)) }
        }

        /** Regular files under [root] outside tool folders and build outputs, as paths relative to [root] with `/`. */
        internal fun projectFiles(root: Path): List<String> {
            if (!Files.isDirectory(root)) {
                return emptyList()
            }
            val files = mutableListOf<String>()
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult =
                    if (isSkipped(root, dir)) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile) {
                        files += root.relativize(file).joinToString("/")
                    }
                    return FileVisitResult.CONTINUE
                }
            })
            return files
        }
    }
}
