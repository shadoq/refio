package pl.jclab.refio.core.tools

import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeText

class PathSandboxTest {
    @TempDir
    lateinit var tempDir: Path

    private lateinit var sandbox: PathSandbox

    @BeforeEach
    fun setup() {
        sandbox = PathSandbox(tempDir)
    }

    @Test
    fun `should reject symlink pointing outside sandbox`() {
        Assumptions.assumeTrue(isSymlinkSupported(), "Symlinks not supported")

        val outsideDir = Files.createTempDirectory("outside")
        val outsideFile = Files.createTempFile(outsideDir, "outside", ".txt")
        val symlinkInSandbox = tempDir.resolve("malicious-link")

        try {
            Files.createSymbolicLink(symlinkInSandbox, outsideFile)

            assertThrows(SecurityException::class.java) {
                sandbox.validatePath(symlinkInSandbox)
            }
        } finally {
            symlinkInSandbox.deleteIfExists()
            outsideFile.deleteIfExists()
            outsideDir.deleteIfExists()
        }
    }

    @Test
    fun `should reject symlink pointing inside sandbox by default`() {
        Assumptions.assumeTrue(isSymlinkSupported(), "Symlinks not supported")

        val insideFile = tempDir.resolve("safe.txt").createFile()
        val symlinkInSandbox = tempDir.resolve("safe-link")

        try {
            Files.createSymbolicLink(symlinkInSandbox, insideFile)

            assertThrows(SecurityException::class.java) {
                sandbox.validatePath(symlinkInSandbox)
            }
        } finally {
            symlinkInSandbox.deleteIfExists()
            insideFile.deleteIfExists()
        }
    }

    @Test
    fun `should reject path containing symlink parent directory`() {
        Assumptions.assumeTrue(isSymlinkSupported(), "Symlinks not supported")

        val realDir = tempDir.resolve("real-dir").createDirectories()
        val nestedFile = realDir.resolve("file.txt").apply { writeText("ok") }
        val linkedParent = tempDir.resolve("linked-parent")

        try {
            Files.createSymbolicLink(linkedParent, realDir)

            assertThrows(SecurityException::class.java) {
                sandbox.validatePath(linkedParent.resolve("file.txt"))
            }
        } finally {
            linkedParent.deleteIfExists()
            nestedFile.deleteIfExists()
            realDir.deleteIfExists()
        }
    }

    @Test
    fun `should allow symlink when explicitly enabled`() {
        Assumptions.assumeTrue(isSymlinkSupported(), "Symlinks not supported")

        val permissiveSandbox = PathSandbox(tempDir) { true }
        val insideFile = tempDir.resolve("safe.txt").createFile()
        val symlinkInSandbox = tempDir.resolve("safe-link")

        try {
            Files.createSymbolicLink(symlinkInSandbox, insideFile)

            val result = permissiveSandbox.validatePath(symlinkInSandbox)

            // Result is resolved to real path (e.g. /private/var on macOS)
            assertTrue(result.startsWith(tempDir.toRealPath()))
        } finally {
            symlinkInSandbox.deleteIfExists()
            insideFile.deleteIfExists()
        }
    }

    @Test
    fun `should detect symlinks in path`() {
        Assumptions.assumeTrue(isSymlinkSupported(), "Symlinks not supported")

        val targetDir = tempDir.resolve("target-dir").createDirectories()
        val symlinkDir = tempDir.resolve("link-dir")

        try {
            Files.createSymbolicLink(symlinkDir, targetDir)
            val pathWithSymlink = symlinkDir.resolve("file.txt")

            assertTrue(sandbox.containsSymlinks(pathWithSymlink))
        } finally {
            symlinkDir.deleteIfExists()
            targetDir.deleteIfExists()
        }
    }

