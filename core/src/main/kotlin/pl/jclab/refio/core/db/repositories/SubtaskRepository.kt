package pl.jclab.refio.core.db.repositories

import pl.jclab.refio.core.db.*
import pl.jclab.refio.core.logging.dualLogger
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greaterEq
import org.jetbrains.exposed.sql.transactions.transaction

private val logger = dualLogger("SubtaskRepository")

/**
 * Repository for Subtask database operations
 * Manages individual steps within task execution plans
 */
class SubtaskRepository {

    /**
     * Create a new subtask
     */
    fun create(
        taskId: String,
        orderIndex: Int,
        kind: SubtaskKind,
        description: String,
        paramsJson: String? = null,
        stepPlanJson: String? = null,
        requiresApproval: Boolean = false,
        status: TaskStatus = TaskStatus.PENDING,
        llmModel: String? = null,
        llmProvider: String? = null,
        agentInstanceId: String? = null
    ): Subtask {
        return transaction {
            val subtaskId = SubtasksTable.insert {
                it[SubtasksTable.taskId] = taskId
                it[SubtasksTable.orderIndex] = orderIndex
                it[SubtasksTable.kind] = kind
                it[SubtasksTable.status] = status
                it[SubtasksTable.description] = description
                it[SubtasksTable.paramsJson] = paramsJson
                it[SubtasksTable.stepPlanJson] = stepPlanJson
                it[SubtasksTable.requiresApproval] = requiresApproval
                it[approvalStatus] = if (requiresApproval) ApprovalStatus.PENDING_APPROVAL else ApprovalStatus.NOT_REQUIRED
                it[SubtasksTable.llmModel] = llmModel
                it[SubtasksTable.llmProvider] = llmProvider
                it[SubtasksTable.agentInstanceId] = agentInstanceId
            } get SubtasksTable.id

            logger.info { "Created subtask: id=$subtaskId, taskId=$taskId, kind=$kind, status=$status" }

            findById(subtaskId) ?: throw IllegalStateException("Failed to retrieve created subtask")
        }
    }

    /**
     * Create a subtask at the next free order_index for the task, allocating the index
     * collision-safely.
     *
     * Parallel subagents share the parent's taskId, so the naive "read getMaxOrderIndex, then
     * create at max+1" pattern races: two turns read the same max and both insert at max+1,
     * violating the uk_task_order UNIQUE constraint - which used to crash the whole subagent turn.
     * Here each attempt re-reads the (now committed) max and retries on that specific collision
     * (or a transient SQLite lock), so concurrent creates always land on distinct indices.
     */
    fun createNext(
        taskId: String,
        kind: SubtaskKind,
        description: String,
        paramsJson: String? = null,
        stepPlanJson: String? = null,
        requiresApproval: Boolean = false,
        status: TaskStatus = TaskStatus.PENDING,
        llmModel: String? = null,
        llmProvider: String? = null,
        maxAttempts: Int = 25,
        agentInstanceId: String? = null
    ): Subtask {
        var lastError: Exception? = null
        repeat(maxAttempts) { attempt ->
            val nextIndex = (getMaxOrderIndex(taskId) ?: -1) + 1
            try {
                return create(
                    taskId = taskId,
                    orderIndex = nextIndex,
                    kind = kind,
                    description = description,
                    paramsJson = paramsJson,
                    stepPlanJson = stepPlanJson,
                    requiresApproval = requiresApproval,
                    status = status,
                    llmModel = llmModel,
                    llmProvider = llmProvider,
                    agentInstanceId = agentInstanceId
                )
            } catch (e: Exception) {
                if (!isOrderIndexConflict(e)) throw e
                lastError = e
                logger.warn {
                    "[SUBTASK_ORDER_RETRY] taskId=$taskId order_index=$nextIndex collided " +
                        "(attempt ${attempt + 1}/$maxAttempts) - parallel turns share the parent task; " +
                        "retrying with a fresh index"
                }
            }
        }
        throw IllegalStateException(
            "Failed to allocate a free order_index for taskId=$taskId after $maxAttempts attempts",
            lastError
        )
    }

