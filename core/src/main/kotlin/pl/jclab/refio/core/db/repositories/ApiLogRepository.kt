package pl.jclab.refio.core.db.repositories

import pl.jclab.refio.core.db.*
import pl.jclab.refio.core.logging.dualLogger
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greaterEq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.transactions.transaction

private val logger = dualLogger("ApiLogRepository")

/**
 * Repository for ApiLog database operations
 * Manages complete LLM API call history with secret redaction
 */
class ApiLogRepository {

    private companion object {
        val SUMMARY_COLUMNS = ApiLogsTable.columns - setOf(ApiLogsTable.requestPayload, ApiLogsTable.responsePayload)
    }

    /**
     * Create a new API log entry
     */
    fun create(
        taskId: String? = null,  // Nullable for tool-level calls without task context
        subtaskId: String? = null,
        provider: String,
        model: String,
        endpoint: String,
        source: String? = null,
        requestPayload: String,
        responsePayload: String? = null,
        httpStatus: Int? = null,
        inputTokens: Int = 0,
        outputTokens: Int = 0,
        costUsd: Double = 0.0,
        latencyMs: Int = 0,
        errorMessage: String? = null,
        errorType: String? = null
    ): ApiLog {
        // Redaction scans the whole request and answer, so it is done before the write lock is taken.
        val safeEndpoint = pl.jclab.refio.core.security.SecureLogger.redact(endpoint)
        val safeRequestPayload = pl.jclab.refio.core.security.SecureLogger.redact(requestPayload)
        val safeResponsePayload = responsePayload?.let { pl.jclab.refio.core.security.SecureLogger.redact(it) }
        val safeErrorMessage = errorMessage?.let { pl.jclab.refio.core.security.SecureLogger.redact(it) }

        return DatabaseFactory.writeTransaction {
            val inserted = ApiLogsTable.insert {
                it[ApiLogsTable.taskId] = taskId
                it[ApiLogsTable.subtaskId] = subtaskId
                it[ApiLogsTable.provider] = provider
                it[ApiLogsTable.model] = model
                it[ApiLogsTable.endpoint] = safeEndpoint
                it[requestSource] = source
                it[ApiLogsTable.requestPayload] = safeRequestPayload
                it[ApiLogsTable.responsePayload] = safeResponsePayload
                it[ApiLogsTable.httpStatus] = httpStatus
                it[ApiLogsTable.inputTokens] = inputTokens
                it[ApiLogsTable.outputTokens] = outputTokens
                it[ApiLogsTable.costUsd] = costUsd
                it[ApiLogsTable.latencyMs] = latencyMs
                it[ApiLogsTable.errorMessage] = safeErrorMessage
                it[ApiLogsTable.errorType] = errorType
            }
            val logId = inserted[ApiLogsTable.id]

            logger.info {
                "Created API log: id=$logId, provider=$provider, model=$model, " +
                "tokens=$inputTokens/$outputTokens, cost=$costUsd, latency=${latencyMs}ms"
            }

            ApiLog(
                id = logId,
                taskId = taskId,
                subtaskId = subtaskId,
                provider = provider,
                model = model,
                endpoint = safeEndpoint,
                requestSource = source,
                requestPayload = safeRequestPayload,
                responsePayload = safeResponsePayload,
                httpStatus = httpStatus,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                costUsd = costUsd,
                latencyMs = latencyMs,
                errorMessage = safeErrorMessage,
                errorType = errorType,
                createdAt = inserted[ApiLogsTable.createdAt]
            )
        }
    }

    /**
     * Find API log by ID
     */
    fun findById(id: String): ApiLog? {
        return transaction {
            ApiLogsTable.selectAll()
                .where { ApiLogsTable.id eq id }
                .map { rowToApiLog(it) }
                .singleOrNull()
        }
    }

    /**
     * Find all API logs for a task
     */
    fun findByTaskId(taskId: String): List<ApiLog> {
        return transaction {
            ApiLogsTable.selectAll()
                .where { ApiLogsTable.taskId eq taskId }
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .map { rowToApiLog(it) }
        }
    }