    @Test
    fun `should handle non-existent files gracefully`() {
        val nonExistentPath = tempDir.resolve("non-existent.txt")

        val result = sandbox.validatePath(nonExistentPath, followSymlinks = false)

        // Result is resolved via real path of existing parent
        assertEquals(tempDir.toRealPath().resolve("non-existent.txt"), result)
    }

    @Test
    fun `should reject path traversal attempts`() {
        val traversalPath = tempDir.resolve("..").resolve("..").resolve("outside.txt")

        assertThrows(SecurityException::class.java) {
            sandbox.validatePath(traversalPath)
        }
    }

    @Test
    fun `should allow nested directories`() {
        val nestedDir = tempDir.resolve("a/b/c").createDirectories()
        val nestedFile = nestedDir.resolve("file.txt").createFile()

        val result = sandbox.validatePath(nestedFile)

        // Result is resolved to real path (e.g. /private/var on macOS)
        assertTrue(result.startsWith(tempDir.toRealPath()))
    }

    @Test
    fun `a link whose target does not exist yet cannot create a file outside the project`(@TempDir outside: Path) {
        Assumptions.assumeTrue(isSymlinkSupported(), "Symlinks not supported")
        val target = outside.resolve("created-by-the-tool")
        val link = Files.createSymbolicLink(tempDir.resolve("notes.txt"), target)

        for (candidate in listOf(sandbox, PathSandbox(tempDir) { true })) {
            assertThrows(SecurityException::class.java) { candidate.validatePath(link) }
            assertThrows(SecurityException::class.java) { candidate.revalidateBeforeIO(link) }
            assertThrows(SecurityException::class.java) { candidate.requireWritable(link) }
        }
    }

    @Test
    fun `a parent folder linking to a missing place outside the project is refused`(@TempDir outside: Path) {
        Assumptions.assumeTrue(isSymlinkSupported(), "Symlinks not supported")
        val link = Files.createSymbolicLink(tempDir.resolve("docs"), outside.resolve("not-there-yet"))
        val file = link.resolve("new.txt")

        for (candidate in listOf(sandbox, PathSandbox(tempDir) { true })) {
            assertThrows(SecurityException::class.java) { candidate.validatePath(file) }
            assertThrows(SecurityException::class.java) { candidate.revalidateBeforeIO(file) }
            assertThrows(SecurityException::class.java) { candidate.requireWritable(file) }
        }
    }

    @Test
    fun `a missing target inside the project is still a link and refused by default`() {
        Assumptions.assumeTrue(isSymlinkSupported(), "Symlinks not supported")
        val link = Files.createSymbolicLink(tempDir.resolve("alias.txt"), tempDir.resolve("later.txt"))

        assertThrows(SecurityException::class.java) { sandbox.validatePath(link) }
        assertThrows(SecurityException::class.java) { sandbox.revalidateBeforeIO(link) }
    }

    @Test
    fun `links that form a loop are refused`() {
        Assumptions.assumeTrue(isSymlinkSupported(), "Symlinks not supported")
        val first = tempDir.resolve("first")
        val second = tempDir.resolve("second")
        Files.createSymbolicLink(first, second)
        Files.createSymbolicLink(second, first)

        assertThrows(SecurityException::class.java) { sandbox.validatePath(first) }
    }

    @Test
    fun `a new file in a new folder is still allowed`() {
        val file = tempDir.resolve("new-folder/new.txt")
        val expected = tempDir.toRealPath().resolve("new-folder/new.txt")

        assertEquals(expected, sandbox.validatePath(file))
        sandbox.revalidateBeforeIO(expected)
        sandbox.requireWritable(expected)
    }

    private fun isSymlinkSupported(): Boolean {
        val target = tempDir.resolve("symlink-target.txt")
        val link = tempDir.resolve("symlink-link")

        return try {
            Files.writeString(target, "x")
            Files.createSymbolicLink(link, target)
            true
        } catch (e: Exception) {
            false
        } finally {
            link.deleteIfExists()
            target.deleteIfExists()
        }
    }
}
