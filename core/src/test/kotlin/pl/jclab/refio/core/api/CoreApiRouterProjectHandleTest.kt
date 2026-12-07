package pl.jclab.refio.core.api

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.project.ProjectHandle
import pl.jclab.refio.core.project.StandaloneProjectHandle
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Tests for CoreApiRouter's projectHandle parameter support.
 * We verify construction with different parameter combinations.
 */
class CoreApiRouterProjectHandleTest {

    @Test
    fun `should construct with projectHandle`() {
        val handle = StandaloneProjectHandle(Path.of("/tmp/test-project"))
        val router = CoreApiRouter(projectHandle = handle)

        assertNotNull(router.projectHandle)
        assertEquals(handle.id, router.projectHandle?.id)
    }

    @Test
    fun `should construct with legacy platformProjectOverride null`() {
        // Traditional construction — backward compat
        val router = CoreApiRouter(
            projectRoot = Path.of("/tmp/test"),
            platformProjectOverride = null
        )

        assertFalse(router.hasIdeProject())
    }

    @Test
    fun `should construct with no parameters`() {
        val router = CoreApiRouter()
        assertFalse(router.hasIdeProject())
    }

    @Test
    fun `run config overrides reach the router config service`() {
        // docs/0063: overrides injected at construction must win over DB/default for this router's
        // ConfigService, without any DB access (the override short-circuits before the repository).
        val router = CoreApiRouter(
            runConfigOverrides = mapOf(ConfigKeys.MAX_CONSECUTIVE_TOOL_ERRORS.key to "80")
        )

        assertEquals(80, router.configService.getTyped(ConfigKeys.MAX_CONSECUTIVE_TOOL_ERRORS))
    }

    @Test
    fun `a router for an attempt's worktree asks for approvals in its parent's queue`() {
        // The TUI, the IDE and --auto-approve listen to the parent's queue; a queue of its own
        // would leave every approval request of the attempt unanswered until it times out.
        val worktree = java.nio.file.Files.createTempDirectory("refio-attempt")
        val parent = CoreApiRouter(projectRoot = Path.of("/tmp/project"))
        val sibling = parent.createProjectRouter(worktree, toolApprovalService = parent.toolApprovalService)

        assertTrue(sibling.toolApprovalService === parent.toolApprovalService)
        sibling.close()
        worktree.toFile().deleteRecursively()
    }

    @Test
    fun `projectHandle should be accessible`() {
        val handle = StandaloneProjectHandle(Path.of("/tmp/project"))
        val router = CoreApiRouter(
            projectRoot = Path.of("/tmp/project"),
            projectHandle = handle
        )

        assertEquals(Path.of("/tmp/project").toString(), router.projectHandle?.rootPath?.toString())
        assertEquals(handle.name, router.projectHandle?.name)
    }
}
