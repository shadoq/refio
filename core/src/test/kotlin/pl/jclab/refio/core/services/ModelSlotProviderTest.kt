package pl.jclab.refio.core.services

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.llm.ModelConfig
import pl.jclab.refio.core.llm.getModelConfigFromCache
import pl.jclab.refio.core.llm.getProviderModelFromCache

/**
 * Infergenic serves the models of the Ollama store under their Ollama names, so one name can belong to
 * two providers. A slot must keep the provider the user picked, not silently stay as it was.
 */
class ModelSlotProviderTest {

    private val modelRegistry = "pl.jclab.refio.core.llm.ModelRegistryKt"
    private val config = mockk<ConfigService>(relaxed = true)
    private val slots = ModelSelectionService(config)

    private fun model(provider: String, id: String) = ModelConfig(id, id, provider, listOf("CHAT"), 65_536, 0.0, 0.0)

    @BeforeEach
    fun setUp() {
        mockkStatic(modelRegistry)
        every { getModelConfigFromCache("qwen3.5:9b") } returns model("ollama", "qwen3.5:9b")
        every { getProviderModelFromCache(any(), any()) } returns null
        every { getProviderModelFromCache("ollama", "qwen3.5:9b") } returns model("ollama", "qwen3.5:9b")
        every { getProviderModelFromCache("infergenic", "qwen3.5:9b") } returns model("infergenic", "qwen3.5:9b")
    }

    @AfterEach
    fun tearDown() = unmockkStatic(modelRegistry)

    private fun saved(times: Int, provider: String) = verify(exactly = times) {
        config.configRepository.set(any(), match { it.contains("\"$provider\"") }, any(), any(), any(), any())
    }

    @Test
    fun `a model two providers list is saved with the provider that was picked`() {
        slots.setDefaultModel(ModelOperation.PLAN, "qwen3.5:9b", "infergenic")
        saved(1, "infergenic")

        slots.setDefaultModelAllModes("qwen3.5:9b", "infergenic")
        saved(4, "infergenic")
    }

    @Test
    fun `a model is not saved with a provider that does not list it`() {
        slots.setDefaultModel(ModelOperation.PLAN, "qwen3.5:9b", "openai")

        saved(0, "openai")
    }
}
