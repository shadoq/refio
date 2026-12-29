package pl.jclab.refio.core.api.routers

import io.mockk.coEvery
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.llm.ModelConfig
import pl.jclab.refio.core.llm.getAllModels
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.ModelPreset
import kotlin.test.assertEquals

/**
 * Which models the pickers offer is shared by the IDE and the terminal. A model nobody has chosen to
 * show or hide follows one rule (local and cheaper tiers shown, flagship tiers hidden), so a model the
 * provider adds later is neither forced into the pickers nor silently lost from them.
 */
class ConfigRouterModelVisibilityTest {

    private val modelRegistry = "pl.jclab.refio.core.llm.ModelRegistryKt"
    private val configService = mockk<ConfigService>(relaxed = true)
    private val router = ConfigRouter(configService, mockk(), mockk())

    private fun model(provider: String, id: String, input: Double = 1.0, output: Double = 5.0) =
        ModelConfig(id, id, provider, listOf("CHAT"), 128_000, input, output)

    @BeforeEach
    fun setUp() {
        mockkStatic(modelRegistry)
        coEvery { getAllModels(any(), any()) } returns listOf(
            model("ollama", "qwen3.5:35b"),
            model("anthropic", "claude-sonnet-5", 2.0, 10.0),
            model("anthropic", "claude-opus-4-1", 15.0, 75.0),
            model("anthropic", "claude-haiku-4-5", 1.0, 5.0)
        )
    }

    @AfterEach
    fun tearDown() = unmockkStatic(modelRegistry)

    private fun shown() = runBlocking { router.getModelsWithVisibility(fetchIfMissing = false) }
        .associate { it.id to it.showInDropdown }

    @Test
    fun `a model added after the user chose visibility follows the default rule, not hidden wholesale`() {
        every { configService.getModelsVisibility() } returns mapOf("claude-haiku-4-5" to false)

        assertEquals(
            mapOf("qwen3.5:35b" to true, "claude-sonnet-5" to true, "claude-opus-4-1" to false, "claude-haiku-4-5" to false),
            shown()
        )
    }

    @Test
    fun `showing some models keeps the choices already made for the others`() {
        every { configService.getModelsVisibility() } returns mapOf("claude-haiku-4-5" to false, "claude-sonnet-5" to true)

        runBlocking { router.setModelsShown(listOf("claude-opus-4-1"), shown = true) }

        verify {
            configService.setModelsVisibility(
                mapOf("claude-haiku-4-5" to false, "claude-sonnet-5" to true, "claude-opus-4-1" to true)
            )
        }
    }

    @Test
    fun `applying a preset sets each slot and leaves a slot whose model is missing to inherit`() {
        every { configService.getModelsVisibility() } returns emptyMap()
        justRun { configService.setDefaultModel(any(), any(), any(), any(), any()) }
        val preset = ModelPreset(
            name = "Test",
            defaultModel = "ollama/qwen3.5:35b", planModel = "anthropic/claude-opus-4-1",
            codingModel = "ollama/qwen3.5:35b", weakModel = "ollama/not-installed:1b",
            strongModel = "anthropic/claude-opus-4-1"
        )

        val result = runBlocking { router.applyModelPreset(preset) }

        assertEquals(listOf("ollama/not-installed:1b"), result.missingModels)
        verify { configService.setDefaultModel(ModelOperation.DEFAULT, "qwen3.5:35b", "ollama", null, any()) }
        verify { configService.setDefaultModel(ModelOperation.PLAN, "claude-opus-4-1", "anthropic", null, any()) }
        verify {
            configService.setDefaultModel(
                ModelOperation.WEAK, ConfigService.INHERIT_MODEL_VALUE, ConfigService.INHERIT_MODEL_VALUE, null, any()
            )
        }
        // Which models the pickers offer is the user's own choice: a preset only fills the slots.
        verify(exactly = 0) { configService.setModelsVisibility(any()) }
        verify(exactly = 0) { configService.setModelVisibility(any(), any()) }
    }

    @Test
    fun `a preset whose default model is not available changes nothing`() {
        // "Anthropic Max" without an Anthropic key used to wipe a working setup down to inherit everywhere.
        every { configService.getModelsVisibility() } returns emptyMap()
        val preset = ModelPreset(
            name = "Cloud",
            defaultModel = "openai/gpt-6.2-sol", planModel = "ollama/qwen3.5:35b",
            codingModel = "openai/gpt-6.2-astra", weakModel = "openai/gpt-6-luna",
            strongModel = "openai/gpt-6.2-astra"
        )

        val result = runBlocking { router.applyModelPreset(preset) }

        assertEquals(false, result.applied)
        assertEquals(listOf("openai/gpt-6.2-sol", "openai/gpt-6.2-astra", "openai/gpt-6-luna"), result.missingModels)
        verify(exactly = 0) { configService.setDefaultModel(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { configService.setModelsVisibility(any()) }
    }
}
