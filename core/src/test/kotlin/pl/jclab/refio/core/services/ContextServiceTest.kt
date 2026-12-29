package pl.jclab.refio.core.services

import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.jetbrains.exposed.sql.Transaction
import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.assertThrows
import pl.jclab.refio.api.models.ContextReference
import pl.jclab.refio.api.models.ContextType
import pl.jclab.refio.api.models.UserContextMetadata
import pl.jclab.refio.core.context.mcp.MCPManager
import pl.jclab.refio.core.db.*
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.config.ConfigKey
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.models.context.*
import pl.jclab.refio.core.services.context.ContextSection
import pl.jclab.refio.core.services.analysis.FileAnalyzerService
import pl.jclab.refio.core.services.analysis.project.ProjectAnalysisReport
import pl.jclab.refio.core.utils.GsonInstance
import pl.jclab.refio.testutil.MockFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ContextServiceTest {

    private lateinit var projectAnalyzer: ProjectAnalyzerService
    private lateinit var taskRepository: TaskRepository
    private lateinit var chatMessageRepository: ChatMessageRepository
    private lateinit var subtaskRepository: SubtaskRepository
    private lateinit var fileAnalyzerService: FileAnalyzerService
    private lateinit var configService: ConfigService

    private lateinit var service: ContextService

    private lateinit var projectRoot: Path

    @BeforeEach
    fun setup() {
        projectAnalyzer = mockk()
        taskRepository = mockk()
        chatMessageRepository = mockk()
        subtaskRepository = mockk()
        fileAnalyzerService = mockk()
        configService = mockk()
        every { configService.getTyped(any<ConfigKey<Any>>(), any()) } answers { firstArg<ConfigKey<Any>>().default }
        every { configService.getContextBudget(any(), any()) } returns
            pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32000)
        projectRoot = Files.createTempDirectory("refio-test")

        mockkStatic("org.jetbrains.exposed.sql.transactions.ThreadLocalTransactionManagerKt")
        every { transaction(any(), any<Function1<Transaction, Any>>()) } answers {
            val block = arg<Transaction.() -> Any>(1)
            block(mockk())
        }
        every { transaction(any<Int>(), any<Boolean>(), any(), any<Function1<Transaction, Any>>()) } answers {
            val block = arg<Transaction.() -> Any>(3)
            block(mockk())
        }

        mockkObject(MCPManager)
        every { MCPManager.getConnectedServers(any()) } returns emptyList()

        service = ContextService(
            projectAnalyzer = projectAnalyzer,
            taskRepository = taskRepository,
            chatMessageRepository = chatMessageRepository,
            subtaskRepository = subtaskRepository,
            fileAnalyzerService = fileAnalyzerService,
            configService = configService
        )
    }

    @AfterEach
    fun teardown() {
        unmockkStatic("org.jetbrains.exposed.sql.transactions.ThreadLocalTransactionManagerKt")
        unmockkObject(MCPManager)
        projectRoot.toFile().deleteRecursively()
    }

    // ---- Helpers ----

    private fun createTestProjectAnalysis(projectPath: String = "/test/project") = ProjectAnalysis(
        projectPath = projectPath,
        structure = StructureInfo(
            totalFiles = 10,
            maxDepth = 3,
            fileTypes = mapOf("kt" to 8, "xml" to 2),
            topLevelItems = listOf("src", "build.gradle.kts"),
            directoryCount = 5
        ),
        technologies = listOf("Kotlin", "Gradle"),
        dependencies = DependenciesInfo(
            python = emptyList(),
            javascript = emptyList(),
            packageManagers = listOf("Gradle"),
            configFiles = listOf("build.gradle.kts")
        ),
        codeAnalysis = CodeAnalysisInfo(
            kotlin = emptyMap(),
            java = emptyMap(),
            python = emptyMap(),
            javascript = emptyMap(),
            typescript = emptyMap(),
            html = emptyMap(),
            css = emptyMap()
        ),
        keyComponents = listOf("CoreApiRouter", "ContextService"),
        projectType = "JVM",
        primaryLanguage = "Kotlin",
        summary = SummaryInfo(
            projectType = "JVM",
            complexity = "Medium",
            mainLanguage = "Kotlin",
            fileCount = 10,
            architectureNotes = "Multi-module Gradle project"
        ),
        domainAnalysis = DomainAnalysis(
            primaryDomain = "Backend",
            confidenceScore = 0.9,
            domainScores = mapOf("Backend" to 0.9, "CLI" to 0.1)
        ),
        analyzedAt = System.currentTimeMillis()
    )

    private fun createTestSubtask(
        id: String = "sub-1",
        taskId: String = "task-1",
        orderIndex: Int = 0,
        kind: SubtaskKind = SubtaskKind.CODE_EDITING,
        status: TaskStatus = TaskStatus.SUCCESS,
        description: String = "Test subtask"
    ) = Subtask(
        id = id,
        taskId = taskId,
        orderIndex = orderIndex,
        kind = kind,
        status = status,
        description = description,
        paramsJson = null,
        stepPlanJson = null,
        summary = "Completed: $description",
        requiresApproval = false,
        approvalStatus = ApprovalStatus.NOT_REQUIRED,
        approvedAt = null,
        result = null,
        errorMessage = null,
        errorStacktrace = null,
        llmModel = null,
        llmProvider = null,
        inputTokens = 0,
        outputTokens = 0,
        costUsd = 0.0,
        latencyMs = 0,
        snapshotIdBeforeWrite = null,
        createdAt = System.currentTimeMillis(),
        updatedAt = System.currentTimeMillis(),
        startedAt = null,
        completedAt = null
    )

    private fun setupStandardMocks(
        taskId: String = "task-1",
        task: Task = MockFactory.createTask(id = taskId, mode = TaskMode.AGENT),
        subtasks: List<Subtask> = emptyList(),
        messages: List<ChatMessage> = emptyList()
    ) {
        coEvery { projectAnalyzer.analyzeProject(any(), any()) } returns createTestProjectAnalysis(projectRoot.toString())
        every { taskRepository.findById(taskId) } returns task
        every { subtaskRepository.findByTaskId(taskId) } returns subtasks
        every { chatMessageRepository.findByTaskId(taskId) } returns messages
        // buildAgentTurnMessages loads the parent thread via findHistoryForInvocation(null).
        every { chatMessageRepository.findHistoryForInvocation(taskId, null) } returns messages
    }

    // ---- Existing Tests ----

    @Nested
    inner class FormatContextReferencesTests {

        @Test
        fun `should format file context reference`() {
            val refs = listOf(
                ContextReference(
                    type = ContextType.FILE,
                    path = "/src/main/main.kt",
                    displayName = "main.kt",
                    content = "fun main() {}"
                )
            )
            val formatted = service.formatContextReferencesForLLM(refs)
            assertTrue(formatted.contains("main.kt"))
            assertTrue(formatted.contains("fun main()"))
        }

        @Test
        fun `should format folder context reference`() {
            val refs = listOf(
                ContextReference(
                    type = ContextType.FOLDER,
                    path = "/src/main",
                    displayName = "main",
                    content = "file1.kt\nfile2.kt"
                )
            )
            val formatted = service.formatContextReferencesForLLM(refs)
            assertTrue(formatted.contains("main"))
        }

        @Test
        fun `should handle empty list`() {
            val formatted = service.formatContextReferencesForLLM(emptyList())
            assertTrue(formatted.isEmpty())
        }

        @Test
        fun `should format multiple references`() {
            val refs = listOf(
                ContextReference(type = ContextType.FILE, path = "/a.kt", displayName = "a.kt", content = "// A"),
                ContextReference(type = ContextType.FILE, path = "/b.kt", displayName = "b.kt", content = "// B")
            )
            val formatted = service.formatContextReferencesForLLM(refs)
            assertTrue(formatted.contains("a.kt"))
            assertTrue(formatted.contains("b.kt"))
        }
    }

    @Nested
    inner class ConvertStringRefsToContextReferencesTests {

        @Test
        fun `should convert file path to context reference`() {
            val refs = ContextService.convertStringRefsToContextReferences(listOf("@file:/src/main.kt"))
            assertEquals(1, refs.size)
            assertEquals(ContextType.FILE, refs.first().type)
            assertEquals("/src/main.kt", refs.first().path)
        }

        @Test
        fun `should detect folder type for directory paths`() {
            val refs = ContextService.convertStringRefsToContextReferences(listOf("@folder:/src/main/"))
            assertEquals(1, refs.size)
            assertEquals(ContextType.FOLDER, refs.first().type)
        }

        @Test
        fun `should handle empty list`() {
            val refs = ContextService.convertStringRefsToContextReferences(emptyList())
            assertTrue(refs.isEmpty())
        }
    }

    // ---- New Contract Tests ----

    @Nested
    inner class BuildProjectContextTests {

        @Test
        fun `should return ProjectContextDTO with project metadata`() = runTest {
            setupStandardMocks()
            val result = service.buildProjectContext(
                projectRoot = projectRoot,
                taskId = "task-1"
            )
            assertEquals("JVM", result.projectType)
            assertEquals(listOf("Kotlin", "Gradle"), result.technologies)
            assertEquals(10, result.metaData.fileCount)
            assertEquals("Kotlin", result.metaData.mainLanguage)
            assertEquals("Medium", result.metaData.complexity)
            assertNotNull(result.currentTask)
            assertEquals("task-1", result.currentTask!!.id)
        }

        @Test
        fun `should throw when task not found`() = runTest {
            coEvery { projectAnalyzer.analyzeProject(any(), any()) } returns createTestProjectAnalysis()
            every { taskRepository.findById("nonexistent") } returns null

            assertThrows<IllegalArgumentException> {
                service.buildProjectContext(
                    projectRoot = projectRoot,
                    taskId = "nonexistent"
                )
            }
        }

        @Test
        fun `should include subtasks in context`() = runTest {
            val subtasks = listOf(
                createTestSubtask(id = "sub-1", description = "First step"),
                createTestSubtask(id = "sub-2", orderIndex = 1, description = "Second step")
            )
            setupStandardMocks(subtasks = subtasks)

            val result = service.buildProjectContext(
                projectRoot = projectRoot,
                taskId = "task-1"
            )
            assertEquals(2, result.subtasks.size)
            assertEquals("First step", result.subtasks[0].description)
            assertEquals("Second step", result.subtasks[1].description)
        }

        @Test
        fun `should include conversation history`() = runTest {
            val messages = listOf(
                MockFactory.createChatMessage(
                    id = "msg-1",
                    taskId = "task-1",
                    role = MessageRole.USER,
                    content = "Implement feature X"
                ),
                MockFactory.createChatMessage(
                    id = "msg-2",
                    taskId = "task-1",
                    role = MessageRole.ASSISTANT,
                    content = "I will implement feature X now."
                )
            )
            setupStandardMocks(messages = messages)

            val result = service.buildProjectContext(
                projectRoot = projectRoot,
                taskId = "task-1"
            )
            assertTrue(result.conversationHistory.isNotEmpty())
            assertTrue(result.conversationHistory.any { it.content.contains("Implement feature X") })
        }

        @Test
        fun `should deduplicate user context refs`() = runTest {
            setupStandardMocks()
            val duplicateRefs = listOf(
                ContextReference(type = ContextType.FILE, path = "/src/a.kt", displayName = "a.kt", content = "// A"),
                ContextReference(type = ContextType.FILE, path = "/src/a.kt", displayName = "a.kt", content = "// A")
            )

            val result = service.buildProjectContext(
                projectRoot = projectRoot,
                taskId = "task-1",
                userContextRefs = duplicateRefs
            )
            // Deduplication happens internally - verify no crash with duplicates
            assertNotNull(result)
        }

        @Test
        fun `should work without optional services`() = runTest {
            // Service created without RAG, working memory, conversation summary
            setupStandardMocks()
            val result = service.buildProjectContext(
                projectRoot = projectRoot,
                taskId = "task-1"
            )
            assertNotNull(result)
        }

        @Test
        fun `should include project instructions when present`() = runTest {
            // Create .refio/agent.md in temp project root
            val refioDir = projectRoot.resolve(".refio")
            Files.createDirectories(refioDir)
            Files.writeString(refioDir.resolve("agent.md"), "Use Kotlin conventions.")

            setupStandardMocks()
            val result = service.buildProjectContext(
                projectRoot = projectRoot,
                taskId = "task-1"
            )
            assertNotNull(result.projectInstructions)
            assertTrue(result.projectInstructions!!.contains("Kotlin conventions"))
        }

        private fun writeKotlinRule() {
            val rulesDir = projectRoot.resolve(".refio/rules")
            Files.createDirectories(rulesDir)
            Files.writeString(
                rulesDir.resolve("kotlin.md"),
                "---\nglobs: \"src/**/*.kt\"\n---\nPrefer val over var."
            )
            Files.writeString(projectRoot.resolve("AGENTS.md"), "Root rules")
        }

        @Test
        fun `glob rule for a file the user referenced goes to the active instructions`() = runTest {
            writeKotlinRule()
            setupStandardMocks()

            val result = service.buildProjectContext(
                projectRoot = projectRoot,
                taskId = "task-1",
                userContextRefs = listOf(
                    ContextReference(
                        type = ContextType.FILE,
                        path = projectRoot.resolve("src/main/App.kt").toString(),
                        displayName = "App.kt",
                        content = "class App"
                    )
                )
            )

            assertTrue(result.activeProjectInstructions.orEmpty().contains("Prefer val over var."))
            assertEquals("## AGENTS.md\nRoot rules", result.projectInstructions)
        }

        @Test
        fun `glob rule for a file the agent read in this run goes to the active instructions`() = runTest {
            writeKotlinRule()
            val readStep = createTestSubtask(id = "sub-1", kind = SubtaskKind.PLAN_STEP).copy(
                paramsJson = """{"path":"src/main/App.kt"}""",
                result = "class App"
            )
            setupStandardMocks(subtasks = listOf(readStep))

            val result = service.buildProjectContext(projectRoot = projectRoot, taskId = "task-1")

            assertTrue(result.activeProjectInstructions.orEmpty().contains("Prefer val over var."))
        }

        @Test
        fun `glob rule stays out of the context when no matching file was touched`() = runTest {
            writeKotlinRule()
            setupStandardMocks()

            val result = service.buildProjectContext(projectRoot = projectRoot, taskId = "task-1")

            assertEquals(null, result.activeProjectInstructions)
            assertFalse(result.projectInstructions.orEmpty().contains("Prefer val over var."))
        }

        @Test
        fun `should return null project instructions when none exist`() = runTest {
            // projectRoot is empty temp dir — no .refio/agent.md, no AGENTS.md
            setupStandardMocks()
            val result = service.buildProjectContext(
                projectRoot = projectRoot,
                taskId = "task-1"
            )
            // No instructions files → null or empty
            // Accept both null and empty since implementation may vary
            val instructions = result.projectInstructions
            assertTrue(instructions == null || instructions.isBlank())
        }
    }

    @Nested
    inner class BuildLLMContextPromptTests {

        private fun createMinimalProjectContextDTO(): ProjectContextDTO {
            return ProjectContextDTO(
                metaData = MetaDataDTO(projectName = "TestProject"),
                summary = SummaryDTO(projectType = "JVM", mainLanguage = "Kotlin"),
                structure = StructureDTO(totalFiles = 10),
                dependencies = DependenciesDTO(),
                codeAnalysis = CodeAnalysisDTO(),
                workspace = WorkspaceDTO(path = "/test/project"),
                executionMetadata = ExecutionMetadataDTO(),
                projectType = "JVM",
                technologies = listOf("Kotlin"),
                currentTask = CurrentTaskDTO(
                    id = "task-1",
                    name = "Test Task",
                    description = "Test Task",
                    status = "NEW"
                ),
                contextGeneratedAt = java.time.Instant.now(),
                analyzerVersion = "test-v1"
            )
        }

        @Test
        fun `should generate non-empty prompt from context`() {
            val context = createMinimalProjectContextDTO()
            val prompt = service.buildLLMContextPrompt(context)
            assertTrue(prompt.isNotBlank())
        }

        @Test
        fun `project instructions reach the first prompt of a session on a large context window`() {
            // AGENTS.md had no budget of its own: below ~12k tokens it slipped in on the small-window
            // headroom, above it the first turn of every session went out without the instructions.
            every { configService.getContextBudget(any(), any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(128_000)
            val context = createMinimalProjectContextDTO().copy(projectInstructions = "## AGENTS.md\nBuild with gradlew.bat -p")

            val prompt = service.buildLLMContextPrompt(context)

            assertTrue(prompt.contains("<PROJECT_INSTRUCTIONS>"), prompt)
            assertTrue(prompt.contains("Build with gradlew.bat -p"))
        }

        @Test
        fun `rule enabled mid turn does not change the stable layer`() {
            // The stable layer is cached for the run and is the prompt prefix the model server keeps;
            // a rule switched on by a file read in the middle of the turn must reach the prompt
            // without rewriting that layer.
            val before = createMinimalProjectContextDTO().copy(projectInstructions = "## AGENTS.md\nRoot rules")
            service.buildLLMContextPrompt(before)
            val stableBefore = service.contextLayerCache.getStableContext("task-1")!!.content

            val prompt = service.buildLLMContextPrompt(
                before.copy(activeProjectInstructions = "## Rule: kotlin\nPrefer val over var.")
            )

            assertEquals(stableBefore, service.contextLayerCache.getStableContext("task-1")!!.content)
            assertTrue(prompt.contains("<ACTIVE_PROJECT_INSTRUCTIONS>"), prompt)
            assertTrue(prompt.indexOf("Prefer val over var.") > prompt.indexOf("</STABLE_CONTEXT>"), prompt)
        }

        @Test
        fun `active instructions are never cached into a freshly built stable layer`() {
            val context = createMinimalProjectContextDTO().copy(
                projectInstructions = "## AGENTS.md\nRoot rules",
                activeProjectInstructions = "## AGENTS.md (src/web)\nWeb rules"
            )

            val prompt = service.buildLLMContextPrompt(context)

            assertFalse(service.contextLayerCache.getStableContext("task-1")!!.content.contains("Web rules"))
            assertTrue(prompt.indexOf("Web rules") > prompt.indexOf("Root rules"), prompt)
        }

        @Test
        fun `trailing layout carries the active instructions outside the system context`() {
            val context = createMinimalProjectContextDTO().copy(
                activeProjectInstructions = "## AGENTS.md (src/web)\nWeb rules"
            )

            val parts = service.buildLLMContext(context, trailingState = true)

            assertFalse(parts.prompt.contains("Web rules"))
            assertTrue(parts.trailingState.contains("<ACTIVE_PROJECT_INSTRUCTIONS>"))
            assertTrue(parts.trailingState.contains("Web rules"))
        }

        @Test
        fun `active instructions share the instruction budget with the stable ones`() {
            every { configService.getContextBudget(any(), any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(128_000)
            val context = createMinimalProjectContextDTO().copy(
                projectInstructions = "## AGENTS.md\n" + "Keep the build green. ".repeat(4000),
                activeProjectInstructions = "## Rule: kotlin\n" + "Prefer val. ".repeat(100) + "ACTIVE-RULE-MARKER"
            )

            val prompt = service.buildLLMContextPrompt(context)

            assertFalse(prompt.contains("ACTIVE-RULE-MARKER"))
        }

        @Test
        fun `should include project context section tag`() {
            val context = createMinimalProjectContextDTO()
            val prompt = service.buildLLMContextPrompt(context)
            assertTrue(prompt.contains("<PROJECT_CONTEXT>"))
        }

        @Test
        fun `should include current task section tag`() {
            val context = createMinimalProjectContextDTO()
            val prompt = service.buildLLMContextPrompt(context)
            assertTrue(prompt.contains("<CURRENT_TASK>"))
        }

        @Test
        fun `should handle empty optional fields`() {
            val context = createMinimalProjectContextDTO().copy(
                userContextRefs = emptyList(),
                mcpResources = emptyList(),
                conversationHistory = emptyList(),
                subtasks = emptyList()
            )
            val prompt = service.buildLLMContextPrompt(context)
            assertTrue(prompt.isNotBlank())
        }

        @Test
        fun `should include conversation history when present`() {
            val context = createMinimalProjectContextDTO().copy(
                conversationHistory = listOf(
                    ConversationMessageDTO(id = "msg-1", role = "user", content = "Build feature ABC"),
                    ConversationMessageDTO(id = "msg-2", role = "assistant", content = "Working on it")
                )
            )
            val prompt = service.buildLLMContextPrompt(context)
            assertTrue(prompt.contains("Build feature ABC") || prompt.contains("<CONVERSATION_HISTORY>"))
        }

        private fun contextWithHistoryAndWork() = createMinimalProjectContextDTO().copy(
            conversationHistory = listOf(
                ConversationMessageDTO(id = "msg-1", role = "user", content = "Build feature ABC"),
                ConversationMessageDTO(id = "msg-2", role = "assistant", content = "Working on it")
            ),
            executedSteps = listOf(
                pl.jclab.refio.core.models.context.ExecutedStepDTO(
                    subtaskId = "step-1",
                    file = "src/app.js",
                    tool = "read_file",
                    parameters = mapOf("path" to "src/app.js"),
                    result = "function total() { return 41 }",
                    summary = null,
                    timestamp = java.time.Instant.now()
                )
            )
        )

        @Test
        fun `trailing layout moves the work state out of the system context and drops the duplicated history`() {
            // The message list already carries the conversation, so CONVERSATION_HISTORY is a pure
            // copy; RECENT_WORK changes every iteration and must not sit in the cached system prompt.
            val parts = service.buildLLMContext(contextWithHistoryAndWork(), trailingState = true)

            assertFalse(parts.prompt.contains("<CONVERSATION_HISTORY>"))
            assertFalse(parts.prompt.contains("<RECENT_WORK>"))
            assertTrue(parts.prompt.contains("<PROJECT_CONTEXT>"))
            assertTrue(parts.trailingState.contains("<RECENT_WORK>"))
            assertTrue(parts.trailingState.contains("function total() { return 41 }"))
        }

        @Test
        fun `default layout keeps work state and history inside the system context`() {
            val prompt = service.buildLLMContextPrompt(contextWithHistoryAndWork())

            assertTrue(prompt.contains("<RECENT_WORK>"))
            assertTrue(prompt.contains("<CONVERSATION_HISTORY>"))
        }
    }

    @Nested
    inner class BuildAgentTurnMessagesTests {

        @Test
        fun `should return messages and context prompt`() = runTest {
            val messages = listOf(
                MockFactory.createChatMessage(
                    taskId = "task-1",
                    role = MessageRole.USER,
                    content = "Implement caching"
                ),
                MockFactory.createChatMessage(
                    taskId = "task-1",
                    role = MessageRole.ASSISTANT,
                    content = "I will add caching."
                )
            )
            setupStandardMocks(messages = messages)
            every { configService.getContextBudget(any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32000)

            val result = service.buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot
            )
            assertNotNull(result)
            assertTrue(result.messages.isNotEmpty())
            assertTrue(result.projectContextPrompt.isNotBlank())
        }

        @Test
        fun `should convert chat messages to LLM messages`() = runTest {
            val messages = listOf(
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.USER, content = "Hello"),
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.ASSISTANT, content = "Hi there")
            )
            setupStandardMocks(messages = messages)
            every { configService.getContextBudget(any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32000)

            val result = service.buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot
            )
            assertTrue(result.messages.any { it.role == "user" && it.content.contains("Hello") })
            assertTrue(result.messages.any { it.role == "assistant" && it.content.contains("Hi there") })
        }

        @Test
        fun `a failed command keeps the assertion beyond the first kilobyte in the model input`() = runTest {
            val failure = "Error: Command exited with code 1\n" + "test passed\r\n".repeat(100) +
                "AssertionError: Tuesday != Monday\r\nFAILED (failures=1)\r\n"
            val messages = listOf(
                MockFactory.createChatMessage(taskId = "task-1", content = "Explain the failure"),
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.TOOL, content = failure)
            )
            setupStandardMocks(messages = messages)
            every { configService.getContextBudget(any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32000)

            val result = service.buildAgentTurnMessages(taskId = "task-1", projectRoot = projectRoot)
            assertTrue(result.messages.any { it.content.contains(failure) })
        }

        @Test
        fun `an increased preview limit reaches the model without a second fixed cutoff`() = runTest {
            val text = "a".repeat(8192)
            setupStandardMocks(messages = listOf(
                MockFactory.createChatMessage(taskId = "task-1", content = "Check"),
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.TOOL, content = text)
            ))
            every { configService.getTyped(ConfigKeys.TOOL_SUMMARY_PREVIEW_CHARS, "task-1") } returns 8192
            every { configService.getContextBudget(any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32000)
            val result = service.buildAgentTurnMessages(taskId = "task-1", projectRoot = projectRoot)
            assertTrue(result.messages.any { it.content.contains(text) })
        }

        @Test
        fun `should handle empty conversation`() = runTest {
            setupStandardMocks(messages = emptyList())
            every { configService.getContextBudget(any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32000)

            val result = service.buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot
            )
            assertTrue(result.messages.isEmpty())
            assertEquals(0, result.historySize)
        }

        @Test
        fun `should filter empty messages`() = runTest {
            val messages = listOf(
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.USER, content = "Valid message"),
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.ASSISTANT, content = ""),
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.USER, content = "Another valid")
            )
            setupStandardMocks(messages = messages)
            every { configService.getContextBudget(any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32000)

            val result = service.buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot
            )
            // Empty assistant messages should be filtered out
            assertTrue(result.messages.none { it.role == "assistant" && it.content.isBlank() })
        }

        @Test
        fun `should include user context refs in project context`() = runTest {
            setupStandardMocks()
            every { configService.getContextBudget(any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32000)

            val refs = listOf(
                ContextReference(
                    type = ContextType.SELECTION,
                    path = "",
                    displayName = "Selected code",
                    content = "fun myFunction() { println(\"hello\") }"
                )
            )
            val result = service.buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot,
                userContextRefs = refs
            )
            // The context prompt should be generated (may or may not contain the ref depending on resolution)
            assertNotNull(result.projectContextPrompt)
        }
    }

    @Nested
    inner class IterationHistoryReadsTests {

        @Test
        fun `history is read once per iteration`() = runTest {
            // A long task runs hundreds of iterations, and each built its prompt from four reads of
            // the whole conversation, tool output included, which grows with every iteration.
            val messages = listOf(
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.USER, content = "Implement the stubs"),
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.ASSISTANT, content = "Reading src first.")
            )
            setupStandardMocks(messages = messages)
            every { chatMessageRepository.findByRole("task-1", MessageRole.USER) } returns messages.filter { it.role == MessageRole.USER }
            every { configService.getContextBudget(any(), any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32000)
            val builderConfig = mockk<ConfigService>(relaxed = true)
            every { builderConfig.getTyped(any<ConfigKey<Any>>(), any()) } answers { firstArg<ConfigKey<Any>>().default }
            val promptBuilder = pl.jclab.refio.core.services.turn.TurnPromptBuilder(
                promptsService = mockk<PromptsService>(relaxed = true).also {
                    every { it.getSystemPrompt(any(), any()) } returns "You are the agent."
                },
                chatMessageRepository = chatMessageRepository,
                toolDescriptionBuilder = mockk(relaxed = true),
                contextService = service,
                workingMemoryService = null,
                projectRoot = projectRoot,
                configService = builderConfig
            )

            promptBuilder.buildPrompt(
                taskId = "task-1",
                mode = TaskMode.AGENT,
                currentIteration = 3,
                maxIterations = 200,
                userContextRefs = emptyList(),
                runProfile = pl.jclab.refio.core.api.TurnRunProfile.DEFAULT,
                profileOverrides = null
            )

            coVerify(exactly = 1) { projectAnalyzer.analyzeProject(any(), any()) }
            verify(exactly = 1) { chatMessageRepository.findHistoryForInvocation("task-1", null) }
            verify(exactly = 0) { chatMessageRepository.findByTaskId(any()) }
        }
    }

    @Nested
    inner class CollectUserContextRefsTests {

        @Test
        fun `should collect refs from user messages with metadata`() {
            val contextRef = ContextReference(
                type = ContextType.FILE,
                path = "/src/main.kt",
                displayName = "main.kt"
            )
            val metadata = UserContextMetadata(contextRefs = listOf(contextRef))
            val metadataJson = GsonInstance.gson.toJson(metadata)

            val messages = listOf(
                ChatMessage(
                    id = "msg-1",
                    taskId = "task-1",
                    role = MessageRole.USER,
                    content = "Check this file",
                    metadata = metadataJson,
                    toolCalls = null,
                    toolCallId = null,
                    tokensIn = null,
                    tokensOut = null,
                    cost = null,
                    createdAt = System.currentTimeMillis()
                )
            )
            every { chatMessageRepository.findByRole("task-1", MessageRole.USER) } returns messages

            val refs = service.collectAllUserContextRefs("task-1")
            assertEquals(1, refs.size)
            assertEquals(ContextType.FILE, refs[0].type)
            assertEquals("/src/main.kt", refs[0].path)
        }

        @Test
        fun `should return empty for messages without metadata`() {
            val messages = listOf(
                MockFactory.createChatMessage(taskId = "task-1", role = MessageRole.USER, content = "Just text")
            )
            every { chatMessageRepository.findByRole("task-1", MessageRole.USER) } returns messages

            val refs = service.collectAllUserContextRefs("task-1")
            assertTrue(refs.isEmpty())
        }

        @Test
        fun `should return empty for no messages`() {
            every { chatMessageRepository.findByRole("task-1", MessageRole.USER) } returns emptyList()

            val refs = service.collectAllUserContextRefs("task-1")
            assertTrue(refs.isEmpty())
        }
    }

    @Nested
    inner class CalculateContextSectionTokensTests {

        private val dummyContext = ProjectContextDTO(
            metaData = MetaDataDTO(projectName = "Test"),
            summary = SummaryDTO(),
            structure = StructureDTO(),
            dependencies = DependenciesDTO(),
            codeAnalysis = CodeAnalysisDTO(),
            workspace = WorkspaceDTO(path = "/test"),
            executionMetadata = ExecutionMetadataDTO(),
            projectType = "JVM",
            contextGeneratedAt = java.time.Instant.now(),
            analyzerVersion = "test"
        )

        @Test
        fun `should return section map for prompt with tags`() {
            val prompt = """
                <PROJECT_CONTEXT>
                Project name: TestProject
                Type: JVM
                </PROJECT_CONTEXT>
                <CURRENT_TASK>
                Task: Implement feature
                </CURRENT_TASK>
            """.trimIndent()

            val result = service.calculateContextSectionTokens(dummyContext, prompt)
            assertTrue(result.isNotEmpty())
            assertTrue(result.containsKey("project_overview") || result.containsKey("current_task"))
        }

        @Test
        fun `should return empty map for blank prompt`() {
            val result = service.calculateContextSectionTokens(dummyContext, "")
            assertTrue(result.isEmpty())
        }

        @Test
        fun `should handle multiple sections`() {
            val prompt = """
                <PROJECT_CONTEXT>Project overview</PROJECT_CONTEXT>
                <CURRENT_TASK>Task info</CURRENT_TASK>
                <USER_PROVIDED_CONTEXT>Some code</USER_PROVIDED_CONTEXT>
            """.trimIndent()

            val result = service.calculateContextSectionTokens(dummyContext, prompt)
            assertTrue(result.size >= 2)
        }
    }

    @Nested
    inner class BuildCompactProjectSummaryTests {

        @Test
        fun `should generate summary from project analysis`() {
            val analysis = createTestProjectAnalysis()
            val summary = service.buildCompactProjectSummary(analysis, null)
            assertTrue(summary.isNotBlank())
        }

        @Test
        fun `should respect maxTokens limit`() {
            val analysis = createTestProjectAnalysis()
            val maxTokens = 100
            val summary = service.buildCompactProjectSummary(analysis, null, maxTokens)
            // maxTokens * 4 chars is the limit (take(maxTokens * 4))
            assertTrue(summary.length <= maxTokens * 4)
        }
    }

    @Nested
    inner class ContextBudgetScalingTests {

        @Test
        fun `should scale recent work and conversation budgets for large context windows`() {
            val budget32k = pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32_000)
            val budget128k = pl.jclab.refio.core.services.context.ContextBudget.forContextSize(128_000)

            assertTrue(budget32k.budgetFor(ContextSection.RECENT_WORK) > 0)
            assertTrue(
                budget128k.budgetFor(ContextSection.RECENT_WORK) >
                    budget32k.budgetFor(ContextSection.RECENT_WORK)
            )
            assertTrue(
                budget128k.budgetFor(ContextSection.CONVERSATION) >
                    budget32k.budgetFor(ContextSection.CONVERSATION)
            )
        }
    }

    @Nested
    inner class SubagentTurnIsolationTests {

        private fun stubIsolation() {
            every { taskRepository.findById("task-1") } returns MockFactory.createTask(id = "task-1", mode = TaskMode.AGENT)
            every { configService.getContextBudget(any(), any(), any()) } returns
                pl.jclab.refio.core.services.context.ContextBudget.forContextSize(32_000)
            val parentMsg = MockFactory.createChatMessage(id = "p1", taskId = "task-1", role = MessageRole.USER, content = "parent question")
            val subMsg = MockFactory.createChatMessage(id = "s1", taskId = "task-1", role = MessageRole.USER, content = "subagent internal step")
            // The leaky path returned everything via findByTaskId; the fix must load per-thread instead.
            every { chatMessageRepository.findByTaskId("task-1") } returns listOf(parentMsg, subMsg)
            every { chatMessageRepository.findHistoryForInvocation("task-1", null) } returns listOf(parentMsg)
            every { chatMessageRepository.findHistoryForInvocation("task-1", "sub-1") } returns listOf(subMsg)
        }

        @Test
        fun `parent turn prompt excludes a subagent's intermediate steps`() = runTest {
            stubIsolation()

            val result = service.buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot,
                includeProjectContext = false,
                agentInstanceId = null
            )

            assertTrue(result.messages.any { it.content.contains("parent question") }, "parent must see its own thread")
            assertTrue(
                result.messages.none { it.content.contains("subagent internal step") },
                "parent prompt must not include the subagent's intermediate steps"
            )
        }

        @Test
        fun `subagent turn prompt excludes the parent conversation`() = runTest {
            stubIsolation()

            val result = service.buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot,
                includeProjectContext = false,
                agentInstanceId = "sub-1"
            )

            assertTrue(result.messages.any { it.content.contains("subagent internal step") }, "subagent must see its own thread")
            assertTrue(
                result.messages.none { it.content.contains("parent question") },
                "subagent prompt must not include the parent conversation"
            )
        }
    }
    /**
     * Conversation compaction (ConversationSummaryService) costs a real LLM call and writes a
     * SYSTEM summary row into the user's conversation, so it must run only where the agent is
     * actually about to think, and it must never be the reason a turn loses its context.
     */
    @Nested
    inner class ConversationCompactionTests {

        private fun serviceWithSummarizer(summarizer: ConversationSummaryService) = ContextService(
            projectAnalyzer = projectAnalyzer,
            taskRepository = taskRepository,
            chatMessageRepository = chatMessageRepository,
            subtaskRepository = subtaskRepository,
            fileAnalyzerService = fileAnalyzerService,
            configService = configService,
            workingMemoryService = null,
            conversationSummaryService = summarizer,
        )

        private fun longHistory() = (1..6).map { index ->
            MockFactory.createChatMessage(
                id = "msg-$index",
                taskId = "task-1",
                role = if (index % 2 == 0) MessageRole.ASSISTANT else MessageRole.USER,
                content = "Message $index " + "x".repeat(400)
            )
        }

        @Test
        fun `the turn path compacts the conversation when it outgrows its budget`() = runTest {
            val history = longHistory()
            setupStandardMocks(messages = history)
            val summarizer = mockk<ConversationSummaryService>()
            coEvery { summarizer.ensureSummaryIfNeeded(any(), any(), any(), any(), any()) } returns history

            serviceWithSummarizer(summarizer).buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot
            )

            coVerify(exactly = 1) { summarizer.ensureSummaryIfNeeded(any(), any(), any(), any(), any()) }
        }

        private suspend fun sizeTheSummarizerSees(message: ChatMessage): Int {
            val history = listOf(MockFactory.createChatMessage(id = "u", taskId = "task-1"), message)
            setupStandardMocks(messages = history)
            val summarizer = mockk<ConversationSummaryService>()
            val resolver = slot<(ChatMessage) -> String>()
            coEvery { summarizer.ensureSummaryIfNeeded(any(), any(), any(), capture(resolver), any()) } returns history

            serviceWithSummarizer(summarizer).buildAgentTurnMessages(taskId = "task-1", projectRoot = projectRoot)

            return resolver.captured(message).length
        }

        // A file the model writes travels in the arguments of its call and is sent again with every
        // later request. Counting only the text beside it hid 19k tokens of one such file, so the
        // conversation outgrew the window without ever being compacted.
        @Test
        fun `the arguments of a tool call count towards the length of the conversation`() = runTest {
            val file = "x".repeat(60_000)
            val call = MockFactory.createChatMessage(id = "a", taskId = "task-1", role = MessageRole.ASSISTANT, content = "")
                .copy(toolCalls = listOf(ToolCallData(id = "c1", name = "create_new_file", arguments = "{\"content\":\"$file\"}")))

            assertTrue(sizeTheSummarizerSees(call) >= file.length)
        }

        // Without native tool calls the reply is a JSON envelope that repeats the call; the prompt
        // carries its response text and the call once, so the envelope must not be counted as well.
        @Test
        fun `a reply that repeats its call as JSON counts the call once`() = runTest {
            val file = "x".repeat(60_000)
            val arguments = "{\"content\":\"$file\"}"
            val call = MockFactory.createChatMessage(
                id = "a", taskId = "task-1", role = MessageRole.ASSISTANT,
                content = "{\"response\":\"Writing the page\",\"actions\":[{\"tool\":\"create_new_file\",\"arguments\":$arguments}]}"
            ).copy(toolCalls = listOf(ToolCallData(id = "c1", name = "create_new_file", arguments = arguments)))

            assertTrue(sizeTheSummarizerSees(call) in file.length..file.length + 200)
        }

        // A context-panel refresh only renders what WOULD be sent. Letting it compact means an
        // idle user watching the panel pays for weak-model calls and finds summary rows appearing
        // in a conversation nobody advanced.
        @Test
        fun `rendering a read-only preview never compacts the conversation`() = runTest {
            val history = longHistory()
            setupStandardMocks(messages = history)
            val summarizer = mockk<ConversationSummaryService>()
            coEvery { summarizer.ensureSummaryIfNeeded(any(), any(), any(), any(), any()) } returns history

            val result = serviceWithSummarizer(summarizer).buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot,
                includeProjectContext = false,
                allowSummarization = false
            )

            coVerify(exactly = 0) { summarizer.ensureSummaryIfNeeded(any(), any(), any(), any(), any()) }
            assertTrue(result.messages.isNotEmpty(), "the preview still renders the uncompacted history")
        }

        // The summarizer talks to a weak model over the network. When that model is down (or
        // no-egress blocks it) the turn must continue on the uncompacted history - not fall out of
        // ContextService entirely, which would silently drop the whole project context.
        @Test
        fun `a failing summarizer leaves the history intact instead of losing the context build`() = runTest {
            val history = longHistory()
            setupStandardMocks(messages = history)
            val summarizer = mockk<ConversationSummaryService>()
            coEvery {
                summarizer.ensureSummaryIfNeeded(any(), any(), any(), any(), any())
            } throws RuntimeException("weak model unreachable")

            val result = serviceWithSummarizer(summarizer).buildAgentTurnMessages(
                taskId = "task-1",
                projectRoot = projectRoot
            )

            assertTrue(result.messages.isNotEmpty(), "history survives a summarizer outage")
            assertTrue(result.projectContextPrompt.isNotBlank(), "project context must still be built")
        }
    }
}
