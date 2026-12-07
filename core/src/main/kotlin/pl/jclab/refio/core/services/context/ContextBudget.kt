package pl.jclab.refio.core.services.context

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Cached stable context layer — invalidated only on project file change.
 */
data class StableContextCache(
    val content: String,
    val tokensUsed: Int,
    val contextVersion: Long,
    val cachedAt: Long = System.currentTimeMillis(),
    val sectionUsage: Map<ContextSection, Int> = emptyMap(),
    val traceRecords: List<pl.jclab.refio.core.services.turn.ContextSectionRecord> = emptyList()
)

/**
 * Manages context layer caching across turns.
 * - STABLE layer: cached, invalidated on project file change (not per-turn)
 * - Tool descriptions: cached, invalidated on permission change
 */
class ContextLayerCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private val stableCache = ConcurrentHashMap<String, StableContextCache>()
    private val toolDescriptionsCache = ConcurrentHashMap<String, Pair<String, Long>>()
    private val contextVersionCounter = AtomicLong(0)

    fun getStableContext(taskId: String): StableContextCache? = stableCache[taskId]

    fun putStableContext(
        taskId: String,
        content: String,
        tokensUsed: Int,
        sectionUsage: Map<ContextSection, Int> = emptyMap(),
        traceRecords: List<pl.jclab.refio.core.services.turn.ContextSectionRecord> = emptyList()
    ) {
        if (stableCache.size >= maxEntries && !stableCache.containsKey(taskId)) {
            val oldestKey = stableCache.entries.minByOrNull { it.value.cachedAt }?.key
            if (oldestKey != null) stableCache.remove(oldestKey)
        }
        stableCache[taskId] = StableContextCache(
            content = content,
            tokensUsed = tokensUsed,
            contextVersion = contextVersionCounter.get(),
            sectionUsage = sectionUsage,
            traceRecords = traceRecords
        )
    }

    fun getToolDescriptions(taskId: String): String? {
        val (desc, version) = toolDescriptionsCache[taskId] ?: return null
        return if (version == contextVersionCounter.get()) desc else null
    }

    fun putToolDescriptions(taskId: String, descriptions: String) {
        if (toolDescriptionsCache.size >= maxEntries && !toolDescriptionsCache.containsKey(taskId)) {
            val oldestKey = toolDescriptionsCache.entries.minByOrNull { it.value.second }?.key
            if (oldestKey != null) toolDescriptionsCache.remove(oldestKey)
        }
        toolDescriptionsCache[taskId] = descriptions to contextVersionCounter.get()
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 64
    }

    fun invalidateStable(taskId: String) {
        stableCache.remove(taskId)
        contextVersionCounter.incrementAndGet()
    }

    fun invalidateAll() {
        stableCache.clear()
        toolDescriptionsCache.clear()
        contextVersionCounter.incrementAndGet()
    }

    fun currentContextVersion(): Long = contextVersionCounter.get()

    fun getContextStabilityPercent(taskId: String): Int {
        val cached = stableCache[taskId] ?: return 0
        return if (cached.contextVersion == contextVersionCounter.get()) 100 else 0
    }
}

/**
 * Token budget configuration for context building.
 */
