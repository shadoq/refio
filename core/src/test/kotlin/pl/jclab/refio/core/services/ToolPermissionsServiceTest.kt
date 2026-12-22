package pl.jclab.refio.core.services

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.just
import io.mockk.Runs
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Nested
import pl.jclab.refio.core.db.Config
import pl.jclab.refio.core.db.ConfigScope
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.repositories.ConfigRepository
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolRegistry
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith

class ToolPermissionsServiceTest {

    private lateinit var configRepository: ConfigRepository
    private lateinit var service: ToolPermissionsService

    // Mock tools
    private val readFileTool = mockk<Tool> {
        every { name } returns "read_file"
        every { mode } returns ToolMode.READ_ONLY
    }

    private val codeEditingTool = mockk<Tool> {
        every { name } returns "code_editing"
        every { mode } returns ToolMode.WRITE
    }

    private val terminalTool = mockk<Tool> {
        every { name } returns "run_terminal_command"
        every { mode } returns ToolMode.WRITE
    }

    private val allTools = listOf(readFileTool, codeEditingTool, terminalTool)

    private lateinit var toolRegistry: ToolRegistry

    @BeforeEach
    fun setup() {
        configRepository = mockk()
        every { configRepository.getWithPrecedence(any(), any()) } returns null
        val byName = allTools.associateBy { it.name }
        toolRegistry = mockk {
            every { getAllTools() } returns allTools
            every { getTool(any()) } answers { byName[firstArg<String>()] }
        }
        service = ToolPermissionsService(configRepository, toolRegistry)
    }

    @Nested
    inner class GetPermissionsTests {

        @Test
        fun `should return default permissions when no config stored`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When
            val permissions = service.getPermissions()

            // Then
            assertTrue(permissions.containsKey("read_file"))
            assertTrue(permissions.containsKey("code_editing"))
            assertEquals(PermissionLevel.ON, permissions["read_file"]?.planMode)
            assertEquals(PermissionLevel.ON, permissions["read_file"]?.agentMode)
        }

