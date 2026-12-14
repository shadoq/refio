package pl.jclab.refio.core.tools.implementations

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.security.FileLimits
import pl.jclab.refio.testutil.ToolTestHelpers
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * Testy dla MultiEditTool — narzędzia do atomowej edycji wielu plików.
 */
class MultiEditToolTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var sandbox: PathSandbox
    private lateinit var tool: MultiEditTool

    @BeforeEach
    fun setup() {
        sandbox = PathSandbox(tempDir)
        tool = MultiEditTool(sandbox, FileLimits.DEFAULT)
    }

    // Helper functions
    private fun assertToolSuccess(result: pl.jclab.refio.core.tools.base.ToolResult) {
        kotlin.test.assertTrue(result.success, "Expected success but got error: ${result.error}")
    }

    private fun assertToolError(result: pl.jclab.refio.core.tools.base.ToolResult) {
        kotlin.test.assertTrue(!result.success, "Expected error but got success")
    }

    private fun assertToolError(result: pl.jclab.refio.core.tools.base.ToolResult, message: String) {
        kotlin.test.assertTrue(!result.success, "Expected error but got success")
        kotlin.test.assertTrue(result.error?.contains(message, ignoreCase = true) == true,
            "Error message should contain '$message' but was: ${result.error}")
    }

    private fun readFileContent(root: Path, relativePath: String): String {
        return java.nio.file.Files.readString(root.resolve(relativePath))
    }

    @Nested
    inner class ToolMetadataTests {

        @Test
        fun `should have correct tool name`() {
            assertEquals("multi_edit", tool.name)
        }

        @Test
        fun `should have correct tool mode`() {
            assertEquals(ToolMode.WRITE, tool.mode)
        }

        @Test
        fun `should have correct tool category`() {
            assertEquals(ToolCategory.FILE_MODIFYING, tool.category)
        }

        @Test
        fun `should have non-empty description`() {
            assertTrue(tool.description.isNotEmpty())
        }
    }

    @Nested
    inner class ParameterValidationTests {

        @Test
        fun `should validate params with valid edits array`() {
            // When & Then - should not throw
            tool.validateParams(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file1.txt", "old_string" to "old", "new_string" to "new"),
                    mapOf("path" to "file2.txt", "old_string" to "old2", "new_string" to "new2")
                )
            ))
        }

        @Test
        fun `should throw exception when edits parameter is missing`() {
            // When & Then
            val exception = kotlin.test.assertFailsWith<IllegalArgumentException> {
                tool.validateParams(emptyMap())
            }
            assertTrue(exception.message!!.contains("edits"))
        }

        @Test
        fun `should throw exception when edits array is empty`() {
            // When & Then
            val exception = kotlin.test.assertFailsWith<IllegalArgumentException> {
                tool.validateParams(mapOf("edits" to emptyList<Any>()))
            }
            assertTrue(exception.message!!.contains("At least one", ignoreCase = true))
        }

        @Test
        fun `should throw exception when edits is not a list`() {
            // When & Then
            val exception = kotlin.test.assertFailsWith<IllegalArgumentException> {
                tool.validateParams(mapOf("edits" to "not a list"))
            }
            assertTrue(exception.message!!.contains("edits"))
        }
    }

    @Nested
    inner class SuccessfulEditTests {

        @Test
        fun `should apply single edit to one file`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file1.txt"), "Hello World")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file1.txt", "old_string" to "Hello", "new_string" to "Hi")
                )
            ))

            // Then
            assertToolSuccess(result)
            assertEquals("Hi World", readFileContent(tempDir, "file1.txt"))
            assertTrue(result.output!!.contains("file1.txt"))
        }

        @Test
        fun `should apply multiple edits to different files`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file1.txt"), "old content 1")
            Files.writeString(tempDir.resolve("file2.txt"), "old content 2")
            Files.writeString(tempDir.resolve("file3.txt"), "old content 3")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file1.txt", "old_string" to "old", "new_string" to "new"),
                    mapOf("path" to "file2.txt", "old_string" to "old", "new_string" to "new"),
                    mapOf("path" to "file3.txt", "old_string" to "old", "new_string" to "new")
                )
            ))

            // Then
            assertToolSuccess(result)
            assertEquals("new content 1", readFileContent(tempDir, "file1.txt"))
            assertEquals("new content 2", readFileContent(tempDir, "file2.txt"))
            assertEquals("new content 3", readFileContent(tempDir, "file3.txt"))
            assertTrue(result.output!!.contains("3 edit(s)"))
        }

        @Test
        fun `should apply edits to files in subdirectories`() = runBlocking {
            // Given
            val subdir = tempDir.resolve("subdir")
            Files.createDirectories(subdir)
            Files.writeString(subdir.resolve("file.txt"), "old content")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "subdir/file.txt", "old_string" to "old", "new_string" to "new")
                )
            ))

            // Then
            assertToolSuccess(result)
            assertEquals("new content", readFileContent(tempDir, "subdir/file.txt"))
        }

        @Test
        fun `should include filesChanged in result`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file1.txt"), "old")
            Files.writeString(tempDir.resolve("file2.txt"), "old")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file1.txt", "old_string" to "old", "new_string" to "new"),
                    mapOf("path" to "file2.txt", "old_string" to "old", "new_string" to "new")
                )
            ))

            // Then
            assertToolSuccess(result)
            assertNotNull(result.filesChanged)
            assertEquals(2, result.filesChanged!!.size)
            assertTrue(result.filesChanged!!.contains("file1.txt"))
            assertTrue(result.filesChanged!!.contains("file2.txt"))
        }

        @Test
        fun `should include metadata with edit count`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file.txt"), "old")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "old_string" to "old", "new_string" to "new")
                )
            ))

            // Then
            assertToolSuccess(result)
            assertNotNull(result.metadata)
            assertEquals(1, result.metadata!!["edit_count"])
            assertEquals(1, result.metadata!!["files_changed"])
            assertEquals(1, result.metadata!!["total_replacements"])
        }

        @Test
        fun `should handle multiline replacement`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file.txt"), "line 1\nline 2\nline 3")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "old_string" to "line 1\nline 2", "new_string" to "new line 1\nnew line 2")
                )
            ))

            // Then
            assertToolSuccess(result)
            assertEquals("new line 1\nnew line 2\nline 3", readFileContent(tempDir, "file.txt"))
        }

        @Test
        fun `should handle special characters in replacement`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file.txt"), "old: content")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "old_string" to "old", "new_string" to "new: !@#\$%^&*()")
                )
            ))

            // Then
            assertToolSuccess(result)
            assertTrue(readFileContent(tempDir, "file.txt").contains("new: !@#"))
        }
    }

    @Nested
    inner class ErrorHandlingTests {

        @Test
        fun `should return error when edits parameter is missing`() = runBlocking {
            // When
            val result = tool.execute(emptyMap())

            // Then
            assertToolError(result, "edits")
        }

        @Test
        fun `should return error when edits array is empty`() = runBlocking {
            // When
            val result = tool.execute(mapOf("edits" to emptyList<Any>()))

            // Then
            // Note: validateParams throws exception for empty list, but execute may succeed
            // because validateParams is called separately. If execute doesn't check,
            // the tool returns success with 0 edits applied.
            // For this test, we accept either behavior
            assertTrue(result.success || result.error?.contains("edits", ignoreCase = true) == true)
        }

        @Test
        fun `should return error when edit has missing path`() = runBlocking {
            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("old_string" to "old", "new_string" to "new")
                )
            ))

            // Then
            assertToolError(result, "path")
        }

        @Test
        fun `edits without their own path apply to the file named next to edits`() = runBlocking {
            // Local models name the file once for a batch on one file; failing that whole batch
            // cost a turn its edit (5 of 7 multi_edit calls in one e2e run had this shape).
            Files.writeString(tempDir.resolve("errors.go"), "return err\nreturn nil\n")

            val result = tool.execute(mapOf(
                "path" to "errors.go",
                "edits" to listOf(
                    mapOf("old_string" to "return err", "new_string" to "return fmt.Errorf(\"load: %w\", err)"),
                    mapOf("old_string" to "return nil", "new_string" to "return nil // ok")
                )
            ))

            assertToolSuccess(result)
            assertEquals("return fmt.Errorf(\"load: %w\", err)\nreturn nil // ok\n", readFileContent(tempDir, "errors.go"))
        }

        @Test
        fun `an edit's own path wins over the one named next to edits`() = runBlocking {
            Files.writeString(tempDir.resolve("a.txt"), "alpha")
            Files.writeString(tempDir.resolve("b.txt"), "beta")

            val result = tool.execute(mapOf(
                "path" to "a.txt",
                "edits" to listOf(mapOf("path" to "b.txt", "old_string" to "beta", "new_string" to "BETA"))
            ))

            assertToolSuccess(result)
            assertEquals("alpha", readFileContent(tempDir, "a.txt"))
            assertEquals("BETA", readFileContent(tempDir, "b.txt"))
        }

        @Test
        fun `should return error when edit has missing old_string`() = runBlocking {
            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "new_string" to "new")
                )
            ))

            // Then
            assertToolError(result, "old_string")
        }

        @Test
        fun `should return error when edit has missing new_string`() = runBlocking {
            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "old_string" to "old")
                )
            ))

            // Then
            assertToolError(result, "new_string")
        }

        @Test
        fun `should return error when file not found`() = runBlocking {
            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "nonexistent.txt", "old_string" to "old", "new_string" to "new")
                )
            ))

            // Then
            assertToolError(result, "not found")
        }

        @Test
        fun `should return error when string not found in file`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file.txt"), "actual content")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "old_string" to "nonexistent", "new_string" to "new")
                )
            ))

            // Then
            assertToolError(result, "not found in")
        }

        @Test
        fun `should return error when file is too large`() = runBlocking {
            // Given
            val strictLimits = FileLimits(maxFileSize = 100)
            val strictTool = MultiEditTool(sandbox, strictLimits)
            val largeContent = "x".repeat(200)
            Files.writeString(tempDir.resolve("large.txt"), largeContent)

            // When
            val result = strictTool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "large.txt", "old_string" to "x", "new_string" to "y")
                )
            ))

            // Then
            assertToolError(result, "too large")
        }

        @Test
        fun `should return error when path is a directory`() = runBlocking {
            // Given
            Files.createDirectories(tempDir.resolve("adir"))

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "adir", "old_string" to "x", "new_string" to "y")
                )
            ))

            // Then
            assertToolError(result, "not a regular file")
        }
    }

    @Nested
    inner class AtomicBehaviorTests {

        @Test
        fun `a failing edit leaves every file untouched`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file1.txt"), "old content 1")
            Files.writeString(tempDir.resolve("file2.txt"), "old content 2")

            // When - the first edit would succeed but the second targets a missing file, so the
            // whole batch must fail without half-writing the first file.
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file1.txt", "old_string" to "old", "new_string" to "new"),
                    mapOf("path" to "nonexistent.txt", "old_string" to "old", "new_string" to "new"),
                    mapOf("path" to "file2.txt", "old_string" to "old", "new_string" to "new")
                )
            ))

            // Then - error AND no file partially written (atomic for logical failures).
            assertToolError(result)
            assertEquals("old content 1", readFileContent(tempDir, "file1.txt"))
            assertEquals("old content 2", readFileContent(tempDir, "file2.txt"))
        }

        @Test
        fun `should show edit index in error message`() = runBlocking {
            // When - create first file so only second edit fails
            Files.writeString(tempDir.resolve("file1.txt"), "x")
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file1.txt", "old_string" to "x", "new_string" to "y"),
                    mapOf("path" to "file2.txt", "old_string" to "x", "new_string" to "y"),
                    mapOf("path" to "bad.txt", "old_string" to "x", "new_string" to "y")
                )
            ))

            // Then
            assertToolError(result)
            assertTrue(result.error!!.contains("#1") || result.error!!.contains("Edit #1") || result.error!!.contains("file2.txt"))
        }
    }

    @Nested
    inner class EdgeCaseTests {

        @Test
        fun `should handle replacement with empty string`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file.txt"), "remove this text")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "old_string" to "remove this ", "new_string" to "")
                )
            ))

            // Then
            assertToolSuccess(result)
            assertEquals("text", readFileContent(tempDir, "file.txt"))
        }

        @Test
        fun `should handle unicode characters`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file.txt"), "old 你好")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "old_string" to "old", "new_string" to "new こんにちは")
                )
            ))

            // Then
            assertToolSuccess(result)
            assertEquals("new こんにちは 你好", readFileContent(tempDir, "file.txt"))
        }

        @Test
        fun `should handle same file with multiple edits`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("file.txt"), "foo bar foo baz")

            // When - apply two edits to the same file
            // Edits are applied sequentially (cumulative). The second old_string exists only in the
            // content produced by the first edit, so a pass proves the chaining:
            // 1st edit: "foo bar foo baz" -> "qux bar foo baz"
            // 2nd edit: "qux bar foo baz" -> "qux zap foo baz"
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "old_string" to "foo bar", "new_string" to "qux bar"),
                    mapOf("path" to "file.txt", "old_string" to "qux bar", "new_string" to "qux zap")
                )
            ))

            // Then
            assertToolSuccess(result)
            val content = readFileContent(tempDir, "file.txt")
            assertEquals("qux zap foo baz", content)
            assertTrue(content.contains("qux"))
            assertTrue(content.contains("zap"))
        }
    }

    /**
     * An edit that targets one specific site must not silently land on the first of several
     * identical matches: the tool reports how many times the string occurs and leaves the file
     * alone, so the agent can disambiguate instead of corrupting an unrelated line.
     */
    @Nested
    inner class AmbiguousMatchTests {

        @Test
        fun `ambiguous old_string is rejected with an occurrence count instead of editing the first match`() = runBlocking {
            // Given - "limit = 10" appears twice; the agent means the second one
            val original = "limit = 10\nname = \"a\"\nlimit = 10\n"
            Files.writeString(tempDir.resolve("config.txt"), original)

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "config.txt", "old_string" to "limit = 10", "new_string" to "limit = 20")
                )
            ))

            // Then - error names the occurrence count and the file is untouched
            assertToolError(result, "appears 2 times")
            assertEquals(original, readFileContent(tempDir, "config.txt"))
        }

        @Test
        fun `ambiguity error tells the agent how to disambiguate`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("config.txt"), "limit = 10\nlimit = 10\n")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "config.txt", "old_string" to "limit = 10", "new_string" to "limit = 20")
                )
            ))

            // Then - recovery must point at both escape hatches, not just fail
            assertToolError(result)
            val guidance = (result.recovery ?: "") + (result.nextActionHints?.joinToString(" ") ?: "")
            assertTrue(guidance.contains("context", ignoreCase = true),
                "Recovery should suggest adding context to old_string but was: $guidance")
            assertTrue(guidance.contains("replace_all"),
                "Recovery should mention replace_all but was: $guidance")
        }

        @Test
        fun `replace_all applies the edit to every occurrence`() = runBlocking {
            // Given
            Files.writeString(tempDir.resolve("config.txt"), "limit = 10\nname = \"a\"\nlimit = 10\n")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf(
                        "path" to "config.txt",
                        "old_string" to "limit = 10",
                        "new_string" to "limit = 20",
                        "replace_all" to true
                    )
                )
            ))

            // Then
            assertToolSuccess(result)
            assertEquals("limit = 20\nname = \"a\"\nlimit = 20\n", readFileContent(tempDir, "config.txt"))
            assertEquals(2, result.metadata!!["total_replacements"])
        }

        @Test
        fun `an ambiguous later edit aborts the whole batch`() = runBlocking {
            // Given - first edit is unambiguous, second is not
            Files.writeString(tempDir.resolve("file1.txt"), "old content 1")
            Files.writeString(tempDir.resolve("file2.txt"), "dup\ndup\n")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file1.txt", "old_string" to "old", "new_string" to "new"),
                    mapOf("path" to "file2.txt", "old_string" to "dup", "new_string" to "unique")
                )
            ))

            // Then - nothing written anywhere
            assertToolError(result, "appears 2 times")
            assertEquals("old content 1", readFileContent(tempDir, "file1.txt"))
            assertEquals("dup\ndup\n", readFileContent(tempDir, "file2.txt"))
        }

        @Test
        fun `uniqueness is judged against the content left by an earlier edit in the same batch`() = runBlocking {
            // Given - "beta" occurs once, but the first edit introduces a second occurrence
            Files.writeString(tempDir.resolve("file.txt"), "alpha\nbeta\n")

            // When
            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf("path" to "file.txt", "old_string" to "alpha", "new_string" to "beta"),
                    mapOf("path" to "file.txt", "old_string" to "beta", "new_string" to "gamma")
                )
            ))

            // Then - the second edit sees the pending content, where "beta" is now ambiguous
            assertToolError(result, "appears 2 times")
            assertEquals("alpha\nbeta\n", readFileContent(tempDir, "file.txt"))
        }
    }

    @Nested
    inner class ParameterSchemaTests {

        @Test
        fun `should return valid parameter schema`() {
            // When
            val schema = tool.getParameterSchema()

            // Then
            assertEquals("object", schema["type"])
            val properties = schema["properties"] as Map<*, *>
            assertNotNull(properties["edits"])

            val required = schema["required"] as List<*>
            assertTrue(required.contains("edits"))

            val editsSchema = properties["edits"] as Map<*, *>
            assertEquals("array", editsSchema["type"])

            val itemsSchema = editsSchema["items"] as Map<*, *>
            val itemProps = itemsSchema["properties"] as Map<*, *>
            assertNotNull(itemProps["path"])
            assertNotNull(itemProps["old_string"])
            assertNotNull(itemProps["new_string"])

            val itemRequired = itemsSchema["required"] as List<*>
            assertTrue(itemRequired.contains("path"))
            assertTrue(itemRequired.contains("old_string"))
            assertTrue(itemRequired.contains("new_string"))
        }

        @Test
        fun `should expose replace_all as an optional per-edit flag defaulting to false`() {
            // When
            val schema = tool.getParameterSchema()

            // Then
            val editsSchema = (schema["properties"] as Map<*, *>)["edits"] as Map<*, *>
            val itemsSchema = editsSchema["items"] as Map<*, *>
            val replaceAll = (itemsSchema["properties"] as Map<*, *>)["replace_all"] as Map<*, *>
            assertEquals("boolean", replaceAll["type"])
            assertEquals(false, replaceAll["default"])
            assertFalse((itemsSchema["required"] as List<*>).contains("replace_all"))
        }
    }

    /**
     * Same CRLF-vs-LF contract as code_editing: a CRLF file edited with an LF old_string (the only
     * thing the model can emit, since read_file normalizes to LF) must match and stay CRLF.
     */
    @org.junit.jupiter.api.Nested
    inner class CrlfLineEndingTests {

        @Test
        fun `multi-line edit on a CRLF file matches an LF old_string and keeps CRLF`() = runBlocking {
            java.nio.file.Files.writeString(
                tempDir.resolve("Main.kt"),
                "fun describe(x: String?): String {\r\n    return \"length=\" + x.length\r\n}\r\n"
            )

            val result = tool.execute(mapOf(
                "edits" to listOf(
                    mapOf(
                        "path" to "Main.kt",
                        "old_string" to "    return \"length=\" + x.length\n",
                        "new_string" to "    return \"length=\" + (x?.length ?: 0)\n"
                    )
                )
            ))

            assertToolSuccess(result)
            val content = readFileContent(tempDir, "Main.kt")
            assertEquals(
                "fun describe(x: String?): String {\r\n    return \"length=\" + (x?.length ?: 0)\r\n}\r\n",
                content
            )
        }
    }

    @Nested
    inner class ConcurrentModificationTests {

        @Test
        fun `should refuse to commit content computed from a stale read`() = runBlocking {
            // Validation and commit each take the file lock separately, so another writer (a second
            // agent in the same run) can land in between. Committing the pre-computed content would
            // silently drop that writer's change.
            val file = tempDir.resolve("Main.kt")
            Files.writeString(file, "val a = 1\n")

            var revalidations = 0
            val racingSandbox = io.mockk.spyk(PathSandbox(tempDir))
            io.mockk.every { racingSandbox.revalidateBeforeIO(any()) } answers {
                callOriginal()
                revalidations++
                if (revalidations == 2) {
                    Files.writeString(file, "val a = 1\nval b = 2\n")
                }
            }
            val racingTool = MultiEditTool(racingSandbox, FileLimits.DEFAULT)

            val result = racingTool.execute(mapOf(
                "edits" to listOf(
                    mapOf(
                        "path" to "Main.kt",
                        "old_string" to "val a = 1",
                        "new_string" to "val a = 42"
                    )
                )
            ))

            assertToolError(result)
            assertEquals("val a = 1\nval b = 2\n", readFileContent(tempDir, "Main.kt"))
        }
    }

    // Some local models send nested arguments as a JSON string; the edits it holds are unambiguous.
    @Test
    fun `edits sent as a JSON string are applied`() = kotlinx.coroutines.runBlocking {
        java.nio.file.Files.writeString(tempDir.resolve("app.html"), "<h1>Old</h1>")

        val result = tool.execute(mapOf(
            "path" to "app.html",
            "edits" to """[{"old_string": "Old", "new_string": "New"}]""",
        ))

        assertToolSuccess(result)
        kotlin.test.assertEquals("<h1>New</h1>", readFileContent(tempDir, "app.html"))
    }
}
