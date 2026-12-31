package pl.jclab.refio.core.services

import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.db.ChatMessage
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.PromptType
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.services.context.ContextTokenEstimator
import pl.jclab.refio.core.services.context.ConversationContextBuilder
import pl.jclab.refio.core.utils.GsonInstance
import pl.jclab.refio.core.logging.dualLogger

private const val CONVERSATION_SUMMARY_METADATA_TYPE = "conversation_summary"
private val logger = dualLogger("ConversationSummaryService")

class ConversationSummaryService(
    private val llmClient: LLMClient,
    private val promptsService: PromptsService,
    private val configService: ConfigService,
    private val chatMessageRepository: ChatMessageRepository
) {
    companion object {
        private const val FALLBACK_SUMMARY_MAX_CHARS = 2_000

        /**
         * Share of the conversation budget that triggers compaction. Lowered 0.85 -> 0.80: firing
         * at 85% left only 15% of headroom for the turn that follows, and the estimate is an
         * estimate - a single large tool result landing after the check could still push the
         * rendered prompt past the window before the next build got a chance to compact.
         */
        private const val SUMMARY_THRESHOLD_RATIO = 0.80

        /**
         * Share of the budget the tail is compacted down to. Lowered 0.50 -> 0.45 so one
         * compaction buys more room before the next one; compaction costs a weak-model call, so
         * doing it slightly harder and less often is the cheaper trade.
         */
        private const val SUMMARY_TARGET_RATIO = 0.45

        /**
         * Messages at the end of the tail that are never compacted. Raised 2 -> 4: two rows is
         * often a single tool call and its result, which left the model without the request that
         * prompted it. Four keeps the most recent exchange intact next to the summary.
         */
        private const val MIN_KEEP_RECENT_MESSAGES = 4

        /**
         * Room for the summary itself. Six mandatory sections at 300-800 words do not fit in 500
         * tokens: the answer was cut mid-section and the model lost exactly the parts that come
         * last (what remains, the next step).
         */
        private const val SUMMARY_MAX_TOKENS = 1_200
    }

    private val contextBuilder = ConversationContextBuilder()

    /**
     * @param contentResolver maps a ChatMessage to the string that will actually appear in the
     *   LLM prompt, the arguments of its tool calls included. Default uses `msg.content` (raw
     *   stored value), but callers that compress tool results before sending or send tool calls
     *   (see ContextService.buildAgentTurnMessages) must pass a resolver so the trigger reflects
     *   realistic prompt size, not raw DB content.
     *   Without this a 95k-char read_file dump in TOOL.content counts as ~24k tokens even
     *   though only ~256 tokens (1024-char truncation) reach the LLM.
     */
    fun shouldSummarize(
        messages: List<ChatMessage>,
        maxTokens: Int,
        contentResolver: (ChatMessage) -> String = { it.content }
    ): Boolean {
        if (messages.isEmpty() || maxTokens <= 0) return false
        val totalTokens = messages.sumOf { ContextTokenEstimator.estimateTokens(contentResolver(it)) }
        return totalTokens > (maxTokens * SUMMARY_THRESHOLD_RATIO).toInt()
    }

    suspend fun ensureSummaryIfNeeded(
        taskId: String,
        messages: List<ChatMessage>,
        maxTokens: Int,
        contentResolver: (ChatMessage) -> String = { it.content },
        agentInstanceId: String? = null
    ): List<ChatMessage> {
        if (messages.isEmpty() || maxTokens <= 0) return messages

        // Candidates are the rows after the last summary's boundary. The model sees only the latest
        // summary, so a new one is written over the previous one plus these rows (a rolling
        // summary); summarizing only the new rows let the first summary's facts disappear from view.
        val previousSummary = messages.lastOrNull { isConversationSummary(it) }
        val boundaryIndex = previousSummary?.let { contextBuilder.summaryBoundaryIndex(messages, it) } ?: -1
        val messagesSinceSummary = when {
            previousSummary == null -> messages
            boundaryIndex >= 0 -> messages.drop(boundaryIndex + 1).filterNot { isConversationSummary(it) }
            else -> messages.drop(messages.indexOf(previousSummary) + 1)
        }

        // Trigger is purely budget-based: only when the uncompressed tail
        // exceeds the configured ratio of the conversation budget. Tokens are
        // measured on the contentResolver output, not raw msg.content (see KDoc).
        if (!shouldSummarize(messagesSinceSummary, maxTokens, contentResolver)) return messages

        // Walk oldest-first and collect just enough messages to bring the
        // remaining tail below SUMMARY_TARGET_RATIO of the budget. Always
        // preserve at least MIN_KEEP_RECENT_MESSAGES at the end so the model
        // still sees fresh context (current user query, latest tool result).
        val tokensPerMessage = messagesSinceSummary.map { ContextTokenEstimator.estimateTokens(contentResolver(it)) }
        val totalTokens = tokensPerMessage.sum()
        val target = (maxTokens * SUMMARY_TARGET_RATIO).toInt().coerceAtLeast(1)
        val tokensToReduce = (totalTokens - target).coerceAtLeast(1)

        val maxSummarizable = (messagesSinceSummary.size - MIN_KEEP_RECENT_MESSAGES).coerceAtLeast(0)
        if (maxSummarizable == 0) return messages

        var accumulated = 0
        var summarizeCount = 0
        for (i in 0 until maxSummarizable) {
            if (accumulated >= tokensToReduce) break
            accumulated += tokensPerMessage[i]
            summarizeCount++
        }

        // Never cut between a tool call and its results: a kept result whose call was summarized
        // away reaches the model as an answer to a question it never sees. The results go with the
        // call; only when they are among the recent messages does the call stay with them. Leaving
        // it every time would keep a large file in the conversation for good.
        while (summarizeCount < maxSummarizable && messagesSinceSummary[summarizeCount].role == MessageRole.TOOL) {
            accumulated += tokensPerMessage[summarizeCount]
            summarizeCount++
        }
        while (summarizeCount > 0 && messagesSinceSummary[summarizeCount].role == MessageRole.TOOL) {
            accumulated -= tokensPerMessage[summarizeCount - 1]
            summarizeCount--
        }

        if (summarizeCount == 0) return messages

        // The bulk can sit in the recent messages that always stay (a large file just written).
        // Compacting the little before them costs a model call, frees about what the summary takes
        // and has to be repeated a step later, so wait until the bulk is no longer recent.
        if (accumulated < minOf(SUMMARY_MAX_TOKENS, tokensToReduce / 4)) return messages

        val toSummarize = messagesSinceSummary.take(summarizeCount)

        logger.info {
            "[CONVERSATION_SUMMARY] Summarizing ${toSummarize.size} messages " +
                "(~$accumulated tokens) for task=$taskId, budget=$maxTokens, " +
                "tail=$totalTokens, target=$target"
        }

        val conversationText = buildString {
            if (previousSummary != null) {
                appendLine("PREVIOUS SUMMARY:")
                appendLine(previousSummary.content)
                appendLine()
                appendLine("MESSAGES SINCE THE PREVIOUS SUMMARY:")
                appendLine()
            }
            toSummarize.forEach { msg ->
                appendLine("${msg.role.name.uppercase()}: ${msg.content}")
                appendLine()
            }
        }

        val summaryPrompt = promptsService.getSystemPrompt(
            type = PromptType.SYSTEM_CONVERSATION_SUMMARY,
            variables = mapOf("conversation" to conversationText)
        )

        val (model, provider) = configService.getModel(
            operation = ModelOperation.WEAK,
            taskId = taskId
        )

        val response = llmClient.complete(
            provider = provider,
            model = model,
            messages = listOf(LLMMessage(role = "user", content = summaryPrompt)),
            temperature = 0.3,
            maxTokens = SUMMARY_MAX_TOKENS,
            source = "ConversationSummaryService",
            taskId = taskId,
            subtaskId = null
        )

        val summaryBody = response.content.trim().ifBlank {
            response.thinking?.trim().takeIf { !it.isNullOrBlank() && !response.thinkingIsDisplayOnly } ?: buildDeterministicFallback(toSummarize)
        }

        // A rolling summary covers everything from the first summarized row on.
        val previousCount = previousSummary
            ?.let { (contextBuilder.summaryMetadataValue(it, "summarized_count") as? Number)?.toInt() } ?: 0
        val firstMessageId = previousSummary
            ?.let { contextBuilder.summaryMetadataValue(it, "first_message_id") as? String }
            ?: toSummarize.first().id
        val summarizedCount = previousCount + toSummarize.size
        val summaryIndex = messages.count { isConversationSummary(it) } + 1
        val metadataJson = GsonInstance.gson.toJson(
            mapOf(
                "type" to CONVERSATION_SUMMARY_METADATA_TYPE,
                "summarized_count" to summarizedCount,
                "summary_index" to summaryIndex,
                "timestamp" to System.currentTimeMillis(),
                "first_message_id" to firstMessageId,
                "last_message_id" to toSummarize.last().id
            )
        )

        val summaryContent = buildString {
            append("**Conversation summary ($summarizedCount messages):**\n\n")
            append(summaryBody)
        }

        // Tag the summary with the same thread it summarizes, so a subagent's summary stays in the
        // subagent's thread instead of surfacing in the parent conversation.
        chatMessageRepository.create(
            taskId = taskId,
            role = MessageRole.SYSTEM,
            content = summaryContent,
            metadata = metadataJson,
            tokensIn = response.usage.inputTokens,
            tokensOut = response.usage.outputTokens,
            cost = response.cost,
            agentInstanceId = agentInstanceId
        )

        return chatMessageRepository.findHistoryForInvocation(taskId, agentInstanceId)
    }

    private fun isConversationSummary(message: ChatMessage): Boolean {
        val metadata = message.metadata ?: return false
        return metadata.contains("\"type\":\"$CONVERSATION_SUMMARY_METADATA_TYPE\"")
    }

    private fun buildDeterministicFallback(messages: List<ChatMessage>): String {
        val lines = messages.mapNotNull { msg ->
            val body = msg.content.trim().ifBlank { return@mapNotNull null }
            val normalized = body.replace(Regex("\\s+"), " ")
            // Per-message head+tail rather than head-only `.take(220)`. The
            // last sentence of an assistant message is often the conclusion
            // / decision / final answer — losing it to a 220-char prefix cap
            // turned this fallback into a confidence-laundering machine.
            val clipped = pl.jclab.refio.core.services.context.ToolResultCompression
                .headTailTruncate(normalized, 220)
            "${msg.role.name.uppercase()}: $clipped"
        }

        if (lines.isEmpty()) {
            return "No stable summary could be generated."
        }

        // Final-pass head+tail on the joined fallback so a 2000-char cap can't
        // chop the most recent (and usually most relevant) messages off the end.
        return pl.jclab.refio.core.services.context.ToolResultCompression
            .headTailTruncate(lines.joinToString("\n"), FALLBACK_SUMMARY_MAX_CHARS)
    }
}