    /**
     * Find API logs for a specific subtask
     */
    fun findBySubtaskId(subtaskId: String): List<ApiLog> {
        return transaction {
            ApiLogsTable.selectAll()
                .where { ApiLogsTable.subtaskId eq subtaskId }
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .map { rowToApiLog(it) }
        }
    }

    /**
     * Find API logs by provider
     */
    fun findByProvider(taskId: String, provider: String): List<ApiLog> {
        return transaction {
            ApiLogsTable.selectAll()
                .where { (ApiLogsTable.taskId eq taskId) and (ApiLogsTable.provider eq provider) }
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .map { rowToApiLog(it) }
        }
    }

    /**
     * Find API logs with errors
     */
    fun findErrors(taskId: String): List<ApiLog> {
        return transaction {
            ApiLogsTable.selectAll()
                .where { (ApiLogsTable.taskId eq taskId) and ApiLogsTable.errorMessage.isNotNull() }
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .map { rowToApiLog(it) }
        }
    }

    /**
     * Calculate total cost for a task
     */
    fun calculateTotalCost(taskId: String): Double {
        return transaction {
            ApiLogsTable.select(ApiLogsTable.costUsd.sum())
                .where { ApiLogsTable.taskId eq taskId }
                .singleOrNull()?.get(ApiLogsTable.costUsd.sum()) ?: 0.0
        }
    }

    /**
     * Calculate total tokens for a task
     */
    fun calculateTotalTokens(taskId: String): Pair<Long, Long> {
        return transaction {
            val result = ApiLogsTable.select(
                ApiLogsTable.inputTokens.sum(),
                ApiLogsTable.outputTokens.sum()
            )
                .where { ApiLogsTable.taskId eq taskId }
                .singleOrNull()

            val inputTokens = result?.get(ApiLogsTable.inputTokens.sum())?.toLong() ?: 0L
            val outputTokens = result?.get(ApiLogsTable.outputTokens.sum())?.toLong() ?: 0L

            Pair(inputTokens, outputTokens)
        }
    }

    /**
     * Delete API log by ID
     */
    fun delete(id: String): Boolean {
        return transaction {
            val deleted = ApiLogsTable.deleteWhere { ApiLogsTable.id eq id }
            deleted > 0
        }
    }

    /** Deletes API logs written before [cutoffMs], [batchSize] rows per transaction. Returns how many went. */
    fun deleteOlderThan(cutoffMs: Long, batchSize: Int): Int {
        var total = 0
        // Short transactions: the IDE and the CLI share this database, and one long delete would
        // hold the write lock while a turn waits to log its next call.
        while (true) {
            val deleted = transaction {
                val ids = ApiLogsTable.select(ApiLogsTable.id)
                    .where { ApiLogsTable.createdAt less cutoffMs }
                    .limit(batchSize)
                    .map { it[ApiLogsTable.id] }
                if (ids.isEmpty()) 0 else ApiLogsTable.deleteWhere { ApiLogsTable.id inList ids }
            }
            total += deleted
            if (deleted < batchSize) {
                return total
            }
        }
    }

    /**
     * Delete all API logs for a task
     */
    fun deleteByTaskId(taskId: String): Int {
        return transaction {
            val deleted = ApiLogsTable.deleteWhere { ApiLogsTable.taskId eq taskId }
            logger.info { "Deleted $deleted API logs for task: taskId=$taskId" }
            deleted
        }
    }

    /** Delete a task's API logs created at or after [fromMillis]. */
    fun deleteByTaskIdFrom(taskId: String, fromMillis: Long): Int {
        return transaction {
            val deleted = ApiLogsTable.deleteWhere { (ApiLogsTable.taskId eq taskId) and (ApiLogsTable.createdAt greaterEq fromMillis) }
            logger.info { "Deleted $deleted API logs from $fromMillis: taskId=$taskId" }
            deleted
        }
    }

