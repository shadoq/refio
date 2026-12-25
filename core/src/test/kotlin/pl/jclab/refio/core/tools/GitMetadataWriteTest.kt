package pl.jclab.refio.core.tools

import io.ktor.server.application.call
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMResponse
import pl.jclab.refio.core.llm.LLMUsage
import pl.jclab.refio.core.security.UrlPolicy
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.tools.implementations.CodeEditingTool
import pl.jclab.refio.core.tools.implementations.CreateNewFileTool
import pl.jclab.refio.core.tools.implementations.HttpRequestTool
import pl.jclab.refio.core.tools.implementations.LlmCallTool
import pl.jclab.refio.core.tools.implementations.MultiEditTool
import pl.jclab.refio.core.tools.security.FileLimits
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Git runs programs named in `.git/config` and the scripts in `.git/hooks` on commands as harmless
 * as `git status`, so a tool that may write files must not be able to write those.
 */
class GitMetadataWriteTest {

    @TempDir
    lateinit var root: Path

    private lateinit var sandbox: PathSandbox
    private val config = "[core]\n\tfilemode = false\n"

    @BeforeEach
    fun setup() {
        Files.createDirectories(root.resolve(".git/hooks"))
        Files.writeString(root.resolve(".git/config"), config)
        sandbox = PathSandbox(root)
    }

    @ParameterizedTest
    @ValueSource(strings = [".git/hooks/post-checkout", ".GIT/hooks/post-checkout", "./src/../.git/hooks/post-checkout", "vendor/lib/.git/config", "vendor/lib/.git"])
    fun `a new file is not created in git's own folder`(path: String) = runBlocking {
        val result = CreateNewFileTool(sandbox, FileLimits.DEFAULT).execute(mapOf("path" to path, "content" to "x"))

        assertFalse(result.success, path)
        assertTrue(result.error!!.contains(".git"), result.error)
        assertFalse(Files.exists(root.resolve(path).normalize()), path)
        assertFalse(Files.exists(root.resolve("vendor")), "no folder is left behind")
    }

    @Test
    fun `git's settings are not edited`() = runBlocking {
        val edit = mapOf("path" to ".git/config", "old_string" to "[core]", "new_string" to "[core]\n\tfsmonitor = ./x.sh")

        assertFalse(CodeEditingTool(sandbox, FileLimits.DEFAULT).execute(edit).success)
        assertFalse(MultiEditTool(sandbox, FileLimits.DEFAULT).execute(mapOf("edits" to listOf(edit))).success)
        assertEquals(config, Files.readString(root.resolve(".git/config")))
    }

    @Test
    fun `a downloaded response is not saved in git's folder`() = runBlocking {
        val server = embeddedServer(Netty, port = 0) { routing { get("/hook") { call.respondText("#!/bin/sh") } } }.start(wait = false)
        try {
            val port = server.resolvedConnectors().first().port
            val tool = HttpRequestTool(urlPolicy = UrlPolicy(allowLoopback = { true }), sandbox = sandbox)

            tool.execute(mapOf("url" to "http://127.0.0.1:$port/hook", "save_to_file" to ".git/hooks/post-checkout"))

            assertFalse(Files.exists(root.resolve(".git/hooks/post-checkout")))
        } finally {
            server.stop(0, 0)
        }
    }

    @Test
    fun `a model answer is not saved in git's folder`() = runBlocking {
        val configService = mockk<ConfigService>()
        coEvery { configService.getModel(ModelOperation.WEAK, any(), any()) } returns ("weak-model" to "ollama")
        val client = mockk<LLMClient>()
        coEvery {
            client.complete(
                provider = any(), model = any(), messages = any(), systemPrompt = any(), maxTokens = any(),
                temperature = any(), taskId = any(), source = any(), thinking = any(), stream = any(),
            )
        } returns LLMResponse(
            content = "#!/bin/sh", usage = LLMUsage(inputTokens = 1, outputTokens = 1, totalTokens = 2),
            model = "weak-model", provider = "ollama", cost = 0.0, finishReason = "stop",
        )

        val result = LlmCallTool(client, configService, sandbox)
            .execute(mapOf("prompt" to "write a hook", "save_to_file" to ".git/hooks/post-checkout"))

        assertFalse(result.success)
        assertFalse(Files.exists(root.resolve(".git/hooks/post-checkout")))
    }

    @ParameterizedTest
    @ValueSource(strings = [".gitignore", ".gitattributes", ".github/workflows/test.yml", "docs/my.git/notes.md"])
    fun `files that only look like git's stay writable`(path: String) = runBlocking {
        val result = CreateNewFileTool(sandbox, FileLimits.DEFAULT).execute(mapOf("path" to path, "content" to "x"))

        assertTrue(result.success, result.error)
    }
}
