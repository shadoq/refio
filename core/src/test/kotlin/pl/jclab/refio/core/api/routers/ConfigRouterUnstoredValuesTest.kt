package pl.jclab.refio.core.api.routers

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.UnstoredConfigValue
import pl.jclab.refio.core.config.HierarchicalConfigLoader
import pl.jclab.refio.core.db.Config
import pl.jclab.refio.core.db.ConfigScope
import pl.jclab.refio.core.db.repositories.ConfigRepository
import pl.jclab.refio.core.services.ConfigService
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * A settings screen that lists only database rows draws a flag with no row as unchecked, while the
 * engine reads it from ~/.refio/config.yaml or its built-in default. A user then sees RAG startup
 * indexing as off while the IDE runs it. The router must report what the engine will use.
 */
class ConfigRouterUnstoredValuesTest {

    private val yaml = mockk<HierarchicalConfigLoader>(relaxed = true)
    private val configService = mockk<ConfigService> { every { yamlLoader } returns yaml }
    private val repository = mockk<ConfigRepository>()
    private val router = ConfigRouter(configService, mockk(), repository)

    private fun storedRows(vararg rows: Pair<String, String>) {
        every { repository.findByScope(ConfigScope.APP, null) } returns rows.map { (k, v) ->
            mockk<Config> { every { key } returns k; every { value } returns v }
        }
    }

    @Test
    fun `a flag set only in the YAML file is reported with the YAML value`() {
        storedRows()
        every { yaml.getRagIndexOnStartup() } returns true

        val values = router.getUnstoredValues("rag")

        assertEquals(UnstoredConfigValue("true", fromYaml = true), values["index_on_startup"])
    }

    @Test
    fun `a flag set nowhere is reported with its built-in default`() {
        storedRows()
        every { yaml.getRagEnabled() } returns null

        val values = router.getUnstoredValues("rag")

        // rag.enabled defaults to true, so an empty config means RAG is on.
        assertEquals(UnstoredConfigValue("true", fromYaml = false), values["enabled"])
    }

    @Test
    fun `a key with a database row is left to the stored value`() {
        storedRows("rag.enabled" to "false")
        every { yaml.getRagEnabled() } returns true

        val values = router.getUnstoredValues("rag")

        assertFalse("enabled" in values)
    }
}
