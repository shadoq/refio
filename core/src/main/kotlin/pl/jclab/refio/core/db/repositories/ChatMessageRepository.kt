package pl.jclab.refio.core.db.repositories

import pl.jclab.refio.core.db.*
import pl.jclab.refio.core.logging.dualLogger
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greaterEq
import org.jetbrains.exposed.sql.transactions.transaction

private val logger = dualLogger("ChatMessageRepository")

/**
 * Repository for ChatMessage database operations
 * Manages conversation history for tasks
 */
class ChatMessageRepository(private val nanoClock: () -> Long = System::nanoTime) {

    /**
     * Create a new chat message
     */
    fun create(
        taskId: String,
        role: MessageRole,
        content: String,
        thinking: String? = null,
        metadata: String? = null,
        toolCalls: List<ToolCallData>? = null,
        toolCallId: String? = null,
        subtaskId: String? = null,
        isSummarized: Boolean = false,
        rawOutput: String? = null,
        tokensIn: Int? = null,
        tokensOut: Int? = null,
        cost: Double? = null,
        agentInstanceId: String? = null,
        agentName: String? = null,
        agentDepth: Int? = null
    ): ChatMessage {
        return DatabaseFactory.writeTransaction {
            val subtaskResult = subtaskResultOf(subtaskId)
            val storedRawOutput = rawOutput?.takeUnless { role == MessageRole.TOOL && it == subtaskResult }
            val inserted = ChatMessagesTable.insert {
                it[ChatMessagesTable.taskId] = taskId
                it[ChatMessagesTable.agentInstanceId] = agentInstanceId
                it[ChatMessagesTable.agentName] = agentName
                it[ChatMessagesTable.agentDepth] = agentDepth
                it[ChatMessagesTable.role] = role
                it[ChatMessagesTable.content] = content
                it[ChatMessagesTable.thinking] = thinking
                it[ChatMessagesTable.metadata] = metadata
                it[ChatMessagesTable.toolCallsJson] = ToolCallData.toJsonList(toolCalls)
                it[ChatMessagesTable.toolCallId] = toolCallId
                it[ChatMessagesTable.subtaskId] = subtaskId
                it[ChatMessagesTable.isSummarized] = isSummarized
                it[ChatMessagesTable.rawOutput] = storedRawOutput
                it[ChatMessagesTable.tokensIn] = tokensIn
                it[ChatMessagesTable.tokensOut] = tokensOut
                it[ChatMessagesTable.cost] = cost
                it[ChatMessagesTable.seq] = NextSeq(taskId, nanoClock())
            }
            val messageId = inserted[ChatMessagesTable.id]

            val toolCallsInfo = if (toolCalls != null) ", toolCalls=${toolCalls.size}" else ""
            val toolCallIdInfo = if (toolCallId != null) ", toolCallId=$toolCallId" else ""
            val subtaskIdInfo = if (subtaskId != null) ", subtaskId=$subtaskId" else ""
            val thinkingInfo = if (!thinking.isNullOrEmpty()) ", thinking=${thinking.length} chars" else ""
            logger.info { "Created chat message: id=$messageId, taskId=$taskId, role=$role$toolCallsInfo$toolCallIdInfo$subtaskIdInfo$thinkingInfo, tokens=$tokensIn/$tokensOut, cost=$cost" }

            ChatMessage(
                id = messageId,
                taskId = taskId,
                agentInstanceId = agentInstanceId,
                agentName = agentName,
                agentDepth = agentDepth,
                role = role,
                content = content,
                thinking = thinking,
                metadata = metadata,
                // Through JSON and back, as a later read returns them.
                toolCalls = ToolCallData.fromJsonList(ToolCallData.toJsonList(toolCalls)),
                toolCallId = toolCallId,
                subtaskId = subtaskId,
                isSummarized = isSummarized,
                // As every read does: the subtask's result stands in for a NULL `raw_output`.
                rawOutput = storedRawOutput ?: subtaskResult,
                tokensIn = tokensIn,
                tokensOut = tokensOut,
                cost = cost,
                createdAt = inserted[ChatMessagesTable.createdAt]
            )
        }
    }

    /**
     * The position of a new message in [taskId]'s history: the clock ([now]), but never at or below
     * the task's last message. The clock starts again near zero after the computer restarts, and a
     * long task's history must still read in the order it was written.
     *
     * The insert computes it itself. Reading the last position first made the insert a read that
     * later wants to write, and SQLite answers that with "database is locked" at once instead of
     * waiting for another process's write. Two writers of one task right after a restart may get
     * the same value, and the (task, seq) index returns such rows in the order they were inserted.
     */
    private class NextSeq(private val taskId: String, private val now: Long) : Expression<Long>() {
        override fun toQueryBuilder(queryBuilder: QueryBuilder) {
            queryBuilder.append("(SELECT max(")
            queryBuilder.registerArgument(LongColumnType(), now)
            queryBuilder.append(", coalesce(max(${ChatMessagesTable.seq.name}) + 1, ")
            queryBuilder.registerArgument(LongColumnType(), now)
            queryBuilder.append(")) FROM ${ChatMessagesTable.tableName} WHERE ${ChatMessagesTable.taskId.name} = ")
            queryBuilder.registerArgument(ChatMessagesTable.taskId.columnType, taskId)
            queryBuilder.append(")")
        }
    }

