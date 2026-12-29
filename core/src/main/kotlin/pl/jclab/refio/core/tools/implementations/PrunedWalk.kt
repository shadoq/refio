package pl.jclab.refio.core.tools.implementations

import pl.jclab.refio.core.tools.security.FileLimits
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * Walks [root] depth-first, in the order of `Files.walk`, down to [maxDepth] and hands every entry
 * that is not walked into to [onEntry], which returns false to end the walk. An excluded directory is
 * never listed, so its size costs nothing and an unreadable one does not fail the search.
 */
internal fun walkPruned(root: Path, maxDepth: Int, limits: FileLimits, onEntry: (Path) -> Boolean) {
    fun isExcluded(path: Path) = path != root && limits.shouldExcludeDirectory(path.fileName.toString())

    Files.walkFileTree(
        root,
        emptySet(),
        maxDepth,
        object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult =
                if (isExcluded(dir)) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult =
                if (isExcluded(file) || onEntry(file)) FileVisitResult.CONTINUE else FileVisitResult.TERMINATE

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult =
                if (isExcluded(file)) FileVisitResult.CONTINUE else throw exc
        }
    )
}
