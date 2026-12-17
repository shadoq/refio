package pl.jclab.refio.core.api.modules

import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.api.StreamCallback
import pl.jclab.refio.core.api.TurnRequest
import pl.jclab.refio.core.api.routers.AttemptsEntry
import pl.jclab.refio.core.api.routers.LongTaskRouter
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.config.HierarchicalConfigLoader
import pl.jclab.refio.core.security.ProjectTrustService
import pl.jclab.refio.core.db.ChatMessage
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.services.attempts.AttemptComparator
import pl.jclab.refio.core.services.attempts.AttemptDirections
import pl.jclab.refio.core.services.attempts.AttemptIsolation
import pl.jclab.refio.core.services.attempts.AttemptModel
import pl.jclab.refio.core.services.attempts.AttemptSetupException
import pl.jclab.refio.core.services.attempts.AttemptsRunner
import pl.jclab.refio.core.services.longtask.LongTaskListener
import pl.jclab.refio.core.services.attempts.GitWorktreeIsolation
import pl.jclab.refio.core.services.attempts.SequentialCopyIsolation
import pl.jclab.refio.core.services.turn.CostBudgets
import pl.jclab.refio.core.services.turn.TurnEventListener
import pl.jclab.refio.core.utils.ProjectIdGenerator
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private val logger = dualLogger("AttemptsCoordinator")

/**
 * Runs a message as `attempts.count` attempts when that is above 1. Every attempt is a task of its
 * own (a child of the user's task) with the same goal, end command and limits; in the project itself
 * (`sequential`) or through a router of its own on a git worktree (`worktree`). The user's task gets
 * the request and a summary of the attempts.
 */
