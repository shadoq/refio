package pl.jclab.refio.core.llm.adapters

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The model list used to ask the Infergenic daemon at its default address on every refresh, also
 * on machines where Infergenic was never installed: up to 3 s and a connection error each time.
 * It asks only when Infergenic is in use.
 */
class InfergenicInUseTest {

    private val noEnv: (String) -> String? = { null }
    private val ollamaSlots = listOf("qwen3.5:9b", """{"modelId":"qwen3.5:9b","provider":"ollama"}""", null)

    @Test
    fun `not configured, no daemon address file and no infergenic model - the daemon is not asked`(@TempDir home: File) {
        assertFalse(InfergenicAdapter.isInUse(configured = null, modelSettings = ollamaSlots, env = noEnv, homeDir = home.path))
        assertFalse(InfergenicAdapter.isInUse(configured = "  ", modelSettings = emptyList(), env = noEnv, homeDir = home.path))
    }

    @Test
    fun `an explicitly configured endpoint is asked`(@TempDir home: File) {
        assertTrue(InfergenicAdapter.isInUse("http://127.0.0.1:9000", ollamaSlots, env = noEnv, homeDir = home.path))
        assertTrue(
            InfergenicAdapter.isInUse(null, ollamaSlots, env = { if (it == "INFERGENIC_ADDR") "127.0.0.1:9000" else null }, homeDir = home.path)
        )
    }

    @Test
    fun `a daemon that has run on this machine is asked`(@TempDir home: File, @TempDir root: File) {
        File(home, ".infergenic").mkdirs()
        File(home, ".infergenic/daemon.addr").writeText("127.0.0.1:8737\n")
        assertTrue(InfergenicAdapter.isInUse(null, ollamaSlots, env = noEnv, homeDir = home.path))

        File(root, "daemon.addr").writeText("127.0.0.1:8800")
        val otherHome = File(root, "empty-home").apply { mkdirs() }
        assertTrue(
            InfergenicAdapter.isInUse(null, ollamaSlots, env = { if (it == "INFERGENIC_ROOT") root.path else null }, homeDir = otherHome.path)
        )
    }

    @Test
    fun `a selected or slot infergenic model is asked even without an address`(@TempDir home: File) {
        assertTrue(InfergenicAdapter.isInUse(null, listOf("infergenic/qwen3:8b"), env = noEnv, homeDir = home.path))
        assertTrue(
            InfergenicAdapter.isInUse(null, listOf("""{"modelId":"qwen3:8b","provider":"infergenic"}"""), env = noEnv, homeDir = home.path)
        )
    }
}