    /**
     * Create a TOOL message with the result of a tool call.
     */
    fun createToolResult(
        taskId: String,
        toolCallId: String,
        subtaskId: String?,
        result: String,
        isSummarized: Boolean = false,
        rawOutput: String? = null,
        metadata: String? = null,
        agentInstanceId: String? = null,
        agentName: String? = null,
        agentDepth: Int? = null,
        tokensIn: Int? = null,
        tokensOut: Int? = null,
        cost: Double? = null,
    ): ChatMessage {
        return create(
            taskId = taskId,
            role = MessageRole.TOOL,
            content = result,
            metadata = metadata,
            toolCallId = toolCallId,
            subtaskId = subtaskId,
            isSummarized = isSummarized,
            rawOutput = rawOutput,
            agentInstanceId = agentInstanceId,
            agentName = agentName,
            agentDepth = agentDepth,
            tokensIn = tokensIn,
            tokensOut = tokensOut,
            cost = cost,
        )
    }

    /**
     * Find message by ID
     */
    fun findById(id: String): ChatMessage? {
        return transaction {
            messages()
                .where { ChatMessagesTable.id eq id }
                .map { rowToChatMessage(it) }
                .singleOrNull()
        }
    }

    /**
     * Find all messages for a task, ordered by creation time
     */
    fun findByTaskId(taskId: String): List<ChatMessage> {
        return transaction {
            messages()
                .where { ChatMessagesTable.taskId eq taskId }
                .orderBy(ChatMessagesTable.seq to SortOrder.ASC)
                .map { rowToChatMessage(it) }
        }
    }

    /**
     * Find messages by role
     */
    fun findByRole(taskId: String, role: MessageRole): List<ChatMessage> {
        return transaction {
            messages()
                .where { (ChatMessagesTable.taskId eq taskId) and (ChatMessagesTable.role eq role) }
                .orderBy(ChatMessagesTable.seq to SortOrder.ASC)
                .map { rowToChatMessage(it) }
        }
    }

    /** When the task's newest message of [role] was created, or null when it has none. */
    fun findLastCreatedAt(taskId: String, role: MessageRole): Long? {
        return transaction {
            val latest = ChatMessagesTable.createdAt.max()
            ChatMessagesTable.select(latest)
                .where { (ChatMessagesTable.taskId eq taskId) and (ChatMessagesTable.role eq role) }
                .singleOrNull()
                ?.get(latest)
        }
    }

    /**
     * Role and text of the task's user and assistant messages in history order, without tool results
     * and without the other columns (raw outputs, thinking, metadata).
     */
    fun findDialogue(taskId: String): List<Pair<MessageRole, String>> {
        return transaction {
            ChatMessagesTable.select(ChatMessagesTable.role, ChatMessagesTable.content)
                .where {
                    (ChatMessagesTable.taskId eq taskId) and
                        (ChatMessagesTable.role inList listOf(MessageRole.USER, MessageRole.ASSISTANT)) and
                        ChatMessagesTable.toolCallId.isNull()
                }
                .orderBy(ChatMessagesTable.seq to SortOrder.ASC)
                .map { it[ChatMessagesTable.role] to it[ChatMessagesTable.content] }
        }
    }

    /**
     * Delete message by ID
     */
    fun delete(id: String): Boolean {
        return transaction {
            val deleted = ChatMessagesTable.deleteWhere { ChatMessagesTable.id eq id }
            deleted > 0
        }
    }

    /**
     * Update message metadata.
     */
    fun updateMetadata(id: String, metadata: String?): ChatMessage? {
        return DatabaseFactory.writeTransaction {
            ChatMessagesTable.update({ ChatMessagesTable.id eq id }) {
                it[ChatMessagesTable.metadata] = metadata
            }
            findById(id)
        }
    }

    /**
     * Update message content and metadata.
     */
    fun updateContentAndMetadata(id: String, content: String, metadata: String?): ChatMessage? {
        return DatabaseFactory.writeTransaction {
            ChatMessagesTable.update({ ChatMessagesTable.id eq id }) {
                it[ChatMessagesTable.content] = content
                it[ChatMessagesTable.metadata] = metadata
            }
            findById(id)
        }
    }

    /**
     * Delete all messages for a task
     */
    fun deleteByTaskId(taskId: String): Int {
        return transaction {
            val deleted = ChatMessagesTable.deleteWhere { ChatMessagesTable.taskId eq taskId }
            logger.info { "Deleted $deleted messages for task: taskId=$taskId" }
            deleted
        }
    }