data class ContextBudget(
    val totalTokens: Int,
    val sectionBudgets: Map<ContextSection, Int>
) {
    fun budgetFor(section: ContextSection): Int = sectionBudgets[section] ?: 0

    fun withOverrides(overrides: Map<ContextSection, Int>, totalTokensOverride: Int? = null): ContextBudget {
        val merged = sectionBudgets.toMutableMap().apply { putAll(overrides) }
        val total = totalTokensOverride ?: totalTokens
        return ContextBudget(
            totalTokens = total,
            sectionBudgets = normalizeBudgets(total, merged)
        )
    }

    fun redistributeUnused(actualUsage: Map<ContextSection, Int>): ContextBudget {
        // Only count slack from sections that actually reported usage; unrendered future
        // sections are absent from actualUsage and must not donate their own budget to themselves.
        val unused = actualUsage.entries.sumOf { (section, used) ->
            val budget = sectionBudgets[section] ?: 0
            max(0, budget - used)
        }

        if (unused <= 0) return this

        // Priority order — sections that get a share of recovered budget first.
        //
        // RECENT_WORK and WORKING_MEMORY are the top targets because they hold the
        // actual work history (tool outputs, prior decisions) and are the first to
        // truncate when space is tight. Giving them slack from under-used stable
        // sections (PROJECT_CONTEXT, REFERENCE) means a multi-turn agent session
        // gets to carry more of its own history forward. CONVERSATION comes next
        // (user-facing chat), then USER_CONTEXT as supplementary.
        //
        // Bug 2C fix: previously CONVERSATION was first and RECENT_WORK wasn't on
        // the list at all, so agent work history never benefited from budget slack.
        val priorities = listOf(
            ContextSection.RECENT_WORK,
            ContextSection.WORKING_MEMORY,
            ContextSection.CONVERSATION,
            ContextSection.USER_CONTEXT,
        )

        val redistributed = sectionBudgets.toMutableMap()
        var remaining = unused

        for (section in priorities) {
            val currentBudget = redistributed[section] ?: continue
            if (remaining <= 0) break
            val bonus = minOf(remaining, max(1, currentBudget / 2))
            redistributed[section] = currentBudget + bonus
            remaining -= bonus
        }

        return ContextBudget(totalTokens = totalTokens, sectionBudgets = redistributed)
    }

    companion object {
        // NOTE: SYSTEM_PROMPT and TOOL_DESCRIPTIONS are intentionally NOT here —
        // those sections are materialized by TurnPromptBuilder (system prompt) and
        // never go through ContextService section allocation. Reserving budget for
        // them here was a ghost allocation that stole space from RECENT_WORK and
        // CONVERSATION without bounding the actual system prompt size. The system
        // prompt's contribution is accounted for separately via PromptBudget.staticPrefixTokens.
        // PROJECT_INSTRUCTIONS needs a share of its own: a section missing here gets 0 and is
        // dropped whenever the small-window headroom is off, which took AGENTS.md and the rules out
        // of the first prompt of every session on windows above ~12k tokens.
        private val defaultBudgets = mapOf(
            ContextSection.WORKING_MEMORY to 3000,
            ContextSection.PROJECT_CONTEXT to 1500,
            ContextSection.PROJECT_INSTRUCTIONS to 3000,
            ContextSection.RECENT_WORK to 8000,
            ContextSection.USER_CONTEXT to 5000,
            ContextSection.CONVERSATION to 14000,
            ContextSection.REFERENCE to 2500
        )
        private val baselineTotalBudget = defaultBudgets.values.sum()

        fun forContextSize(
            contextSize: Int,
            inputRatio: Double = 0.85,
            overrides: Map<ContextSection, Int> = emptyMap(),
            totalTokensOverride: Int? = null,
            /**
             * Tokens already committed to the system prompt (system markdown + tool
             * descriptions + response contract + provider sections). Subtracted from the
             * available budget so dynamic sections (RECENT_WORK, CONVERSATION, ...) get
             * a realistic allocation — without this, an 18k system prompt with a 16k window
             * would still try to allocate 13k for sections, blowing past num_ctx.
             */
            staticPrefixTokens: Int = 0,
        ): ContextBudget {
            val rawInput = totalTokensOverride ?: (contextSize * inputRatio).toInt()
            val available = max(1, rawInput - staticPrefixTokens.coerceAtLeast(0))
            val base = scaleBudgetsForAvailableTokens(available)
            val merged = base.toMutableMap().apply { putAll(overrides) }
            return ContextBudget(
                totalTokens = available,
                sectionBudgets = normalizeBudgets(available, merged)
            )
        }

        private fun scaleBudgetsForAvailableTokens(availableTokens: Int): Map<ContextSection, Int> {
            if (availableTokens <= baselineTotalBudget) return defaultBudgets

            val scale = availableTokens.toDouble() / baselineTotalBudget.toDouble()
            return defaultBudgets.mapValues { (_, value) ->
                max(1, (value * scale).roundToInt())
            }
        }

        private fun normalizeBudgets(
            totalTokens: Int,
            budgets: Map<ContextSection, Int>
        ): Map<ContextSection, Int> {
            val sum = budgets.values.sum().coerceAtLeast(1)
            if (sum <= totalTokens) return budgets

            val scale = totalTokens.toDouble() / sum
            return budgets.mapValues { (_, value) ->
                max(1, (value * scale).toInt())
            }
        }
    }
}
