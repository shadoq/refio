package pl.jclab.refio.core.services

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertTrue
import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.config.ConfigKey
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMResponse
import pl.jclab.refio.core.llm.LLMUsage

class ToolResultSummarizerTest {

    private val llmClient = mockk<LLMClient>()
    private val configService = mockk<ConfigService>()
    private val taskRepository = mockk<TaskRepository>()

    private val summarizer = ToolResultSummarizer(
        llmClient = llmClient,
        configService = configService,
        taskRepository = taskRepository
    )

    @Test
    fun `large command output keeps the cause in the middle without calling a model`() = kotlinx.coroutines.test.runTest {
        every { configService.getTyped(ConfigKeys.TOOL_SUMMARY_ENABLED) } returns true
        every { configService.getTyped(ConfigKeys.TOOL_SUMMARY_MIN_LENGTH) } returns 100
        every { configService.getTyped(ConfigKeys.TOOL_SUMMARY_PREVIEW_CHARS, "task-1") } returns 2048
        val output = "START\n" + "ok\n".repeat(3000) +
            "Caused by: java.lang.IllegalStateException: missing config\n" + "cleanup\n".repeat(1500) + "exit 1"
        val result = summarizer.summarizeToolResult("run_terminal_command", output, "task-1")
        assertTrue(result.wasSummarized)
        assertTrue(result.summary.contains("START"))
        assertTrue(result.summary.contains("Caused by: java.lang.IllegalStateException: missing config"))
        assertTrue(result.summary.contains("exit 1"))
        assertTrue(result.summary.length <= 2048)
        assertTrue(result.tokensIn == 0 && result.tokensOut == 0)
    }

    @Test
    fun `should use deterministic compression when llm summary is empty`() = kotlinx.coroutines.test.runTest {
        every { configService.getTyped(any<ConfigKey<Any>>(), any()) } answers { firstArg<ConfigKey<Any>>().default }
        every { configService.getTyped(ConfigKeys.TOOL_SUMMARY_ENABLED) } returns true
        every { configService.getTyped(ConfigKeys.TOOL_SUMMARY_MIN_LENGTH) } returns 10
        every { configService.getTyped(ConfigKeys.RECENT_WORK_SUMMARY_MAX_LENGTH) } returns 120
        every { configService.getModel(ModelOperation.WEAK, "task-1") } returns ("qwen3.5:35b" to "ollama")
        every { taskRepository.incrementMetrics(any(), any(), any(), any()) } returns null

        coEvery {
            llmClient.complete(
                provider = any(),
                model = any(),
                messages = any(),
                systemPrompt = any(),
                maxTokens = any(),
                temperature = any(),
                responseFormat = any(),
                thinking = any(),
                noEgressEnabled = any(),
                stream = any(),
                onChunk = any(),
                taskId = any(),
                subtaskId = any(),
                source = any(),
                kwargs = any()
            )
        } returns LLMResponse(
            content = "",
            usage = LLMUsage(inputTokens = 10, outputTokens = 5, totalTokens = 15),
            model = "qwen3.5:35b",
            provider = "ollama",
            cost = 0.0,
            finishReason = "stop"
        )

        // A directory listing is compressed locally. Exercise the model fallback with general text.
        val rawOutput = (1..300).joinToString("\n") { "Some results for item-$it" }
        val result = summarizer.summarizeToolResult("example_tool", rawOutput, "task-1")

        assertTrue(result.wasSummarized)
        assertTrue(result.summary.isNotBlank())
        assertTrue(result.summary.length <= rawOutput.length)
    }

    private fun deterministicSummaryConfig() {
        every { configService.getTyped(ConfigKeys.TOOL_SUMMARY_ENABLED) } returns true
        every { configService.getTyped(ConfigKeys.TOOL_SUMMARY_MIN_LENGTH) } returns 100
        every { configService.getTyped(ConfigKeys.TOOL_SUMMARY_PREVIEW_CHARS, "task-1") } returns 4096
    }

    @Test
    fun `large grep result keeps hits from every file and states the omitted count without a model call`() =
        kotlinx.coroutines.test.runTest {
            deterministicSummaryConfig()
            val output = (0 until 20).flatMap { file ->
                (1..30).map { line -> "src/File$file.kt:$line: val value$line = compute($line)" }
            }.joinToString("\n")

            // llmClient has no stubs: a model call would fail the test.
            val result = summarizer.summarizeToolResult("grep_search", output, "task-1")

            assertTrue(result.wasSummarized)
            assertTrue(result.summary.length <= 4096)
            (0 until 20).forEach { assertTrue(result.summary.contains("src/File$it.kt (30 hit(s))\n  1: ")) }
            val shown = result.summary.lines().count { it.matches(Regex("  \\d+: .*")) }
            assertTrue(shown in 20..100)
            assertTrue(result.summary.contains("[${600 - shown} of 600 hits omitted; 0 of 20 files not shown."))
        }

    @Test
    fun `grep result with more files than fit states how many files are not shown`() =
        kotlinx.coroutines.test.runTest {
            deterministicSummaryConfig()
            val output = (0 until 500).joinToString("\n") { "src/File$it.kt:1: val value = compute()" }

            val result = summarizer.summarizeToolResult("grep_search", output, "task-1")

            val shown = result.summary.lines().count { it.startsWith("src/File") }
            assertTrue(shown in 1..499)
            assertTrue(result.summary.contains("${500 - shown} of 500 files not shown"))
        }

    @Test
    fun `large rag result keeps every file and cuts long fragments without a model call`() =
        kotlinx.coroutines.test.runTest {
            deterministicSummaryConfig()
            val fragments = (1..8).joinToString("\n\n") { index ->
                "--- [$index] src/Doc$index.kt:10-50 (similarity=0.800, type=CODE) ---\n" +
                    (1..40).joinToString("\n") { "content line $it of fragment $index" }
            }

            val result = summarizer.summarizeToolResult("rag_search", "Found 8 fragment(s) for: x\n\n$fragments", "task-1")

            (1..8).forEach { assertTrue(result.summary.contains("src/Doc$it.kt (1 hit(s))")) }
            assertTrue(result.summary.contains("(+34 more lines)"))
            assertTrue(result.summary.length <= 4096)
        }

    @Test
    fun `small grep result is left as it is`() = kotlinx.coroutines.test.runTest {
        deterministicSummaryConfig()
        val output = "src/A.kt:1: class A\nsrc/B.kt:2: class B"

        val result = summarizer.summarizeToolResult("grep_search", output, "task-1")

        kotlin.test.assertEquals(output, result.summary)
        kotlin.test.assertFalse(result.wasSummarized)
    }
}