    /**
     * True when the throwable (or one of its causes) is the order_index UNIQUE collision or a
     * transient SQLite write-lock - the two ways concurrent createNext calls interfere. Anything
     * else must propagate unchanged so real errors are never silently retried.
     */
    private fun isOrderIndexConflict(e: Throwable): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            val msg = cur.message?.lowercase() ?: ""
            if ("order_index" in msg || "uk_task_order" in msg ||
                "sqlite_busy" in msg || "database is locked" in msg || "database is busy" in msg
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    /**
     * Find subtask by ID
     */
    fun findById(id: String): Subtask? {
        return transaction {
            SubtasksTable.selectAll()
                .where { SubtasksTable.id eq id }
                .map { rowToSubtask(it) }
                .singleOrNull()
        }
    }

    /**
     * Find all subtasks for a task, ordered by orderIndex
     */
    fun findByTaskId(taskId: String): List<Subtask> {
        return transaction {
            SubtasksTable.selectAll()
                .where { SubtasksTable.taskId eq taskId }
                .orderBy(SubtasksTable.orderIndex to SortOrder.ASC)
                .map { rowToSubtask(it) }
        }
    }

    /**
     * The task's steps before [excludeId], newest first, at most [limit] (all when null), optionally
     * only of one [status] or of the given [kinds]. The large text columns are not read: `result`,
     * `summary`, `errorMessage`, `errorStacktrace` and `stepPlanJson` come back null.
     */
    fun findLatestSteps(
        taskId: String,
        excludeId: String,
        limit: Int? = null,
        status: TaskStatus? = null,
        kinds: Collection<SubtaskKind>? = null
    ): List<Subtask> {
        return transaction {
            val query = stepRows().where {
                var condition: Op<Boolean> = (SubtasksTable.taskId eq taskId) and (SubtasksTable.id neq excludeId)
                if (status != null) condition = condition and (SubtasksTable.status eq status)
                if (kinds != null) condition = condition and (SubtasksTable.kind inList kinds)
                condition
            }.orderBy(SubtasksTable.orderIndex to SortOrder.DESC)
            if (limit != null) query.limit(limit)
            query.map { rowToSubtask(it) }
        }
    }

    /**
     * The task's failed steps of any kind and its successful steps of [writeKinds]: what decides
     * whether a file the task wrote may still be read again. Large text columns are not read, as in
     * [findLatestSteps].
     */
    fun findFailuresAndSuccessfulWrites(taskId: String, writeKinds: Collection<SubtaskKind>): List<Subtask> {
        return transaction {
            stepRows()
                .where {
                    (SubtasksTable.taskId eq taskId) and (
                        (SubtasksTable.status eq TaskStatus.FAILED) or
                            ((SubtasksTable.status eq TaskStatus.SUCCESS) and (SubtasksTable.kind inList writeKinds))
                        )
                }
                .orderBy(SubtasksTable.orderIndex to SortOrder.ASC)
                .map { rowToSubtask(it) }
        }
    }

    private fun stepRows(): Query = SubtasksTable.select(
        SubtasksTable.columns - listOf(
            SubtasksTable.result,
            SubtasksTable.summary,
            SubtasksTable.errorMessage,
            SubtasksTable.errorStacktrace,
            SubtasksTable.stepPlanJson
        ).toSet()
    )

    /**
     * Find subtasks by status
     */
    fun findByStatus(taskId: String, status: TaskStatus): List<Subtask> {
        return transaction {
            SubtasksTable.selectAll()
                .where { (SubtasksTable.taskId eq taskId) and (SubtasksTable.status eq status) }
                .orderBy(SubtasksTable.orderIndex to SortOrder.ASC)
                .map { rowToSubtask(it) }
        }
    }

    /**
     * Find subtasks requiring approval
     */
    fun findPendingApproval(taskId: String): List<Subtask> {
        return transaction {
            SubtasksTable.selectAll()
                .where {
                    (SubtasksTable.taskId eq taskId) and
                    (SubtasksTable.approvalStatus eq ApprovalStatus.PENDING_APPROVAL)
                }
                .orderBy(SubtasksTable.orderIndex to SortOrder.ASC)
                .map { rowToSubtask(it) }
        }
    }

    /**
     * Update subtask status
     */
    fun updateStatus(id: String, status: TaskStatus): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq id }) {
                it[SubtasksTable.status] = status
                it[updatedAt] = System.currentTimeMillis()

                when (status) {
                    TaskStatus.RUNNING -> it[startedAt] = System.currentTimeMillis()
                    TaskStatus.SUCCESS, TaskStatus.FAILED, TaskStatus.CANCELED ->
                        it[completedAt] = System.currentTimeMillis()
                    else -> {}
                }
            }

            logger.info { "Updated subtask status: id=$id, status=$status" }
            findById(id)
        }
    }

    /**
     * Update subtask approval status
     */
    fun updateApprovalStatus(id: String, approvalStatus: ApprovalStatus): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq id }) {
                it[SubtasksTable.approvalStatus] = approvalStatus
                it[updatedAt] = System.currentTimeMillis()

                if (approvalStatus == ApprovalStatus.APPROVED) {
                    it[approvedAt] = System.currentTimeMillis()
                }
            }

            logger.info { "Updated subtask approval: id=$id, approvalStatus=$approvalStatus" }
            findById(id)
        }
    }

    /**
     * Record who let a tool call run (or that it was refused): [ApprovalStatus.APPROVED] for a
     * person, [ApprovalStatus.AUTO_APPROVED] for a rule, [ApprovalStatus.SKIPPED] for a refusal.
     * [decidedAt] is stored as the approval time for both kinds of approval.
     */
    fun recordApproval(id: String, approvalStatus: ApprovalStatus, decidedAt: Long = System.currentTimeMillis()): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq id }) {
                it[requiresApproval] = true
                it[SubtasksTable.approvalStatus] = approvalStatus
                it[approvedAt] = if (approvalStatus == ApprovalStatus.APPROVED || approvalStatus == ApprovalStatus.AUTO_APPROVED) decidedAt else null
                it[updatedAt] = System.currentTimeMillis()
            }
            findById(id)
        }
    }

    /**
     * The arguments (JSON) of the calls of [kinds] that a person approved in the tasks of
     * [projectId] at or after [since], newest first, at most [limit]. Calls let through by a rule
     * are AUTO_APPROVED and are not returned.
     */
    fun findPersonApprovedParams(projectId: String, kinds: Set<SubtaskKind>, since: Long, limit: Int): List<String> {
        if (kinds.isEmpty() || limit <= 0) return emptyList()
        return transaction {
            SubtasksTable
                .innerJoin(TasksTable, { SubtasksTable.taskId }, { TasksTable.id })
                .selectAll()
                .where {
                    (TasksTable.projectId eq projectId) and
                        (SubtasksTable.approvalStatus eq ApprovalStatus.APPROVED) and
                        (SubtasksTable.kind inList kinds) and
                        (SubtasksTable.approvedAt greaterEq since)
                }
                .orderBy(SubtasksTable.approvedAt to SortOrder.DESC)
                .limit(limit)
                .mapNotNull { it[SubtasksTable.paramsJson] }
        }
    }

    /**
     * Update subtask step plan
     */
    fun updateStepPlan(id: String, stepPlanJson: String): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq id }) {
                it[SubtasksTable.stepPlanJson] = stepPlanJson
                it[updatedAt] = System.currentTimeMillis()
            }

            logger.info { "Updated subtask step plan: id=$id" }
            findById(id)
        }
    }

    /**
     * Update subtask execution result
     */
    fun updateResult(
        id: String,
        result: String?,
        summary: String? = null,
        errorMessage: String? = null,
        errorStacktrace: String? = null
    ): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq id }) {
                // A summary that only repeats the result is not stored a second time.
                val repeatsResult = summary != null && summary == result
                it[SubtasksTable.result] = result
                it[SubtasksTable.summary] = if (repeatsResult) null else summary
                it[SubtasksTable.summaryIsResult] = repeatsResult
                it[SubtasksTable.errorMessage] = errorMessage
                it[SubtasksTable.errorStacktrace] = errorStacktrace
                it[updatedAt] = System.currentTimeMillis()
            }

            findById(id)
        }
    }

    /**
     * Update LLM metrics
     * Simpler version that only updates tokens, cost, and latency
     */
    fun updateMetrics(
        subtaskId: String,
        inputTokens: Int,
        outputTokens: Int,
        costUsd: Double,
        latencyMs: Int
    ): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq subtaskId }) {
                it[SubtasksTable.inputTokens] = inputTokens
                it[SubtasksTable.outputTokens] = outputTokens
                it[SubtasksTable.costUsd] = costUsd
                it[SubtasksTable.latencyMs] = latencyMs
                it[updatedAt] = System.currentTimeMillis()
            }

            logger.info { "Updated subtask metrics: id=$subtaskId, tokens=$inputTokens/$outputTokens, cost=$costUsd" }
            findById(subtaskId)
        }
    }

    /**
     * Accumulate LLM metrics on a subtask. Safe for tools that issue multiple LLM
     * calls in one subtask — each call adds to existing tokens/cost/latency. Model
     * and provider are set on first call only (preserve the originating model).
     */
    fun incrementLlmMetrics(
        id: String,
        llmModel: String?,
        llmProvider: String?,
        inputTokens: Int,
        outputTokens: Int,
        costUsd: Double,
        latencyMs: Int
    ): Subtask? {
        return transaction {
            // Read only to decide the set-once model/provider fields; the numeric
            // metrics use atomic in-database increments to avoid losing updates
            // when multiple LLM calls finish concurrently.
            val existing = findById(id) ?: return@transaction null

            SubtasksTable.update({ SubtasksTable.id eq id }) {
                if (existing.llmModel.isNullOrBlank() && llmModel != null) {
                    it[SubtasksTable.llmModel] = llmModel
                }
                if (existing.llmProvider.isNullOrBlank() && llmProvider != null) {
                    it[SubtasksTable.llmProvider] = llmProvider
                }
                with(SqlExpressionBuilder) {
                    it[SubtasksTable.inputTokens] = SubtasksTable.inputTokens + inputTokens
                    it[SubtasksTable.outputTokens] = SubtasksTable.outputTokens + outputTokens
                    it[SubtasksTable.costUsd] = SubtasksTable.costUsd + costUsd
                    it[SubtasksTable.latencyMs] = SubtasksTable.latencyMs + latencyMs
                }
                it[updatedAt] = System.currentTimeMillis()
            }

            logger.info { "Incremented subtask LLM metrics: id=$id, +$inputTokens/$outputTokens tokens, +\$${"%.6f".format(costUsd)}, +${latencyMs}ms" }
            findById(id)
        }
    }

    /**
     * Link snapshot to subtask (before write operation)
     */
    fun linkSnapshot(id: String, snapshotId: String): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq id }) {
                it[snapshotIdBeforeWrite] = snapshotId
                it[updatedAt] = System.currentTimeMillis()
            }

            logger.info { "Linked snapshot to subtask: id=$id, snapshotId=$snapshotId" }
            findById(id)
        }
    }

    /**
     * Update orderIndex for a subtask (for reordering)
     */
    fun updateOrderIndex(id: String, newOrderIndex: Int): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq id }) {
                it[orderIndex] = newOrderIndex
                it[updatedAt] = System.currentTimeMillis()
            }

            logger.info { "Updated subtask orderIndex: id=$id, newOrderIndex=$newOrderIndex" }
            findById(id)
        }
    }

    /**
     * Atomically shift existing subtasks and create a new one.
     * This prevents UNIQUE constraint violations when inserting in the middle of a plan.
     *
     * All operations happen in a single transaction:
     * 1. Shift all subtasks with orderIndex >= insertAt by +1 (from highest to lowest)
     * 2. Create new subtask at insertAt
     */
    fun createWithShift(
        taskId: String,
        insertAt: Int,
        kind: SubtaskKind,
        description: String,
        paramsJson: String? = null,
        stepPlanJson: String? = null,
        requiresApproval: Boolean = false,
        status: TaskStatus = TaskStatus.PENDING,
        llmModel: String? = null,
        llmProvider: String? = null
    ): Subtask {
        return transaction {
            // Step 1: Find all subtasks that need to be shifted
            val subtasksToShift = SubtasksTable.selectAll()
                .where { (SubtasksTable.taskId eq taskId) and (SubtasksTable.orderIndex greaterEq insertAt) }
                .orderBy(SubtasksTable.orderIndex, SortOrder.DESC)  // Process from highest to lowest to avoid conflicts
                .map { it[SubtasksTable.id] to it[SubtasksTable.orderIndex] }

            // Step 2: Shift each subtask by +1 (from highest to lowest)
            for ((subtaskId, currentIndex) in subtasksToShift) {
                SubtasksTable.update({ SubtasksTable.id eq subtaskId }) {
                    it[orderIndex] = currentIndex + 1
                    it[updatedAt] = System.currentTimeMillis()
                }
            }

            if (subtasksToShift.isNotEmpty()) {
                logger.info { "Shifted ${subtasksToShift.size} subtasks to make room at index $insertAt" }
            }

            // Step 3: Create new subtask at the target index
            val newSubtaskId = SubtasksTable.insert {
                it[SubtasksTable.taskId] = taskId
                it[orderIndex] = insertAt
                it[SubtasksTable.kind] = kind
                it[SubtasksTable.status] = status
                it[SubtasksTable.description] = description
                it[SubtasksTable.paramsJson] = paramsJson
                it[SubtasksTable.stepPlanJson] = stepPlanJson
                it[SubtasksTable.requiresApproval] = requiresApproval
                it[approvalStatus] = if (requiresApproval) ApprovalStatus.PENDING_APPROVAL else ApprovalStatus.NOT_REQUIRED
                it[SubtasksTable.llmModel] = llmModel
                it[SubtasksTable.llmProvider] = llmProvider
            } get SubtasksTable.id

            logger.info { "Created subtask atomically: id=$newSubtaskId, taskId=$taskId, insertAt=$insertAt, kind=$kind" }

            findById(newSubtaskId) ?: throw IllegalStateException("Failed to retrieve created subtask")
        }
    }

    /**
     * Delete subtask by ID
     */
    fun delete(id: String): Boolean {
        return transaction {
            keepOutputInMessages(SubtasksTable.id eq id)
            val deleted = SubtasksTable.deleteWhere { SubtasksTable.id eq id }
            if (deleted > 0) {
                logger.info { "Deleted subtask: id=$id" }
                true
            } else {
                false
            }
        }
    }

    /**
     * Delete all subtasks for a task
     */
    fun deleteByTaskId(taskId: String): Int {
        return transaction {
            keepOutputInMessages(SubtasksTable.taskId eq taskId)
            val deleted = SubtasksTable.deleteWhere { SubtasksTable.taskId eq taskId }
            logger.info { "Deleted $deleted subtasks for task: taskId=$taskId" }
            deleted
        }
    }

    /**
     * Delete the task's subtasks created at or after [fromCreatedAt] (epoch ms): the steps of the
     * turns a rewind removes, while earlier turns keep theirs.
     */
    fun deleteByTaskIdFrom(taskId: String, fromCreatedAt: Long): Int {
        return transaction {
            keepOutputInMessages((SubtasksTable.taskId eq taskId) and (SubtasksTable.createdAt greaterEq fromCreatedAt))
            val deleted = SubtasksTable.deleteWhere {
                (SubtasksTable.taskId eq taskId) and (SubtasksTable.createdAt greaterEq fromCreatedAt)
            }
            logger.info { "Deleted $deleted subtasks from $fromCreatedAt for task: taskId=$taskId" }
            deleted
        }
    }

    /**
     * A tool message keeps its full output only as a pointer to its subtask's [SubtasksTable.result]
     * (see `ChatMessageRepository`). Before subtasks go while their messages may stay, the output is
     * written back into those messages so the conversation still shows it.
     */
    private fun keepOutputInMessages(subtasks: Op<Boolean>) {
        val ids = SubtasksTable.select(SubtasksTable.id).where { subtasks and SubtasksTable.result.isNotNull() }
            .map { it[SubtasksTable.id] }
        ids.chunked(500).forEach { window ->
            ChatMessagesTable.update({ (ChatMessagesTable.subtaskId inList window) and ChatMessagesTable.rawOutput.isNull() }) {
                it[ChatMessagesTable.rawOutput] = wrapAsExpression<String>(
                    SubtasksTable.select(SubtasksTable.result).where { SubtasksTable.id eq ChatMessagesTable.subtaskId }
                )
            }
        }
    }

    /**
     * Delete all PENDING and PLANNED subtasks for a task
     */
    fun deletePendingByTaskId(taskId: String): Int {
        return transaction {
            val deleted = SubtasksTable.deleteWhere {
                (SubtasksTable.taskId eq taskId) and
                ((status eq TaskStatus.PENDING) or (status eq TaskStatus.PLANNED))
            }
            logger.info { "Deleted $deleted pending/planned subtasks for task: taskId=$taskId" }
            deleted
        }
    }

    /**
     * Count subtasks for a task
     */
    fun countByTaskId(taskId: String): Long {
        return transaction {
            SubtasksTable.selectAll()
                .where { SubtasksTable.taskId eq taskId }
                .count()
        }
    }

    /**
     * Get maximum order_index for a task
     * Returns null if no subtasks exist for this task
     */
    fun getMaxOrderIndex(taskId: String): Int? {
        return transaction {
            SubtasksTable.select(SubtasksTable.orderIndex)
                .where { SubtasksTable.taskId eq taskId }
                .maxOfOrNull { it[SubtasksTable.orderIndex] }
        }
    }

    /**
     * Update subtask summary (LLM-generated summary)
     */
    fun updateSummary(id: String, summary: String): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq id }) {
                it[SubtasksTable.summary] = summary
                it[SubtasksTable.summaryIsResult] = false
                it[updatedAt] = System.currentTimeMillis()
            }

            logger.info { "Updated subtask summary: id=$id" }
            findById(id)
        }
    }

    /**
     * Update subtask description and params.
     */
    fun update(
        id: String,
        description: String? = null,
        paramsJson: String? = null
    ): Subtask? {
        return transaction {
            SubtasksTable.update({ SubtasksTable.id eq id }) {
                if (description != null) {
                    it[SubtasksTable.description] = description
                }
                if (paramsJson != null) {
                    it[SubtasksTable.paramsJson] = paramsJson
                }
                it[updatedAt] = System.currentTimeMillis()
            }

            logger.info { "Updated subtask: id=$id" }
            findById(id)
        }
    }

    /**
     * Map database row to Subtask data class
     */
    private fun rowToSubtask(row: ResultRow): Subtask {
        return Subtask(
            id = row[SubtasksTable.id],
            taskId = row[SubtasksTable.taskId],
            orderIndex = row[SubtasksTable.orderIndex],
            kind = row[SubtasksTable.kind],
            status = row[SubtasksTable.status],
            description = row[SubtasksTable.description],
            paramsJson = row[SubtasksTable.paramsJson],
            stepPlanJson = row.getOrNull(SubtasksTable.stepPlanJson),
            summary = if (row[SubtasksTable.summaryIsResult]) row.getOrNull(SubtasksTable.result) else row.getOrNull(SubtasksTable.summary),
            requiresApproval = row[SubtasksTable.requiresApproval],
            approvalStatus = row[SubtasksTable.approvalStatus],
            approvedAt = row[SubtasksTable.approvedAt],
            result = row.getOrNull(SubtasksTable.result),
            errorMessage = row.getOrNull(SubtasksTable.errorMessage),
            errorStacktrace = row.getOrNull(SubtasksTable.errorStacktrace),
            llmModel = row[SubtasksTable.llmModel],
            llmProvider = row[SubtasksTable.llmProvider],
            inputTokens = row[SubtasksTable.inputTokens],
            outputTokens = row[SubtasksTable.outputTokens],
            costUsd = row[SubtasksTable.costUsd],
            latencyMs = row[SubtasksTable.latencyMs],
            snapshotIdBeforeWrite = row[SubtasksTable.snapshotIdBeforeWrite],
            createdAt = row[SubtasksTable.createdAt],
            updatedAt = row[SubtasksTable.updatedAt],
            startedAt = row[SubtasksTable.startedAt],
            completedAt = row[SubtasksTable.completedAt],
            agentInstanceId = row[SubtasksTable.agentInstanceId]
        )
    }
}
