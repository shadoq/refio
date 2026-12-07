package pl.jclab.refio.cli.tui.state

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.config.ConfigKeys
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * `refio --model X` in the terminal UI must reach every model slot (subagents, file editing), not only the
 * turn; otherwise `@code-reviewer` runs on whatever model was picked in an earlier session. A model picked
 * later with Ctrl+O must then win over the command line, or the session could never leave X.
 */
class TuiModelOverrideTest {

    private val key = ConfigKeys.UI_SELECTED_MODEL.key

    @Test
    fun `the command line model becomes the model of every slot for this run`() {
        val overrides = TuiModelOverride(mapOf("agent.max_cost_usd" to "1"), "ollama/qwen4:latest")
        assertEquals("ollama/qwen4:latest", overrides.map[key])
        assertEquals("1", overrides.map["agent.max_cost_usd"])
    }

    @Test
    fun `a model picked in the session replaces the command line model`() {
        val overrides = TuiModelOverride(emptyMap(), "ollama/qwen4:latest")
        overrides.modelPicked("anthropic/claude-haiku-5-5")
        assertEquals("anthropic/claude-haiku-5-5", overrides.map[key])
    }

    @Test
    fun `without a command line model the configured selection is left alone`() {
        assertNull(TuiModelOverride(emptyMap(), null).map[key])
    }

    @Test
    fun `an explicit config override still wins over the model flag`() {
        val overrides = TuiModelOverride(mapOf(key to "ollama/qwen3.5:9b"), "ollama/qwen4:latest")
        assertEquals("ollama/qwen3.5:9b", overrides.map[key])
    }
}
