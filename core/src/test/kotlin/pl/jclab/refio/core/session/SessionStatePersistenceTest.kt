package pl.jclab.refio.core.session

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.api.models.ExecutionMode
import pl.jclab.refio.api.models.Session
import pl.jclab.refio.api.models.TaskMode
import pl.jclab.refio.api.models.TaskStatus
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.api.TaskResponse
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.config.HierarchicalConfigLoader
import pl.jclab.refio.core.db.ConfigScope
import pl.jclab.refio.core.db.repositories.ConfigRepository
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.testutil.TestDatabase
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Session autosave persists UI state (mode, model, execution mode) on every session
 * write. That is bookkeeping, not a settings change, so it must not consume the "an explicit
 * settings change supersedes the project file" rule - otherwise `<project>/.refio/config.yaml`
 * would silently lose these keys seconds after the IDE starts, `general.no_egress_enabled`
 * (a security switch) included.
 */
class SessionStatePersistenceTest {

    private lateinit var db: TestDatabase.SharedInMemoryDb
    private lateinit var projectRoot: Path
    private lateinit var isolatedUserHome: String
    private var originalUserHome: String? = null

    private val projectId = "session-state-project"

    @BeforeEach
    fun setup() {
        originalUserHome = System.getProperty("user.home")
        isolatedUserHome = Files.createTempDirectory("refio-session-state-home").toString()
        System.setProperty("user.home", isolatedUserHome)
        HierarchicalConfigLoader.clearInstances()

        db = TestDatabase.createSharedInMemory()
        projectRoot = Files.createTempDirectory("refio-session-state-root")
    }

    @AfterEach
    fun teardown() {
        db.keepAlive.close()
        originalUserHome?.let { System.setProperty("user.home", it) }
        HierarchicalConfigLoader.clearInstances()
        projectRoot.toFile().deleteRecursively()
        Path.of(isolatedUserHome).toFile().deleteRecursively()
    }

    private fun projectConfiguredService(yaml: String): ConfigService {
        val dir = projectRoot.resolve(".refio")
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("config.yaml"), yaml)