        @Test
        fun `should merge stored permissions with defaults`() {
            // Given
            val storedJson = """{"tools":{"custom_tool":{"planMode":"ON","agentMode":"OFF"}}}"""
            every { configRepository.getWithPrecedence(any(), any()) } returns Config(
                key = "tools_permissions",
                value = storedJson,
                scope = ConfigScope.APP,
                projectId = null,
                taskId = null,
                description = null,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )

            // When
            val permissions = service.getPermissions()

            // Then
            // Should have both defaults and stored
            assertTrue(permissions.containsKey("read_file"))
            assertTrue(permissions.containsKey("custom_tool"))
            assertEquals(PermissionLevel.ON, permissions["custom_tool"]?.planMode)
            assertEquals(PermissionLevel.OFF, permissions["custom_tool"]?.agentMode)
        }
    }

    @Nested
    inner class GetPermissionTests {

        @Test
        fun `should return planMode for CHAT mode`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When
            val permission = service.getPermission("read_file", TaskMode.CHAT)

            // Then
            assertEquals(PermissionLevel.ON, permission)
        }

        @Test
        fun `should return planMode for PLAN mode`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When
            val permission = service.getPermission("read_file", TaskMode.PLAN)

            // Then
            assertEquals(PermissionLevel.ON, permission)
        }

        @Test
        fun `should return agentMode for AGENT mode`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When
            val permission = service.getPermission("code_editing", TaskMode.AGENT)

            // Then
            assertEquals(PermissionLevel.ON, permission)
        }

        @Test
        fun `should return OFF for terminal in PLAN and ASK in AGENT by default`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When/Then
            assertEquals(PermissionLevel.OFF, service.getPermission("run_terminal_command", TaskMode.PLAN))
            assertEquals(PermissionLevel.ASK, service.getPermission("run_terminal_command", TaskMode.AGENT))
        }

        @Test
        fun `should return OFF for unknown tool`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When
            val permission = service.getPermission("unknown_tool", TaskMode.AGENT)

            // Then
            assertEquals(PermissionLevel.OFF, permission)
        }

        @Test
        fun `run_process_background defaults to OFF in PLAN and ASK in AGENT`() {
            // run_process_background spawns arbitrary shell commands via ProcessManager,
            // exactly like run_terminal_command. As a plain WRITE tool its default would be
            // ON in AGENT, auto-running unreviewed commands and bypassing the approval gate
            // that the foreground terminal tool goes through. It must default to ASK.
            val bgTool = mockk<Tool> {
                every { name } returns "run_process_background"
                every { mode } returns ToolMode.WRITE
            }
            val registry = mockk<ToolRegistry> {
                every { getAllTools() } returns listOf(bgTool)
                every { getTool(any()) } answers {
                    if (firstArg<String>() == "run_process_background") bgTool else null
                }
            }
            every { configRepository.getWithPrecedence(any(), any()) } returns null
            val svc = ToolPermissionsService(configRepository, registry)

            assertEquals(PermissionLevel.OFF, svc.getPermission("run_process_background", TaskMode.PLAN))
            assertEquals(PermissionLevel.ASK, svc.getPermission("run_process_background", TaskMode.AGENT))
        }
    }

    @Nested
    inner class ReadOnlyModeTests {

        @Test
        fun `read-only mode switches every writing tool off in AGENT and leaves reading tools as they are`() {
            val readOnly = ToolPermissionsService(configRepository, toolRegistry, readOnlyMode = { true })

            assertEquals(PermissionLevel.OFF, readOnly.getPermission("code_editing", TaskMode.AGENT))
            assertEquals(PermissionLevel.OFF, readOnly.getPermission("run_terminal_command", TaskMode.AGENT))
            assertEquals(PermissionLevel.ON, readOnly.getPermission("read_file", TaskMode.AGENT))
            assertEquals(listOf("read_file"), readOnly.filterAvailableTools(allTools, TaskMode.AGENT).map { it.name })
        }

        @Test
        fun `without read-only mode writing tools keep their level`() {
            assertEquals(PermissionLevel.ON, service.getPermission("code_editing", TaskMode.AGENT))
        }
    }

    @Nested
    inner class FilterAvailableToolsTests {

        @Test
        fun `PLAN mode should only allow READ_ONLY tools`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When
            val result = service.filterAvailableTools(allTools, TaskMode.PLAN)

            // Then
            assertEquals(1, result.size)
            assertEquals("read_file", result.first().name)
            assertTrue(result.all { it.mode == ToolMode.READ_ONLY })
        }

        @Test
        fun `CHAT mode should only allow READ_ONLY tools`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When
            val result = service.filterAvailableTools(allTools, TaskMode.CHAT)

            // Then
            assertEquals(1, result.size)
            assertEquals("read_file", result.first().name)
        }

        @Test
        fun `AGENT mode should allow READ_ONLY and enabled WRITE tools`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When
            val result = service.filterAvailableTools(allTools, TaskMode.AGENT)

            // Then
            // read_file (READ_ONLY) + code_editing (WRITE with ON permission) + terminal (WRITE with ON permission)
            assertEquals(3, result.size)
            assertTrue(result.any { it.name == "read_file" })
            assertTrue(result.any { it.name == "code_editing" })
            assertTrue(result.any { it.name == "run_terminal_command" })
        }

        @Test
        fun `AGENT mode should allow terminal by default`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            // When
            val result = service.filterAvailableTools(allTools, TaskMode.AGENT)

            // Then
            assertTrue(result.any { it.name == "run_terminal_command" })
        }
    }

    @Nested
    inner class CapabilityGatingInvariantsTests {

        @Test
        fun `INVARIANT - WRITE tools must NEVER be available in PLAN mode`() {
            // Given - This is the critical security invariant
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            val writeTools = listOf(
                mockk<Tool> { every { name } returns "create_new_file"; every { mode } returns ToolMode.WRITE },
                mockk<Tool> { every { name } returns "code_editing"; every { mode } returns ToolMode.WRITE },
                mockk<Tool> { every { name } returns "advance_code_editing"; every { mode } returns ToolMode.WRITE },
                mockk<Tool> { every { name } returns "multi_edit"; every { mode } returns ToolMode.WRITE },
                mockk<Tool> { every { name } returns "run_terminal_command"; every { mode } returns ToolMode.WRITE },
            )

            // When
            val result = service.filterAvailableTools(writeTools, TaskMode.PLAN)

            // Then - MUST be empty regardless of permission settings
            assertTrue(
                result.isEmpty(),
                "SECURITY VIOLATION: WRITE tools should NEVER be available in PLAN mode!"
            )
        }

        @Test
        fun `INVARIANT - WRITE tools must NEVER be available in CHAT mode`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            val writeTools = listOf(
                mockk<Tool> { every { name } returns "code_editing"; every { mode } returns ToolMode.WRITE },
                mockk<Tool> { every { name } returns "create_new_file"; every { mode } returns ToolMode.WRITE },
            )

            // When
            val result = service.filterAvailableTools(writeTools, TaskMode.CHAT)

            // Then
            assertTrue(
                result.isEmpty(),
                "SECURITY VIOLATION: WRITE tools should NEVER be available in CHAT mode!"
            )
        }

        @Test
        fun `INVARIANT - READ_ONLY tools must always be available in all modes`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null

            val readOnlyTools = listOf(
                mockk<Tool> { every { name } returns "read_file"; every { mode } returns ToolMode.READ_ONLY },
                mockk<Tool> { every { name } returns "read_directory"; every { mode } returns ToolMode.READ_ONLY },
                mockk<Tool> { every { name } returns "file_search"; every { mode } returns ToolMode.READ_ONLY },
                mockk<Tool> { every { name } returns "grep_search"; every { mode } returns ToolMode.READ_ONLY },
                mockk<Tool> { every { name } returns "view_diff"; every { mode } returns ToolMode.READ_ONLY },
            )

            // Register all read-only tools in the registry so getPermission can resolve defaults
            val allKnownTools = allTools + readOnlyTools.filter { rt -> allTools.none { it.name == rt.name } }
            val byName = allKnownTools.associateBy { it.name }
            every { toolRegistry.getAllTools() } returns allKnownTools
            every { toolRegistry.getTool(any()) } answers { byName[firstArg<String>()] }

            // When/Then
            listOf(TaskMode.CHAT, TaskMode.PLAN, TaskMode.AGENT).forEach { mode ->
                val result = service.filterAvailableTools(readOnlyTools, mode)
                assertEquals(
                    readOnlyTools.size, result.size,
                    "All READ_ONLY tools should be available in $mode mode"
                )
            }
        }
    }

    @Nested
    inner class SetPermissionTests {

        private fun mockConfigResponse() = Config(
            key = "tools_permissions",
            value = "{}",
            scope = ConfigScope.APP,
            projectId = null,
            taskId = null,
            description = null,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        @Test
        fun `should save permission to config repository`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null
            every { configRepository.set(any(), any(), any(), any(), any(), any()) } returns mockConfigResponse()

            // When
            service.setPermission("test_tool", PermissionLevel.ON, PermissionLevel.OFF)

            // Then
            verify {
                configRepository.set(
                    key = any(),
                    value = match { it.contains("test_tool") },
                    scope = ConfigScope.APP,
                    projectId = any(),
                    taskId = null,
                    description = any()
                )
            }
        }

        @Test
        fun `should save with TASK scope when taskId provided`() {
            // Given
            every { configRepository.getWithPrecedence(any(), any()) } returns null
            every { configRepository.set(any(), any(), any(), any(), any(), any()) } returns mockConfigResponse()
            val taskId = "task-123"

            // When
            service.setPermission("test_tool", PermissionLevel.ON, PermissionLevel.OFF, taskId)

            // Then
            verify {
                configRepository.set(
                    key = any(),
                    value = any(),
                    scope = ConfigScope.TASK,
                    projectId = any(),
                    taskId = taskId,
                    description = any()
                )
            }
        }
    }

    @Nested
    inner class ResetToDefaultsTests {

        private fun mockConfigResponse() = Config(
            key = "tools_permissions",
            value = "{}",
            scope = ConfigScope.APP,
            projectId = null,
            taskId = null,
            description = null,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        @Test
        fun `should reset permissions to defaults`() {
            // Given
            every { configRepository.set(any(), any(), any(), any(), any(), any()) } returns mockConfigResponse()

            // When
            service.resetToDefaults()

            // Then
            verify {
                configRepository.set(
                    key = any(),
                    value = match {
                        it.contains("read_file") &&
                        it.contains("code_editing") &&
                        it.contains("run_terminal_command")
                    },
                    scope = ConfigScope.APP,
                    projectId = any(),
                    taskId = null,
                    description = any()
                )
            }
        }
    }

    @Nested
    inner class RenameSymbolDefaultTests {

        private val renameTool = mockk<Tool> {
            every { name } returns "rename_symbol"
            every { mode } returns ToolMode.WRITE
        }

        private fun serviceWithRenameTool(): ToolPermissionsService {
            val tools = allTools + renameTool
            val byName = tools.associateBy { it.name }
            val registry = mockk<ToolRegistry> {
                every { getAllTools() } returns tools
                every { getTool(any()) } answers { byName[firstArg<String>()] }
            }
            return ToolPermissionsService(configRepository, registry)
        }

        @Test
        fun `rename_symbol runs without asking in AGENT mode`() {
            // It briefly sat at ASK to contain the whole-project text rewrite, which turned out to
            // mean "always rejected" in headless: the auto-approve regex describes build commands,
            // and a rename's arguments are file and symbol names. The blast radius is capped inside
            // the tool now (confirm_wide_rename), so the permission stays where WRITE tools sit.
            assertEquals(
                PermissionLevel.ON,
                serviceWithRenameTool().getPermission("rename_symbol", TaskMode.AGENT)
            )
        }

        @Test
        fun `rename_symbol stays off in PLAN mode`() {
            // PLAN is read-only; a project-wide rewrite has no business running there.
            assertEquals(
                PermissionLevel.OFF,
                serviceWithRenameTool().getPermission("rename_symbol", TaskMode.PLAN)
            )
        }
    }

    @Nested
    inner class RunScopeOverrideTests {

        private fun stored(json: String) = Config(
            key = "tools.permissions",
            value = json,
            scope = ConfigScope.APP,
            projectId = null,
            taskId = null,
            description = null,
            createdAt = 0L,
            updatedAt = 0L
        )

        @Test
        fun `a --config override switches a tool off even when the user's stored config has it on`() {
            every { configRepository.getWithPrecedence(any(), any()) } returns
                stored("""{"tools":{"run_terminal_command":{"planMode":"ON","agentMode":"ON"}}}""")
            val overridden = ToolPermissionsService(
                configRepository, toolRegistry,
                runOverride = """{"run_terminal_command":{"planMode":"OFF","agentMode":"OFF"}}"""
            )

            assertEquals(PermissionLevel.OFF, overridden.getPermission("run_terminal_command", TaskMode.AGENT))
        }

        @Test
        fun `tools the override does not name keep their stored permission`() {
            every { configRepository.getWithPrecedence(any(), any()) } returns
                stored("""{"tools":{"code_editing":{"planMode":"OFF","agentMode":"ASK"}}}""")
            val overridden = ToolPermissionsService(
                configRepository, toolRegistry,
                runOverride = """{"tools":{"run_terminal_command":{"planMode":"OFF","agentMode":"OFF"}}}"""
            )

            assertEquals(PermissionLevel.ASK, overridden.getPermission("code_editing", TaskMode.AGENT))
            assertEquals(PermissionLevel.OFF, overridden.getPermission("run_terminal_command", TaskMode.AGENT))
        }

        @Test
        fun `changing one tool in Settings saves neither the run override nor the defaults`() {
            every { configRepository.getWithPrecedence(any(), any()) } returns
                stored("""{"tools":{"code_editing":{"planMode":"OFF","agentMode":"ASK"}}}""")
            val saved = slot<String>()
            every { configRepository.set(any(), capture(saved), any(), any(), any(), any()) } returns mockk(relaxed = true)
            val overridden = ToolPermissionsService(
                configRepository, toolRegistry,
                runOverride = """{"run_terminal_command":{"planMode":"ON","agentMode":"ON"}}"""
            )

            overridden.setPermission("read_file", PermissionLevel.ON, PermissionLevel.ASK)

            assertTrue(saved.captured.contains("code_editing"), saved.captured)
            assertTrue(saved.captured.contains("read_file"), saved.captured)
            assertFalse(saved.captured.contains("run_terminal_command"), "a one-run override must not become the saved setting: ${saved.captured}")
        }

        @Test
        fun `a malformed override fails loud instead of being ignored`() {
            assertFailsWith<IllegalArgumentException> {
                ToolPermissionsService(configRepository, toolRegistry, runOverride = """{"run_code":{"agentMode":"MAYBE"}}""")
            }
            assertFailsWith<IllegalArgumentException> {
                ToolPermissionsService(configRepository, toolRegistry, runOverride = "not json")
            }
        }
    }
}