    /**
     * Count API logs for a task
     */
    fun countByTaskId(taskId: String): Long {
        return transaction {
            ApiLogsTable.selectAll()
                .where { ApiLogsTable.taskId eq taskId }
                .count()
        }
    }

    /**
     * Get recent API logs globally (across all tasks)
     */
    fun getRecentLogs(limit: Int = 10): List<ApiLog> {
        return transaction {
            ApiLogsTable.selectAll()
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .limit(limit)
                .map { rowToApiLog(it) }
        }
    }

    /** [getRecentLogs] without the request and response payloads, for listings that do not show them. */
    fun getRecentLogSummaries(limit: Int): List<ApiLogSummary> {
        return transaction {
            ApiLogsTable.select(SUMMARY_COLUMNS)
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .limit(limit)
                .map { rowToSummary(it) }
        }
    }

    /** [findByTaskId] without the request and response payloads. */
    fun findSummariesByTaskId(taskId: String): List<ApiLogSummary> {
        return transaction {
            ApiLogsTable.select(SUMMARY_COLUMNS)
                .where { ApiLogsTable.taskId eq taskId }
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .map { rowToSummary(it) }
        }
    }

    /** Provider and model of the oldest logged call of a task, or null when it logged none. */
    fun findFirstModelUsed(taskId: String): Pair<String, String>? {
        return transaction {
            ApiLogsTable.select(ApiLogsTable.provider, ApiLogsTable.model)
                .where { ApiLogsTable.taskId eq taskId }
                .orderBy(ApiLogsTable.createdAt to SortOrder.ASC)
                .limit(1)
                .map { it[ApiLogsTable.provider] to it[ApiLogsTable.model] }
                .singleOrNull()
        }
    }

    /**
     * Get global statistics for all API calls
     */
    fun getGlobalStatistics(): ApiLogStatistics {
        return transaction {
            val result = ApiLogsTable.select(
                ApiLogsTable.id.count(),
                ApiLogsTable.inputTokens.sum(),
                ApiLogsTable.outputTokens.sum(),
                ApiLogsTable.costUsd.sum(),
                ApiLogsTable.latencyMs.avg()
            ).singleOrNull()

            val totalCalls = result?.get(ApiLogsTable.id.count()) ?: 0L
            val totalInputTokens = result?.get(ApiLogsTable.inputTokens.sum())?.toLong() ?: 0L
            val totalOutputTokens = result?.get(ApiLogsTable.outputTokens.sum())?.toLong() ?: 0L
            val totalCost = result?.get(ApiLogsTable.costUsd.sum()) ?: 0.0
            val avgLatency = result?.get(ApiLogsTable.latencyMs.avg())?.toInt() ?: 0

            val errorCount = ApiLogsTable.selectAll()
                .where { ApiLogsTable.errorMessage.isNotNull() }
                .count()

            ApiLogStatistics(
                totalCalls = totalCalls,
                totalInputTokens = totalInputTokens,
                totalOutputTokens = totalOutputTokens,
                totalCost = totalCost,
                avgLatencyMs = avgLatency,
                errorCount = errorCount
            )
        }
    }

    /**
     * Delete all API logs
     */
    fun deleteAll(): Int {
        return transaction {
            val deleted = ApiLogsTable.deleteAll()
            logger.info { "Deleted all API logs: count=$deleted" }
            deleted
        }
    }

    /**
     * Find API logs by provider globally (not limited to task)
     */
    fun findByProviderGlobal(provider: String, limit: Int = 50): List<ApiLog> {
        return transaction {
            ApiLogsTable.selectAll()
                .where { ApiLogsTable.provider eq provider }
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .limit(limit)
                .map { rowToApiLog(it) }
        }
    }

    /**
     * Find API logs by model globally (not limited to task)
     */
    fun findByModelGlobal(model: String, limit: Int = 50): List<ApiLog> {
        return transaction {
            ApiLogsTable.selectAll()
                .where { ApiLogsTable.model eq model }
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .limit(limit)
                .map { rowToApiLog(it) }
        }
    }

