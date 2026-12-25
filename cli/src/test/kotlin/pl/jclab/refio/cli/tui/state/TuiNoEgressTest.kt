package pl.jclab.refio.cli.tui.state

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.api.routers.ConfigRouter
import pl.jclab.refio.core.security.NetworkPolicy
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.session.SessionStateManager
import java.nio.file.Path
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The terminal UI promises that no request leaves the computer. The promise is kept by
 * [NetworkPolicy], so these tests ask it, not the status shown on the screen.
 */
class TuiNoEgressTest {

    private val configRouter = mockk<ConfigRouter>(relaxed = true)
    private val router = mockk<CoreApiRouter> { every { configRouter } returns this@TuiNoEgressTest.configRouter }

    private fun policy(overrides: TuiModelOverride) =
        NetworkPolicy(ConfigService(mockk(relaxed = true), runConfigOverrides = overrides.map))

    private fun session(overrides: TuiModelOverride) = TuiSessionViewModel(
        scope = TestScope(), getRouter = { router }, getTaskId = { null }, setTaskId = {},
        mode = MutableStateFlow("AGENT"), model = MutableStateFlow(null), projectPath = Path.of("."), projectId = "p",
        stateManager = SessionStateManager(), onNoEgressChosen = overrides::noEgressChosen,
    )

    @Test
    fun `the command line switch blocks the network`() {
        assertTrue(policy(TuiModelOverride(emptyMap(), null, noEgress = true)).isNoEgressEnabled())
        assertTrue(policy(TuiModelOverride(mapOf("general.no_egress_enabled" to "false"), null, noEgress = true)).isNoEgressEnabled())
    }

    @Test
    fun `the toggle blocks the network and lets it through again`() {
        val overrides = TuiModelOverride(emptyMap(), null)
        val session = session(overrides)

        session.toggleNoEgress()
        assertTrue(policy(overrides).isNoEgressEnabled())
        verify { configRouter.updateConfig("general", "app", null, mapOf("no_egress_enabled" to "true")) }

        session.toggleNoEgress()
        assertFalse(policy(overrides).isNoEgressEnabled())
        verify { configRouter.updateConfig("general", "app", null, mapOf("no_egress_enabled" to "false")) }
    }

    @Test
    fun `the toggle turns off a block set on the command line`() {
        val overrides = TuiModelOverride(emptyMap(), null, noEgress = true)
        val session = session(overrides).apply { setNoEgressEnabled(true) }

        session.toggleNoEgress()

        assertFalse(policy(overrides).isNoEgressEnabled())
    }
}
