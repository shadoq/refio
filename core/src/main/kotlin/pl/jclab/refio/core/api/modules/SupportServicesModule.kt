package pl.jclab.refio.core.api.modules

import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.services.AgentPlanService
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.ConversationSummaryService
import pl.jclab.refio.core.services.PendingUserMessageQueue
import pl.jclab.refio.core.services.PlanStore
import pl.jclab.refio.core.services.PromptsService
import pl.jclab.refio.core.services.WorkingMemoryIntegration
import pl.jclab.refio.core.services.context.WorkingMemoryService
import pl.jclab.refio.core.services.hooks.HookExecutor
import pl.jclab.refio.core.services.hooks.HookService
import pl.jclab.refio.core.services.orchestration.UserInteraction
import pl.jclab.refio.core.logging.dualLogger
import java.nio.file.Path

private val logger = dualLogger("SupportServicesModule")

/**
 * Supporting services that sit above [PersistenceModule] but below domain routers —
 * hook runtime, working-memory caches, agent-plan registry, conversation summarizer,
 * user-interaction signaller, and the pending-user-message queue.
 *
 * Kept together so [pl.jclab.refio.core.api.CoreApiRouter] can wire them in a
 * single line instead of eight field declarations.
 */
class SupportServicesModule(
    projectRoot: Path?,
    chatMessageRepository: ChatMessageRepository,
    llmClient: LLMClient,
    promptsService: PromptsService,
    configService: ConfigService,
    planStore: PlanStore? = null,
) {
    // Hook commands run in the project root, so a relative script path in a project hook resolves there.
    private val hookExecutor = HookExecutor(workingDir = projectRoot)
    val hookService = HookService(
        configProvider = {
            if (pl.jclab.refio.core.tools.PathSandbox.backgroundTree(projectRoot)) null
            else pl.jclab.refio.core.config.HierarchicalConfigLoader.getInstance(projectRoot).getHooks()
        },
        hookExecutor = hookExecutor,
        notifyCallback = { message -> logger.info { "[HOOK] notify: $message" } },
    )

    val workingMemoryService = WorkingMemoryService(
        maxEntriesPerTask = configService.getTyped(ConfigKeys.WORKING_MEMORY_MAX_FACTS)
    )
    val workingMemoryIntegration = WorkingMemoryIntegration(workingMemoryService)
    val agentPlanService = AgentPlanService(planStore)

    val conversationSummaryService = ConversationSummaryService(
        llmClient = llmClient,
        promptsService = promptsService,
        configService = configService,
        chatMessageRepository = chatMessageRepository,
    )

    val userInteraction = UserInteraction(chatMessageRepository = chatMessageRepository)
    val pendingUserMessageQueue = PendingUserMessageQueue(chatMessageRepository)
}
