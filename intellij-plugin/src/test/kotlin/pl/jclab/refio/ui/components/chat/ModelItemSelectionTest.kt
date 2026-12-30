package pl.jclab.refio.ui.components.chat

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * The dropdown must show the model Refio really uses. Two providers can serve a model under the
 * same name, so matching by name alone showed one provider while the other one got the requests.
 */
class ModelItemSelectionTest {

    private fun item(provider: String, modelId: String) =
        ModelItem(modelId, "$provider / $modelId", "$provider - $modelId", provider)

    private val items = listOf(
        item("auto", "auto"),
        item("infergenic", "qwen4:35b-a3b"),
        item("ollama", "qwen4:35b-a3b"),
        item("openrouter", "tencent/hy3"),
    )

    @Test
    fun `a model served by two providers is matched together with its provider`() {
        assertEquals(2, indexOfModel(items, "Ollama/qwen4:35b-a3b"))
        assertEquals(1, indexOfModel(items, "Infergenic/qwen4:35b-a3b"))
    }

    @Test
    fun `the same model name at another provider is not a match`() {
        assertEquals(-1, indexOfModel(items, "Lmstudio/qwen4:35b-a3b"))
    }

    @Test
    fun `a model name with a slash keeps its full name`() {
        assertEquals(3, indexOfModel(items, "Openrouter/tencent/hy3"))
    }

    @Test
    fun `auto and an empty choice show the Auto entry`() {
        assertEquals(0, indexOfModel(items, "auto"))
        assertEquals(0, indexOfModel(items, ""))
    }
}