    /**
     * Delete conversation history starting from the given message (inclusive).
     *
     * Ordering is consistent with [findByTaskId]: seq ASC.
     *
     * @throws IllegalArgumentException If message is not found or does not belong to task
     */
    fun deleteFromMessageInclusive(taskId: String, fromMessageId: String): Int {
        return transaction {
            val pivot = ChatMessagesTable
                .selectAll()
                .where { (ChatMessagesTable.id eq fromMessageId) and (ChatMessagesTable.taskId eq taskId) }
                .singleOrNull()
                ?: throw IllegalArgumentException("Message not found in task: taskId=$taskId, messageId=$fromMessageId")

            val pivotSeq = pivot[ChatMessagesTable.seq]

            val deleted = ChatMessagesTable.deleteWhere {
                (ChatMessagesTable.taskId eq taskId) and (ChatMessagesTable.seq greaterEq pivotSeq)
            }

            logger.info {
                "Deleted $deleted messages from pivot (inclusive): taskId=$taskId, fromMessageId=$fromMessageId"
            }

            deleted
        }
    }

    /**
     * Find messages for a specific agent instance within a multi-agent session.
     */
    fun findByAgentInstanceId(agentInstanceId: String): List<ChatMessage> {
        return transaction {
            messages()
                .where { ChatMessagesTable.agentInstanceId eq agentInstanceId }
                .orderBy(ChatMessagesTable.seq to SortOrder.ASC)
                .map { rowToChatMessage(it) }
        }
    }

    /**
     * Load chat history for a specific invocation context.
     *
     * Isolates parent and subagent threads so each LLM call sees only the history
     * relevant to its own invocation:
     *
     * - `agentInstanceId == null` → parent thread (only rows where `agentInstanceId IS NULL`)
     * - `agentInstanceId != null` → that subagent invocation only
     *
     * Sibling subagent invocations in the same task remain isolated from each other.
     * Ordering is `seq ASC`, consistent with [findByTaskId].
     */
    fun findHistoryForInvocation(taskId: String, agentInstanceId: String?): List<ChatMessage> {
        return transaction {
            val query = messages().where {
                if (agentInstanceId == null) {
                    (ChatMessagesTable.taskId eq taskId) and ChatMessagesTable.agentInstanceId.isNull()
                } else {
                    (ChatMessagesTable.taskId eq taskId) and (ChatMessagesTable.agentInstanceId eq agentInstanceId)
                }
            }
            query.orderBy(ChatMessagesTable.seq to SortOrder.ASC)
                .map { rowToChatMessage(it) }
        }
    }

    /**
     * Count messages for a task
     */
    fun countByTaskId(taskId: String): Long {
        return transaction {
            ChatMessagesTable.selectAll()
                .where { ChatMessagesTable.taskId eq taskId }
                .count()
        }
    }

    /**
     * A tool message's full output is the result its subtask already holds, so it is stored once,
     * in the subtask, and the message's `raw_output` is left NULL. Every read joins the subtask back.
     * Unambiguous because a tool message without a full output (an error, a refusal) always has a
     * subtask without a result too.
     */
    private fun subtaskResultOf(subtaskId: String?): String? {
        if (subtaskId == null) return null
        return SubtasksTable.select(SubtasksTable.result).where { SubtasksTable.id eq subtaskId }
            .singleOrNull()?.get(SubtasksTable.result)
    }

    /** Messages with their subtask's result, which stands in for a `raw_output` left NULL. */
    private fun messages(): Query =
        ChatMessagesTable.join(SubtasksTable, JoinType.LEFT, onColumn = ChatMessagesTable.subtaskId, otherColumn = SubtasksTable.id)
            .select(ChatMessagesTable.columns + SubtasksTable.result)

    /**
     * Map database row to ChatMessage data class
     */
    private fun rowToChatMessage(row: ResultRow): ChatMessage {
        return ChatMessage(
            id = row[ChatMessagesTable.id],
            taskId = row[ChatMessagesTable.taskId],
            agentInstanceId = row[ChatMessagesTable.agentInstanceId],
            agentName = row[ChatMessagesTable.agentName],
            agentDepth = row[ChatMessagesTable.agentDepth],
            role = row[ChatMessagesTable.role],
            content = row[ChatMessagesTable.content],
            thinking = row[ChatMessagesTable.thinking],
            metadata = row[ChatMessagesTable.metadata],
            toolCalls = ToolCallData.fromJsonList(row[ChatMessagesTable.toolCallsJson]),
            toolCallId = row[ChatMessagesTable.toolCallId],
            subtaskId = row[ChatMessagesTable.subtaskId],
            isSummarized = row[ChatMessagesTable.isSummarized],
            rawOutput = row[ChatMessagesTable.rawOutput] ?: row.getOrNull(SubtasksTable.result),
            tokensIn = row[ChatMessagesTable.tokensIn],
            tokensOut = row[ChatMessagesTable.tokensOut],
            cost = row[ChatMessagesTable.cost],
            createdAt = row[ChatMessagesTable.createdAt]
        )
    }
}
