package pl.jclab.refio.cli.tui.screens

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.cli.tui.rendering.TuiRenderBuffer
import pl.jclab.refio.cli.tui.state.SettingsNotice
import pl.jclab.refio.cli.tui.state.TuiRagFile
import pl.jclab.refio.cli.tui.state.TuiScreen
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.cli.tui.state.TuiViewModel
import pl.jclab.refio.cli.tui.theme.ColorDepth
import pl.jclab.refio.cli.tui.theme.Glyphs
import pl.jclab.refio.cli.tui.theme.Theme
import pl.jclab.refio.core.services.ModelPreset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TuiSettingsScreenTest {

    private val theme = Theme(ColorDepth.NONE)
    private val viewModel = mockk<TuiViewModel>(relaxed = true).also {
        every { it.getConfigSection(any()) } returns emptyMap()
        every { it.getConfigSection("rag") } returns mapOf("enabled" to "false")
        TuiSettingsScreen.setViewModel(it)
    }

    @AfterEach
    fun detach() {
        TuiSettingsScreen.setViewModel(mockk(relaxed = true))
    }

    private fun text(state: TuiState, width: Int, height: Int = 40) =
        TuiSettingsScreen.renderToLines(state, width, height, theme, Glyphs.UNICODE).map(TuiRenderBuffer::stripAnsi)

    @Test
    fun `every tab fills the area exactly at every layout width`() {
        for (tab in 0..10) for (width in listOf(80, 140, 200)) {
            val lines = TuiSettingsScreen.renderToLines(TuiState(screen = TuiScreen.SETTINGS, settingsTab = tab), width, 30, theme, Glyphs.UNICODE)
            assertEquals(30, lines.size)
            lines.forEach { assertEquals(width, TuiRenderBuffer.visibleLength(it), "tab $tab at $width: '$it'") }
        }
    }

    @Test
    fun `a flag nobody set shows the default the engine uses, not an empty box`() {
        // rag.enabled defaults to on: an empty box here made users believe RAG was off while the IDE indexed.
        every { viewModel.getConfigSection("rag") } returns emptyMap()
        every { viewModel.getConfigDefaults("rag") } returns mapOf("enabled" to "true")

        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 4), 200)

        assertTrue(out.any { it.contains("[x] RAG enabled") }, out.joinToString("\n"))
    }

    @Test
    fun `reviewing agent edits can be switched in General and starts off`() {
        assertTrue(TuiSettingsScreen.fieldsFor(0).any { it.sectionKey == "general.review_changes" })
        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 0), 140)
        assertTrue(out.any { it.contains("[ ] Accept/reject agent edits") }, out.joinToString("\n"))
    }

    @Test
    fun `every model is a row the cursor reaches, and the filter narrows the rows`() {
        fun model(provider: String, id: String) = TuiSettingsScreen.CachedModelEntry(id, provider, id, 128_000, null, showInDropdown = false)
        TuiSettingsScreen.refreshModels((1..40).map { model("anthropic", "claude-$it") } + model("ollama", "qwen3.5:35b"))
        try {
            val rows = { TuiSettingsScreen.fieldsFor(2).filter { it.sectionKey.startsWith(TuiSettingsScreen.MODEL_ROW_PREFIX) } }
            // All 41 models, not the first 30 with "... and N more".
            assertEquals(41, rows().size)

            TuiSettingsScreen.modelFilter = "QWEN"
            assertEquals(listOf("modelrow.ollama/qwen3.5:35b"), rows().map { it.sectionKey })
        } finally {
            TuiSettingsScreen.modelFilter = ""
            TuiSettingsScreen.refreshModels(emptyList())
        }
    }

    @Test
    fun `the cursor stays on its setting when the model list above it grows or shrinks`() {
        fun model(id: String) = TuiSettingsScreen.CachedModelEntry(id, "ollama", id, 128_000, null, showInDropdown = false)
        fun keyAt(index: Int) = TuiSettingsScreen.fieldsFor(2)[index].sectionKey
        try {
            TuiSettingsScreen.refreshModels(listOf(model("a")))
            val planning = TuiSettingsScreen.fieldsFor(2).indexOfFirst { it.sectionKey == "default_model.plan" }

            val afterLoad = TuiSettingsScreen.fieldAfter(2, planning) { TuiSettingsScreen.refreshModels((1..40).map { model("m$it") }) }
            assertEquals("default_model.plan", keyAt(afterLoad))

            val lastModel = 39
            val afterFilter = TuiSettingsScreen.fieldAfter(2, lastModel) { TuiSettingsScreen.modelFilter = "m1" }
            assertTrue(keyAt(afterFilter).startsWith(TuiSettingsScreen.MODEL_ROW_PREFIX), "Enter would change ${keyAt(afterFilter)}")
        } finally {
            TuiSettingsScreen.modelFilter = ""
            TuiSettingsScreen.refreshModels(emptyList())
        }
    }

    private fun preset(name: String) = ModelPreset(
        name = name, defaultModel = "ollama/a", planModel = "ollama/a", codingModel = "ollama/a",
        weakModel = "ollama/a", strongModel = "ollama/a",
    )

    @Test
    fun `the models tab lists models, then presets, then the model selection`() {
        every { viewModel.getModelPresets() } returns listOf(preset("Cheap"), preset("Strong"))

        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 2), 80, 60)

        val order = listOf("─ MODELS", "─ PRESETS", "─ MODEL SELECTION").map { title -> out.indexOfFirst { it.contains(title) } }
        assertTrue(order.all { it >= 0 } && order == order.sorted(), "$order\n" + out.joinToString("\n"))
    }

    @Test
    fun `presets are one row with the picked name and an apply row, the list shows only when opened`() {
        every { viewModel.getModelPresets() } returns listOf(preset("Cheap"), preset("Strong"))
        fun presetKeys() = TuiSettingsScreen.fieldsFor(2).map { it.sectionKey }.filter { it.startsWith("modelpreset") }
        try {
            TuiSettingsScreen.presetIndex = 1
            assertEquals(listOf(TuiSettingsScreen.PRESET_FIELD, TuiSettingsScreen.PRESET_APPLY_FIELD), presetKeys())
            val closed = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 2), 80, 60)
            assertTrue(closed.any { it.contains("Strong") } && closed.none { it.contains("Cheap") }, closed.joinToString("\n"))
            assertFalse(closed.any { it.contains("ollama/a") }, "a preset has no description")

            TuiSettingsScreen.presetListOpen = true
            assertEquals(
                listOf(TuiSettingsScreen.PRESET_FIELD, "modelpreset.0", "modelpreset.1", TuiSettingsScreen.PRESET_APPLY_FIELD),
                presetKeys(),
            )
        } finally {
            TuiSettingsScreen.presetIndex = 0
            TuiSettingsScreen.presetListOpen = false
        }
    }

    @Test
    fun `each group is its own frame and the section list sits on the left`() {
        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 0), 140)
        assertTrue(out.first().startsWith("╭─ SETTINGS"), out.joinToString("\n"))
        assertTrue(out.any { it.contains("╭─ DISPLAY") } && out.any { it.contains("╭─ EXECUTION") }, out.joinToString("\n"))
        assertTrue(out.any { it.contains("[ ] Markdown rendering") })
    }

    @Test
    fun `a value left at its default says so without brackets`() {
        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 4), 200)
        assertTrue(out.any { it.contains("Similarity threshold") && it.contains("0.5  default") }, out.joinToString("\n"))
        assertFalse(out.any { it.contains("(default)") })
    }

    @Test
    fun `changes are never marked as modified because they are saved at once`() {
        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsNotice = SettingsNotice("saved 15:01", error = false)), 200)
        assertTrue(out.any { it.contains("saved 15:01") })
        assertFalse(out.any { it.contains("modified") })
    }

    @Test
    fun `index present with RAG off is called out above the settings`() {
        val files = (1..3).map { TuiRagFile("src/F$it.kt", 1, 1, 10) }
        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 4, ragIndexedFiles = files, ragEnabled = false), 200)
        assertTrue(out.any { it.contains("INDEX READY, RAG OFF") }, out.joinToString("\n"))
        assertTrue(out.any { it.contains("3 files are indexed, but RAG is disabled") })
        assertTrue(out.any { it.contains("src/F1.kt") })
    }

    @Test
    fun `unconfigured provider shows only the field that configures it`() {
        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 1), 200, 60)
        assertTrue(out.any { it.contains("○ LM STUDIO") }, out.joinToString("\n"))
        assertTrue(out.any { it.contains("Base URL") })
        assertFalse(out.any { it.contains("Raw request") }, "Custom OpenAI details stay hidden until its base URL is set")
    }

    @Test
    fun `narrow screen lists the sections on one line`() {
        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 7), 80)
        assertTrue(out.first().contains("8 Tools"), out.first())
    }

    @Test
    fun `out of range tab falls back to the first one`() {
        assertEquals(30, TuiSettingsScreen.renderToLines(TuiState(screen = TuiScreen.SETTINGS, settingsTab = 99), 120, 30, theme, Glyphs.UNICODE).size)
    }

    @Test
    fun `the theme tab lists every theme, opens on the saved one and previews the row under the cursor`() {
        every { viewModel.getConfigSection("ui") } returns mapOf("tui_theme" to "nord")
        val themeTab = 10
        val start = TuiSettingsScreen.firstField(themeTab)

        assertEquals("nord", TuiSettingsScreen.previewedTheme(TuiScreen.SETTINGS, themeTab, start), "opening the tab changes no colours")
        assertEquals("dracula", TuiSettingsScreen.previewedTheme(TuiScreen.SETTINGS, themeTab, start + 1))
        assertEquals(null, TuiSettingsScreen.previewedTheme(TuiScreen.MAIN, themeTab, start + 1), "outside the settings the saved theme applies")
        assertEquals(0, TuiSettingsScreen.firstField(0))

        val out = text(TuiState(screen = TuiScreen.SETTINGS, settingsTab = themeTab, settingsSelectedField = start), 200, 45)
        assertTrue(out.any { it.contains("* nord") }, out.joinToString("\n"))
        assertTrue(out.any { it.contains("github-light") })
        assertTrue(out.any { it.contains("Why not the background") })
    }
}