        val service = ConfigService(
            configRepository = ConfigRepository(),
            defaultProjectId = projectId,
            projectRoot = projectRoot,
        )
        service.initializeDefaults()
        service.materializeProjectConfig()
        return service
    }

    private fun lifecycleService(
        configService: ConfigService,
        scope: CoroutineScope,
        projectRouter: CoreApiRouter = mockk(relaxed = true),
        stateManager: SessionStateManager = SessionStateManager(),
    ): SessionLifecycleService {
        stateManager.setActiveSession(
            Session(
                id = "task-1",
                name = "Session",
                mode = TaskMode.AGENT,
                status = TaskStatus.NEW,
                createdAt = 0L,
                updatedAt = 0L,
                executionMode = ExecutionMode.INTERACTIVE,
            )
        )
        return SessionLifecycleService(
            projectRouter = projectRouter,
            configService = configService,
            stateManager = stateManager,
            modeSwitchMutex = Mutex(),
            projectId = projectId,
            normalizedProjectPath = projectRoot.toAbsolutePath().toString(),
            scope = scope,
        )
    }

    /** Session state is persisted off-thread; the assertions have to see the finished write. */
    private fun CoroutineScope.awaitPendingWork() {
        val pending = coroutineContext.job.children.toList()
        runBlocking { pending.forEach { it.join() } }
    }

    @Test
    fun `session autosave leaves the project-pinned no-egress value in force`() {
        val configService = projectConfiguredService("general:\n  noEgressEnabled: true\n")
        assertEquals(true, configService.getTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED))

        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        lifecycleService(configService, scope).saveCurrentSessionState()
        scope.awaitPendingWork()

        assertNotNull(
            ConfigRepository().get(ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key, ConfigScope.PROJECT, projectId = projectId),
            "autosaving session state must not drop the project row"
        )
        assertEquals(true, configService.getTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED))
    }

    @Test
    fun `session autosave leaves the project-pinned execution mode in force`() {
        val configService = projectConfiguredService("general:\n  executionMode: AUTO\n")
        assertEquals("AUTO", configService.get(ConfigKeys.GENERAL_EXECUTION_MODE.key))

        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        lifecycleService(configService, scope).saveCurrentSessionState()
        scope.awaitPendingWork()

        assertEquals("AUTO", configService.get(ConfigKeys.GENERAL_EXECUTION_MODE.key))
    }

    @Test
    fun `flipping the switch in the UI still supersedes the project file`() {
        val configService = projectConfiguredService("general:\n  noEgressEnabled: true\n")

        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        lifecycleService(configService, scope).setNoEgressEnabled(false)
        scope.awaitPendingWork()

        assertEquals(
            false,
            configService.getTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED),
            "an explicit user toggle must win over the project file until the file is edited again"
        )
    }

    // ---- opening or saving a session may turn the network block on, only the user turns it off ----

    private fun openSavedSession(configService: ConfigService, savedNoEgress: Boolean): SessionStateManager {
        val projectRouter = mockk<CoreApiRouter>(relaxed = true)
        every { projectRouter.taskRouter.getTask("session-old") } returns savedTask("session-old", savedNoEgress)
        val stateManager = SessionStateManager()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        runBlocking {
            lifecycleService(configService, scope, projectRouter, stateManager)
                .loadSession("session-old", mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))
        }
        scope.awaitPendingWork()
        assertEquals("session-old", stateManager.getActiveSession()?.id)
        return stateManager
    }

    private fun savedTask(id: String, noEgress: Boolean) = TaskResponse(
        id = id,
        name = "Yesterday's work",
        mode = TaskMode.AGENT.name,
        status = TaskStatus.SUCCESS.name,
        readOnly = false,
        pinned = false,
        executionMode = ExecutionMode.AUTO.name,
        uiState = """{"selectedModel":"auto","noEgressEnabled":$noEgress,"executionMode":"AUTO"}""",
        createdAt = 1L,
        updatedAt = 2L,
    )

    @Test
    fun `opening a session saved with the network blocked blocks the network`() {
        val configService = projectConfiguredService("")

        val state = openSavedSession(configService, savedNoEgress = true)

        assertEquals(true, configService.getTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED))
        assertEquals(true, state.getActiveSession()?.noEgressEnabled)
    }

    @Test
    fun `opening a session saved without the block keeps the block the user has on`() {
        val configService = projectConfiguredService("")
        configService.set(ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key, "true")

        val state = openSavedSession(configService, savedNoEgress = false)

        assertEquals(true, configService.getTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED))
        assertEquals(true, state.getNoEgressEnabled(), "the session must show the block that is in force")
        assertEquals(true, state.getActiveSession()?.noEgressEnabled)
    }

    @Test
    fun `saving a session keeps the block switched on in Settings`() {
        val configService = projectConfiguredService("")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val service = lifecycleService(configService, scope)
        // The Settings checkbox writes the config, the session in memory still says "off".
        configService.set(ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key, "true")

        service.saveCurrentSessionState()
        scope.awaitPendingWork()

        assertEquals(true, configService.getTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED))
    }

    @Test
    fun `a new session does not bring back a block the user has switched off`() {
        val configService = projectConfiguredService("")
        val projectRouter = mockk<CoreApiRouter>(relaxed = true)
        every { projectRouter.taskRouter.getLastSessionForProject(projectId) } returns savedTask("session-old", noEgress = true)
        every { projectRouter.taskRouter.createTask(any()) } returns savedTask("session-new", noEgress = false)
        val stateManager = SessionStateManager()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val service = lifecycleService(configService, scope, projectRouter, stateManager)
        stateManager.setActiveSession(null)

        runBlocking { service.createSession("Session", TaskMode.AGENT) }
        scope.awaitPendingWork()

        assertEquals(false, configService.getTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED))
        assertEquals(false, stateManager.getNoEgressEnabled())
    }
}