internal class AttemptsCoordinator(
    private val persistence: PersistenceModule,
    private val configService: ConfigService,
    private val llmClient: LLMClient,
    private val projectDir: (taskId: String) -> Path?,
    private val localRouter: () -> LongTaskRouter,
    /** A router for another directory of the same project, such as a worktree; null where none can be made. */
    private val siblingRouter: ((Path) -> CoreApiRouter)?,
) : AttemptsEntry {

    override suspend fun runIfEnabled(
        request: TurnRequest,
        streamCallback: StreamCallback?,
        listener: TurnEventListener?,
        longTaskListener: LongTaskListener?,
    ): TurnResult? {
        val taskId = request.taskId
        val count = configService.getTyped(ConfigKeys.ATTEMPTS_COUNT, taskId)
        if (count <= 1) {
            return null
        }
        val root = projectDir(taskId) ?: return null
        val parent = persistence.taskRepository.findById(taskId) ?: return null
        // Read before this message is saved: each attempt gets the conversation that led up to it.
        val history = conversationSoFar(taskId)
        persistence.chatMessageRepository.create(taskId = taskId, role = MessageRole.USER, content = request.userInput)

        val savedDir = root.resolve(".refio").resolve("attempts").resolve("$taskId-${System.currentTimeMillis()}")
        val maxCopyBytes = configService.getTyped(ConfigKeys.ATTEMPTS_MAX_COPY_MB, taskId).toLong() * 1024 * 1024
        val sequential: () -> AttemptIsolation = { SequentialCopyIsolation(root, savedDir, maxCopyBytes) }
        val worktree: () -> AttemptIsolation = { GitWorktreeIsolation(root, savedDir, maxIgnoredBytes = maxCopyBytes) }
        val isolations = if (configService.getTyped(ConfigKeys.ATTEMPTS_ISOLATION, taskId) == "worktree" && siblingRouter != null) {
            listOf(worktree, sequential)
        } else {
            listOf(sequential)
        }

        val model = AttemptModel { systemPrompt, userMessage ->
            val (modelId, provider) = configService.getModel(ModelOperation.PLAN, taskId)
            llmClient.complete(
                provider = provider,
                model = modelId,
                messages = listOf(LLMMessage(role = "user", content = userMessage)),
                systemPrompt = systemPrompt,
                taskId = taskId,
                source = "Attempts",
                stream = false,
                onChunk = null,
            ).content
        }
        val siblings = ConcurrentHashMap<Path, CoreApiRouter>()
        val spec = localRouter().spec(taskId)
        val goal = persistence.taskRepository.getCompletionCondition(taskId)
        val runner = AttemptsRunner(AttemptDirections(model), AttemptComparator(model))

        val children = java.util.Collections.synchronizedList(mutableListOf<String>())
        val startedAt = System.currentTimeMillis()
        val progress = { done: Int, line: String ->
            runCatching { localRouter().publishAttempts(taskId, done, count, startedAt, line) }
            runCatching { longTaskListener?.onAttemptsProgress(line) }
            Unit
        }
        val outcome = try {
            runner.run(
                request = request.userInput,
                count = count,
                isolations = isolations,
                maxParallel = configService.getTyped(ConfigKeys.ATTEMPTS_MAX_PARALLEL, taskId),
                onProgress = progress,
            ) { number, dir, input ->
                val inProject = dir.toAbsolutePath().normalize() == root.toAbsolutePath().normalize()
                val router = if (inProject) {
                    localRouter()
                } else {
                    siblings.computeIfAbsent(dir) { path ->
                        // A worktree is the same project in another directory: it keeps the
                        // project's trust, but only while its own commands are the trusted ones.
                        HierarchicalConfigLoader.getInstance(path)
                            .inheritTrustFrom(configService.yamlLoader, ProjectTrustService::fingerprintOf)
                        siblingRouter!!(path).also { it.configService.materializeProjectConfig() }
                    }.longTaskRouter
                }
                val childId = "$taskId-attempt-$number-${UUID.randomUUID().toString().take(6)}"
                persistence.taskRepository.create(
                    name = "${parent.name} (attempt $number)",
                    mode = TaskMode.AGENT,
                    projectId = ProjectIdGenerator.generate(dir),
                    projectPath = dir.toString(),
                    executionMode = parent.executionMode,
                    id = childId,
                )
                children += childId
                CostBudgets.link(childId, taskId)
                history.forEach { message ->
                    persistence.chatMessageRepository.create(taskId = childId, role = message.role, content = message.content)
                }
                goal?.let { persistence.taskRepository.setCompletionCondition(childId, it) }
                spec?.let { persistence.taskStateRepository.upsert(router.childState(childId, it)) }
                // Parallel attempts would interleave their output in one view; they report in the summary.
                router.runSingle(
                    request.copy(taskId = childId, userInput = input, inputType = null, emitSessionId = request.emitSessionId ?: taskId),
                    if (inProject) streamCallback else null,
                    if (inProject) listener else null,
                    if (inProject) longTaskListener else null,
                )
            }
        } catch (e: AttemptSetupException) {
            logger.warn { "[ATTEMPTS] $taskId: ${e.message}" }
            val text = "Could not run the attempts: ${e.message}"
            persistence.chatMessageRepository.create(taskId = taskId, role = MessageRole.ASSISTANT, content = text)
            return TurnResult(success = false, response = text, iterations = 0, tokensIn = 0, tokensOut = 0, cost = 0.0, incomplete = true)
        } finally {
            siblings.values.forEach { runCatching { it.close() } }
            localRouter().finishAttempts(taskId)
            chargeToParent(taskId, children.toList())
        }
        logger.info {
            "[ATTEMPTS] $taskId: ${outcome.results.size} attempts (${outcome.isolation}), " +
                "kept ${outcome.choice?.number ?: "none"}, applied=${outcome.applied}"
        }
        persistence.chatMessageRepository.create(
            taskId = taskId,
            role = MessageRole.ASSISTANT,
            content = outcome.turn.response,
            tokensIn = outcome.turn.tokensIn,
            tokensOut = outcome.turn.tokensOut,
            cost = outcome.turn.cost,
        )
        return outcome.turn
    }

    /**
     * The user's and the assistant's text messages of the task so far, without tool calls and their
     * results, which belong to turns an attempt does not continue; enough for an attempt to know what
     * "it" and "as we agreed" refer to.
     */
    private fun conversationSoFar(taskId: String): List<ChatMessage> =
        persistence.chatMessageRepository.findByTaskId(taskId).filter { message ->
            message.agentInstanceId == null && message.toolCalls.isNullOrEmpty() && message.content.isNotBlank() &&
                (message.role == MessageRole.USER || message.role == MessageRole.ASSISTANT)
        }

    /**
     * Ends the attempts' shared budget and books what they spent on the user's task, so the task's
     * cost, and the cost limit of its later turns, include them.
     */
    private fun chargeToParent(taskId: String, children: List<String>) {
        children.forEach(CostBudgets::unlink)
        val spent = children.mapNotNull { persistence.taskRepository.findById(it) }
        if (spent.isEmpty()) {
            return
        }
        runCatching {
            persistence.taskRepository.incrementMetrics(
                id = taskId,
                tokensIn = spent.sumOf { it.tokensIn },
                tokensOut = spent.sumOf { it.tokensOut },
                costUsd = spent.sumOf { it.costUsd },
            )
        }.onFailure { logger.warn { "[ATTEMPTS] $taskId: could not add the attempts' cost to the task: ${it.message}" } }
    }
}