    /**
     * Find API logs by source globally (not limited to task)
     */
    fun findBySourceGlobal(source: String, limit: Int = 50): List<ApiLog> {
        return transaction {
            ApiLogsTable.selectAll()
                .where { ApiLogsTable.requestSource eq source }
                .orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .limit(limit)
                .map { rowToApiLog(it) }
        }
    }

    /**
     * Find API logs with multiple filters
     */
    fun findFiltered(
        provider: String? = null,
        model: String? = null,
        source: String? = null,
        limit: Int = 50
    ): List<ApiLog> {
        return transaction {
            var query = ApiLogsTable.selectAll()

            if (provider != null) {
                query = query.andWhere { ApiLogsTable.provider eq provider }
            }
            if (model != null) {
                query = query.andWhere { ApiLogsTable.model eq model }
            }
            if (source != null) {
                query = query.andWhere { ApiLogsTable.requestSource eq source }
            }

            query.orderBy(ApiLogsTable.createdAt to SortOrder.DESC)
                .limit(limit)
                .map { rowToApiLog(it) }
        }
    }

    /**
     * Get distinct providers
     */
    fun getDistinctProviders(): List<String> {
        return transaction {
            ApiLogsTable.select(ApiLogsTable.provider)
                .withDistinct()
                .mapNotNull { it[ApiLogsTable.provider] }
                .sorted()
        }
    }

    /**
     * Get distinct models
     */
    fun getDistinctModels(): List<String> {
        return transaction {
            ApiLogsTable.select(ApiLogsTable.model)
                .withDistinct()
                .mapNotNull { it[ApiLogsTable.model] }
                .sorted()
        }
    }

    /**
     * Get distinct sources
     */
    fun getDistinctSources(): List<String> {
        return transaction {
            ApiLogsTable.select(ApiLogsTable.requestSource)
                .withDistinct()
                .mapNotNull { it[ApiLogsTable.requestSource] }
                .filterNotNull()
                .sorted()
        }
    }

    private fun rowToSummary(row: ResultRow) = ApiLogSummary(
        id = row[ApiLogsTable.id],
        taskId = row[ApiLogsTable.taskId],
        subtaskId = row[ApiLogsTable.subtaskId],
        provider = row[ApiLogsTable.provider],
        model = row[ApiLogsTable.model],
        endpoint = row[ApiLogsTable.endpoint],
        requestSource = row[ApiLogsTable.requestSource],
        httpStatus = row[ApiLogsTable.httpStatus],
        inputTokens = row[ApiLogsTable.inputTokens],
        outputTokens = row[ApiLogsTable.outputTokens],
        costUsd = row[ApiLogsTable.costUsd],
        latencyMs = row[ApiLogsTable.latencyMs],
        errorMessage = row[ApiLogsTable.errorMessage],
        errorType = row[ApiLogsTable.errorType],
        createdAt = row[ApiLogsTable.createdAt]
    )

    /**
     * Map database row to ApiLog data class
     */
    private fun rowToApiLog(row: ResultRow): ApiLog {
        return ApiLog(
            id = row[ApiLogsTable.id],
            taskId = row[ApiLogsTable.taskId],
            subtaskId = row[ApiLogsTable.subtaskId],
            provider = row[ApiLogsTable.provider],
            model = row[ApiLogsTable.model],
            endpoint = row[ApiLogsTable.endpoint],
            requestSource = row[ApiLogsTable.requestSource],
            requestPayload = row[ApiLogsTable.requestPayload],
            responsePayload = row[ApiLogsTable.responsePayload],
            httpStatus = row[ApiLogsTable.httpStatus],
            inputTokens = row[ApiLogsTable.inputTokens],
            outputTokens = row[ApiLogsTable.outputTokens],
            costUsd = row[ApiLogsTable.costUsd],
            latencyMs = row[ApiLogsTable.latencyMs],
            errorMessage = row[ApiLogsTable.errorMessage],
            errorType = row[ApiLogsTable.errorType],
            createdAt = row[ApiLogsTable.createdAt]
        )
    }
}
