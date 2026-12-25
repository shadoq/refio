package pl.jclab.refio.core.services.turn

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.jclab.refio.core.api.TurnProfileOverrides
import pl.jclab.refio.core.db.ApprovalStatus
import pl.jclab.refio.core.db.ExecutionMode
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.Subtask
import pl.jclab.refio.core.services.TurnLoopConfig
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.TaskStatus
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.services.PermissionLevel
import pl.jclab.refio.core.services.SnapshotService
import pl.jclab.refio.core.services.ToolPermissionsService
import pl.jclab.refio.core.services.ToolResultData
import pl.jclab.refio.core.services.ToolResultSummary
import pl.jclab.refio.core.services.ToolExecutor
import pl.jclab.refio.core.services.ToolResultSummarizer
import pl.jclab.refio.core.services.context.ToolOutputFormatting
import pl.jclab.refio.core.services.WorkingMemoryIntegration
import pl.jclab.refio.core.services.ToolCall as CoreToolCall
import pl.jclab.refio.core.services.context.ContextTokenEstimator
import pl.jclab.refio.core.services.execution.unified.ExecutionEventListener
import pl.jclab.refio.core.services.monitoring.GlobalMetrics
import pl.jclab.refio.core.services.monitoring.OperationInfo
import pl.jclab.refio.core.debug.TurnFileWriteTracker
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolOrigin
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.tools.base.ToolResult
import pl.jclab.refio.core.tools.implementations.BatchTool
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.hooks.HookInput
import pl.jclab.refio.core.utils.GsonInstance.gson
import org.jetbrains.exposed.sql.transactions.transaction

private val logger = dualLogger("TurnToolExecutor")

/**
 * Executes tool calls with parallel/sequential strategy.
 * Handles subtask creation, result summarization, and snapshot management.
 */
class TurnToolExecutor(
    private val toolExecutor: ToolExecutor,
    private val toolRegistry: ToolRegistry,
    private val subtaskRepository: SubtaskRepository,
    private val toolResultSummarizer: ToolResultSummarizer,
    private val snapshotService: SnapshotService? = null,
    private val workingMemoryIntegration: WorkingMemoryIntegration? = null,
    private val taskRepository: TaskRepository? = null,
    private val chatMessageRepository: ChatMessageRepository? = null,
    private val approvalService: ToolApprovalService? = null,
    private val permissionsService: ToolPermissionsService? = null,
    private val hookService: pl.jclab.refio.core.services.hooks.HookService? = null,
    private val proposedChangeBuilder: ProposedChangeBuilder? = null,
    private val projectRoot: java.nio.file.Path? = null,
    private val configService: pl.jclab.refio.core.services.ConfigService? = null
) {
    /** Callback to update turn phase (set by AgentTurnLoop before each turn) */
    var turnStateUpdater: ((TurnPhase) -> Unit)? = null

    private val streamingToolNames = setOf("advance_code_editing", "multi_line_editor")

    // A single tool call should never take this long. Above it we emit a per-phase WARN so the
    // NEXT manual-test trace localizes the stall instead of guessing. Observed but unexplained:
    // ~120s read_file blocks (2 of 4 parallel reads) correlated with concurrent RAG indexing,
    // even though read_file makes no LLM call and ReadFileTool holds no locks. Observability only.
    private val slowToolWarnMs = 5_000L
    private val codingToolNames = setOf("advance_code_editing", "multi_line_editor")

    /** True for an invoke_subagent call that [SubagentConcurrencyPolicy] keeps out of a parallel batch. */
    private fun subagentRunsInOrder(toolCall: ToolCallData, mode: TaskMode): Boolean {
        if (!toolCall.name.equals("invoke_subagent", ignoreCase = true)) {
            return false
        }
        val invoker = toolRegistry.getTool(toolCall.name) as? pl.jclab.refio.core.tools.implementations.InvokeSubagentTool
            ?: return false
        val subagentName = TurnJsonUtils.parseJsonToMap(toolCall.arguments)["subagent_name"]?.toString()?.trim()
            ?: return false
        val shape = runCatching { invoker.runShape(subagentName) }.getOrNull() ?: return false
        val candidates = shape.allowedTools?.mapNotNull { toolRegistry.getTool(it) } ?: toolRegistry.getAllTools()
        val disallowed = shape.disallowedTools.orEmpty()
        val canWrite = candidates.any { it.mode != ToolMode.READ_ONLY && disallowed.none { name -> name.equals(it.name, ignoreCase = true) } }
        val parallel = SubagentConcurrencyPolicy.canRunInParallel(
            definitionHasWriteTools = canWrite,
            mode = mode,
            provider = shape.provider,
            ollamaMaxConcurrent = pl.jclab.refio.core.services.OllamaRequestGate.maxConcurrentPerEndpoint
        )
        if (!parallel) {
            logger.info { "[PARALLEL] invoke_subagent '$subagentName' runs in order (writes=$canWrite, provider=${shape.provider})" }
        }
        return !parallel
    }

    private fun isDelegationTool(name: String): Boolean =
        name.equals("invoke_subagent", ignoreCase = true) ||
        name.equals("delegate_to_strong_model", ignoreCase = true)

    /**
     * Detect whether the current tool call repeats a recent one with identical
     * arguments. Emits an in-band nudge that ships WITH the tool result so the
     * agent sees the warning on the next turn without a separate system message.
     *
     * Strategy: compare against the previous 3 SUCCESS subtasks of the same task.
     * We use exact string equality on `paramsJson`, which is safe because both
     * the current call and the stored subtask serialise arguments through the
     * same Gson instance — so identical args produce identical JSON.
     *
     * Returns null when no repeat is detected; the caller drops the nudge from
     * `outputWithWarnings` in that case.
     */
    private fun buildRepeatedCallNudge(
        taskId: String,
        currentSubtaskId: String,
        toolName: String,
        argumentsJson: String
    ): String? {
        // `think`, `memory` and similar reflective tools are expected to be called
        // repeatedly with similar args. Nudging on those would be noise.
        val noisyTools = setOf("think", "memory", "tasks")
        if (toolName in noisyTools) return null
        if (argumentsJson.isBlank()) return null

        val recent = try {
            transaction { subtaskRepository.findByTaskId(taskId) }
                .asReversed()
                .asSequence()
                .filter { it.id != currentSubtaskId }
                .filter { it.status == TaskStatus.SUCCESS }
                .take(3)
                .toList()
        } catch (e: Exception) {
            logger.debug { "[REPEATED_CALL_NUDGE] query failed, skipping: ${e.message}" }
            return null
        }

        val match = recent.firstOrNull {
            it.kind.name.equals(toolName, ignoreCase = true) &&
                it.paramsJson == argumentsJson
        } ?: return null

        logger.info {
            "[REPEATED_CALL] tool=$toolName taskId=$taskId currentSubtask=$currentSubtaskId " +
                "matchesPriorSubtask=${match.id} orderIndex=${match.orderIndex}"
        }

        return buildString {
            appendLine("[⚠ progressive hint — possible loop]")
            appendLine("You just ran `$toolName` with arguments identical to a prior successful call in this task (subtask ${match.id}).")
            appendLine("If the previous result did not advance the task, repeating it will not help either.")
            appendLine("Options: (1) change the arguments materially, (2) try a different tool — see <tool_selection> for alternatives, (3) if stuck on the same problem for 3+ attempts, call `delegate_to_strong_model` with a concrete summary of what failed, or (4) ask the user with `ask_user` when the goal itself is ambiguous.")
        }.trim()
    }

    /**
     * When an edit tool keeps FAILING on the same file, the model is usually thrashing - rewriting
     * the whole file again and again with a slightly different approach instead of stepping back.
     * That burns turns and inflates context with dead diffs. After [REPEATED_FAILED_EDIT_THRESHOLD]+
     * prior failed edits of the same path, nudge it to change tactics. Counts FAILED subtasks only
     * (success/noop are handled by other guards), so legitimate iterative editing is not flagged.
     */
    private fun buildRepeatedFileEditNudge(
        taskId: String,
        currentSubtaskId: String,
        toolName: String,
        argumentsJson: String
    ): String? {
        if (toolName !in codingToolNames) return null
        val path = extractEditPath(argumentsJson) ?: return null

        val priorFailedEdits = try {
            transaction { subtaskRepository.findByTaskId(taskId) }
                .asSequence()
                .filter { it.id != currentSubtaskId }
                .filter { it.status == TaskStatus.FAILED }
                .filter { sub -> codingToolNames.any { it.equals(sub.kind.name, ignoreCase = true) } }
                .filter { extractEditPath(it.paramsJson.orEmpty()) == path }
                .take(5)
                .count()
        } catch (e: Exception) {
            logger.debug { "[REPEATED_EDIT_NUDGE] query failed, skipping: ${e.message}" }
            return null
        }

        val nudge = repeatedFailedEditNudgeText(path, priorFailedEdits) ?: return null
        logger.info {
            "[REPEATED_FAILED_EDIT] tool=$toolName path=$path taskId=$taskId priorFailures=$priorFailedEdits"
        }
        return nudge
    }

    /**
     * When `run_code` / `run_terminal_command` keep failing back-to-back (syntax errors, non-zero
     * exit), the model is usually re-running a slightly different version of the same broken script
     * instead of shrinking the problem. After [REPEATED_EXEC_FAILURE_THRESHOLD]+ consecutive failed
     * runs of execution tools, nudge it to isolate the failure and build up in small steps.
     * Counts only the trailing run of FAILED execution subtasks - a success in between resets it.
     */
    private fun buildRepeatedExecFailureNudge(
        taskId: String,
        currentSubtaskId: String,
        toolName: String
    ): String? {
        if (toolName !in EXECUTION_TOOL_NAMES) return null

        val priorConsecutiveFailures = try {
            transaction { subtaskRepository.findByTaskId(taskId) }
                .asReversed()
                .asSequence()
                .filter { it.id != currentSubtaskId }
                .filter { sub -> EXECUTION_TOOL_NAMES.any { it.equals(sub.kind.name, ignoreCase = true) } }
                .take(6)
                .takeWhile { it.status == TaskStatus.FAILED }
                .count()
        } catch (e: Exception) {
            logger.debug { "[REPEATED_EXEC_NUDGE] query failed, skipping: ${e.message}" }
            return null
        }

        val nudge = repeatedExecFailureNudgeText(toolName, priorConsecutiveFailures) ?: return null
        logger.info {
            "[REPEATED_EXEC_FAILURE] tool=$toolName taskId=$taskId priorConsecutiveFailures=$priorConsecutiveFailures"
        }
        return nudge
    }

    companion object {
        /**
         * A single tool call is "information gathering" — a read/search of the codebase or web
         * (read_file, grep_search, file_search, rag_search, code_intelligence, view_diff,
         * web_search, fetch_webpage, http_request). These accumulate the "long read-only spree"
         * counter that drives the consolidation nudge. SYSTEM-category state tools
         * (memory, tasks, messages) and `think` are NOT gathering — they don't read user code.
         *
         * Pure (mode/category passed in) so it is unit-testable without a full executor.
         */
        internal fun isGatheringCall(name: String, mode: ToolMode?, category: ToolCategory?): Boolean =
            mode == ToolMode.READ_ONLY && category != ToolCategory.SYSTEM && name != "think"

        /**
         * A single tool call makes progress that justifies RESETTING the read-only spree counter:
         * it wrote/produced a file (WRITE mode), persisted/delivered/planned via a SYSTEM tool
         * (memory, tasks, answer_message, send_message, ask_user — but not the reflective `think`),
         * or delegated the work (delegate_to_strong_model, invoke_subagent). A batch of only
         * reads/searches — or only `think` — does NOT reset it.
         *
         * [isNoopWrite] demotes a WRITE that changed nothing (changeSummary.noop): an edit the model
         * could not act on is the OPPOSITE of progress and must NOT reset the streak, otherwise a
         * futile edit masks an ongoing read-forever loop (session f998771b / c19). The flag only
         * gates the WRITE branch — SYSTEM/delegation progress is never a byte-diff, so it is unaffected.
         */
        internal fun isConsolidationProgressCall(
            name: String,
            mode: ToolMode?,
            category: ToolCategory?,
            isNoopWrite: Boolean = false
        ): Boolean =
            (mode == ToolMode.WRITE && !isNoopWrite) ||
                (category == ToolCategory.SYSTEM && name != "think") ||
                name == "delegate_to_strong_model" ||
                name == "invoke_subagent"

        /**
         * `manage_subagent` calls in [toolCalls] that DEFINE an agent (`create`/`update`, or a call
         * that forgot `action` at all - that is still an attempt to set one up). `delete`/`list` are
         * housekeeping and do not count.
         *
         * Defining an agent does nothing on its own: only `invoke_subagent` runs it. A model that
         * keeps defining without ever invoking is stuck (observed: four turns spent creating and
         * re-creating 'root-analyzer', zero analysis produced). Pure so it is unit-testable.
         */
        internal fun subagentDefinitionCalls(toolCalls: List<ToolCallData>): List<ToolCallData> =
            toolCalls.filter { call ->
                if (call.name != "manage_subagent") return@filter false
                when (subagentArg(call, "action")) {
                    null, "create", "update" -> true
                    else -> false
                }
            }

        /** Agent names carried by [subagentDefinitionCalls], in call order, without blanks. */
        internal fun subagentDefinitionNames(toolCalls: List<ToolCallData>): List<String> =
            subagentDefinitionCalls(toolCalls).mapNotNull { subagentArg(it, "name") }

        private fun subagentArg(call: ToolCallData, key: String): String? {
            if (call.arguments.isBlank()) return null
            return try {
                TurnJsonUtils.parseJsonToMap(call.arguments)[key]
                    ?.toString()?.trim()?.takeIf { it.isNotBlank() }
            } catch (e: Exception) {
                null
            }
        }

        /**
         * Consecutive agent DEFINITIONS (no `invoke_subagent` in between) after which the model is
         * reminded that an agent has to be run. 2 = it defined one, then defined another instead of
         * running the first.
         */
        const val SUBAGENT_INVOKE_NUDGE_THRESHOLD = 2

        /**
         * Min number of PRIOR failed edits of the same file before the "change approach" nudge
         * fires. 2 prior failures means the current (failing) call is the 3rd attempt.
         */
        const val REPEATED_FAILED_EDIT_THRESHOLD = 2

        /**
         * Every file path an edit tool call is about to touch: the top-level target
         * (path / file_path / file) plus the per-edit targets of a batch edit, which carries them
         * as `edits[].path`. A batch edit writes several files, so callers that need the full set
         * (snapshot-before-write) must use this; [extractEditPath] stays single-valued for the
         * per-file heuristics built on it. Pure.
         */
        internal fun extractEditPaths(argumentsJson: String): List<String> {
            if (argumentsJson.isBlank()) return emptyList()
            return try {
                val map = TurnJsonUtils.parseJsonToMap(argumentsJson)
                val paths = mutableListOf<String>()
                (map["path"] ?: map["file_path"] ?: map["file"])?.let { paths.add(it.toString()) }
                (map["edits"] as? List<*>)?.forEach { edit ->
                    (edit as? Map<*, *>)?.get("path")?.let { paths.add(it.toString()) }
                }
                paths.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            } catch (e: Exception) {
                emptyList()
            }
        }

        /**
         * Target file path of an edit tool call (path / file_path / file, else the first
         * `edits[].path`), or null. Pure.
         */
        internal fun extractEditPath(argumentsJson: String): String? =
            extractEditPaths(argumentsJson).firstOrNull()

        /**
         * True when a `read_file` call requests a specific line range (offset and/or limit). Such a
         * read after a write is a targeted debugging move ("show me lines 180-220 around this error"),
         * not a wasteful whole-file re-read, so it must not be suppressed. Pure.
         */
        internal fun readHasRange(argumentsJson: String): Boolean {
            if (argumentsJson.isBlank()) return false
            return try {
                val map = TurnJsonUtils.parseJsonToMap(argumentsJson)
                (map["offset"] ?: map["limit"]) != null
            } catch (e: Exception) {
                false
            }
        }

        /**
         * Path-writing tools whose SUCCESSFUL write makes a later same-path `read_file` redundant —
         * the write result's changeSummary (diff + line counts) is already in history. multi_edit is
         * intentionally absent: it can touch several files in one call and only the first one would
         * be compared here, so suppressing a later read of any of them would be guesswork.
         */
        internal val PATH_WRITE_TOOL_NAMES = setOf(
            "create_new_file", "code_editing", "advance_code_editing", "multi_line_editor"
        )

        /**
         * Whole-file generators: a second call of one of these on the same path is a full
         * regeneration (the file is rebuilt from scratch), not a targeted edit. Excludes
         * code_editing/multi_edit/multi_line_editor, which are the targeted alternatives the
         * repeated-regeneration nudge steers toward.
         */
        internal val FULL_FILE_REGEN_TOOL_NAMES = setOf("advance_code_editing", "create_new_file")

        /**
         * Paths this batch REGENERATED whole-file from scratch ([FULL_FILE_REGEN_TOOL_NAMES]),
         * excluding no-op regenerations. Feeds the repeated-full-regeneration soft nudge in
         * TurnExecutor: regenerating a path that already wrote successfully this turn — absent a
         * concrete build/test error — burns a full multi-minute generation when a targeted edit
         * would do. Targeted-edit tools (code_editing/multi_edit/multi_line_editor) are NOT
         * counted: they are exactly what the nudge steers the model toward. Pure.
         */
        fun fullRegenerationPaths(
            toolCalls: List<ToolCallData>,
            noopCallIds: Set<String> = emptySet()
        ): List<String> =
            toolCalls
                .filter { it.name in FULL_FILE_REGEN_TOOL_NAMES && it.id !in noopCallIds }
                .mapNotNull { extractEditPath(it.arguments) }

        /**
         * True when a `read_file` of [readPath] should be short-circuited instead of executed: a write
         * tool already wrote that exact path successfully in this task AND nothing has FAILED since.
         * Re-reading a file you just wrote returns nothing the diff didn't already give you and burns
         * tokens — observed: qwen3.5:122b read its 1182-line file 5×, deepseek-v4-pro re-read repeatedly,
         * filling RECENT_WORK and (on small-window models) the context budget.
         *
         * Safety: reads are re-enabled (never suppressed) by ANY of these signals, so the model can
         * never get stuck unable to inspect its own file:
         *  - a FAILED subtask after the last successful write (failed edit "string not found", failed
         *    build/test that legitimately needs a fresh read);
         *  - a targeted line-range read ([hasReadRange]) — a debugging move, not a wasteful re-read;
         *  - a USER message created after the write ([lastUserMessageAt]) — the human/browser equivalent
         *    of a failed check. A user reporting "SyntaxError at line 192" is a concrete failure the
         *    write diff cannot show, but it arrives as a chat turn, not a FAILED subtask; without this
         *    the fix path stays blocked forever.
         * Pure (no DB) so it is unit-testable.
         */
        internal fun shouldSuppressReadAfterWrite(
            readPath: String,
            subtasks: List<Subtask>,
            currentSubtaskId: String,
            hasReadRange: Boolean = false,
            lastUserMessageAt: Long? = null
        ): Boolean {
            val normalized = readPath.trim()
            if (normalized.isEmpty()) return false
            if (hasReadRange) return false
            val others = subtasks.filter { it.id != currentSubtaskId }
            val lastWrite = others
                .filter { it.status == TaskStatus.SUCCESS }
                .filter { sub -> PATH_WRITE_TOOL_NAMES.any { it.equals(sub.kind.name, ignoreCase = true) } }
                .filter { extractEditPath(it.paramsJson.orEmpty()) == normalized }
                .maxByOrNull { it.orderIndex }
                ?: return false
            val failedAfterWrite = others.any {
                it.status == TaskStatus.FAILED && it.orderIndex > lastWrite.orderIndex
            }
            if (failedAfterWrite) return false
            if (lastUserMessageAt != null && lastUserMessageAt > lastWrite.createdAt) return false
            return true
        }

        /** In-band notice returned in place of a re-read file's content. Pure so it is testable. */
        internal fun readAfterWriteSkipNotice(path: String): String = buildString {
            appendLine("[skipped re-read — you wrote this file in this turn]")
            appendLine("`$path` was written by a write tool earlier in this task and nothing has failed since.")
            appendLine("The write result's changeSummary (added/removed lines + unified diff) is already in your")
            appendLine("history and IS the authoritative current content — re-reading returns nothing new and wastes")
            appendLine("tokens. Move on to the next outstanding step of the request and deliver.")
            append("Re-read only if a LATER build/test/lint/run reports a concrete error pointing at this file; ")
            append("any such failure automatically re-enables reads of this path.")
        }.trim()

        /**
         * The "change approach" nudge text, or null when [priorFailedEdits] is below
         * [REPEATED_FAILED_EDIT_THRESHOLD]. Pure (no DB) so the threshold + message are testable.
         */
        internal fun repeatedFailedEditNudgeText(path: String, priorFailedEdits: Int): String? {
            if (priorFailedEdits < REPEATED_FAILED_EDIT_THRESHOLD) return null
            return buildString {
                appendLine("[⚠ change approach - repeated failed edits]")
                appendLine("This is attempt ${priorFailedEdits + 1} to edit `$path`; the previous $priorFailedEdits attempt(s) failed.")
                appendLine("Repeating the same rewrite will likely keep failing. Instead: (1) read_file the current content to re-check the exact text, (2) make a smaller, targeted edit, (3) use create_new_file to rewrite from scratch if the file is small, or (4) call delegate_to_strong_model with a concrete summary of what keeps failing.")
            }.trim()
        }

        /** Execution tools whose repeated back-to-back failures trigger the change-approach nudge. */
        val EXECUTION_TOOL_NAMES = setOf("run_code", "run_terminal_command")

        /**
         * WRITE tools that change Refio's own files rather than the project (`project_memory` edits
         * `.refio/memory.md`), so a call to them is not a delivered edit.
         */
        val NON_PROJECT_WRITE_TOOL_NAMES = setOf("project_memory")

        /**
         * Count the calls in a batch that BOTH match [matches] and actually landed - i.e. their
         * execution did not report a failure.
         *
         * Requested and landed are not the same thing: a write tool can be asked for, run, and
         * still leave nothing on disk (the editing model failed to produce a usable code block, the
         * approval policy refused the call). Counting requests let such a turn sign itself off as
         * having written the deliverable while the file did not exist. A call with no recorded
         * result counts as landed on purpose - exit paths that never collect results must keep
         * their previous behaviour instead of turning delivered work into a reported failure.
         */
        internal fun countLandedCalls(
            toolCalls: List<ToolCallData>,
            toolResults: List<ToolResultData>,
            matches: (String) -> Boolean,
        ): Int {
            val failedCallIds = toolResults.filterNot { it.success }.map { it.toolCallId }.toSet()
            return toolCalls.count { matches(it.name) && it.id !in failedCallIds }
        }

        /**
         * Tools whose duration is dominated by waiting on the network or on a local model, so they
         * get [TurnLoopConfig.networkToolTimeout] instead of the in-process budget. They are NOT
         * exempted: an exemption would bring back the unbounded hang the budget exists to stop, and
         * an HTTP client can stall well past its own timeout (a stalled TLS handshake, a server that
         * dribbles bytes). MCP tools are matched by their `mcp_` name prefix - they run against an
         * external server, so they belong here whatever the server calls them.
         */
        internal val NETWORK_BOUND_TOOLS = setOf(
            "rag_search",
            "web_search",
            "http_request"
        )

        /** Name prefix given to every MCP-provided tool (see MCPToolWrapper). */
        internal const val MCP_TOOL_PREFIX = "mcp_"

        /**
         * Tools exempt from the per-call wall-clock budget ([TurnLoopConfig.toolTimeout]), because
         * their duration is dominated by something that already bounds itself and legitimately runs
         * far longer than a local read:
         *  - delegation runs a whole nested turn loop (bounded by its own iteration/cost guards);
         *  - the LLM-backed editors and fetch_webpage are bounded by the provider api_timeout;
         *  - the execution tools enforce their own wall-clock limit on the child process;
         *  - ask_user waits for a human and sleep is a deliberate wait.
         * Everything else is in-process CPU/filesystem work with no internal bound, which is exactly
         * what the budget exists for.
         */
        internal val TIMEOUT_EXEMPT_TOOLS = setOf(
            "invoke_subagent",
            "delegate_to_strong_model",
            "advance_code_editing",
            "multi_line_editor",
            "fetch_webpage",
            "llm_call",
            "run_terminal_command",
            "run_code",
            "run_process_background",
            "ask_user",
            "sleep",
            // Each step is a normal call with its own budget; the batch itself only waits for them.
            BatchTool.NAME
        )

        /** Longest command shown in the approval line before it is cut short. */
        internal const val COMMAND_DESCRIPTION_MAX_CHARS = 300

        /**
         * The command as shown to the user before they approve it. Newlines are folded so a
         * multi-line script cannot push the interesting part out of a one-line panel, and only the
         * TAIL is dropped when it is too long - the head carries the program being run, which is
         * what the decision hangs on. Pure.
         */
        internal fun describeCommand(rawCommand: Any?): String {
            val command = rawCommand?.toString()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            if (command.isEmpty()) {
                return ""
            }
            return if (command.length <= COMMAND_DESCRIPTION_MAX_CHARS) {
                command
            } else {
                command.take(COMMAND_DESCRIPTION_MAX_CHARS) + "… (+${command.length - COMMAND_DESCRIPTION_MAX_CHARS} chars)"
            }
        }

        /**
         * What the agent is told when a call is abandoned. Names the budget and the way out, so the
         * model narrows the call instead of retrying the same runaway one. Pure.
         */
        internal fun toolTimeoutMessage(toolName: String, timeoutMs: Long): String =
            "Tool '$toolName' timed out after ${timeoutMs}ms and was aborted. Retry with a narrower " +
                "scope (a more specific pattern, a smaller directory, a single file) instead of " +
                "repeating the same call."

        /**
         * Min number of PRIOR consecutive execution failures before the change-approach nudge fires.
         * 2 prior failures means the current (failing) run is the 3rd in a row.
         */
        const val REPEATED_EXEC_FAILURE_THRESHOLD = 2

        /**
         * The "change approach" nudge for repeated `run_code` / `run_terminal_command` failures, or
         * null below [REPEATED_EXEC_FAILURE_THRESHOLD]. Pure (no DB) so threshold + message are testable.
         */
        internal fun repeatedExecFailureNudgeText(toolName: String, priorConsecutiveFailures: Int): String? {
            if (priorConsecutiveFailures < REPEATED_EXEC_FAILURE_THRESHOLD) return null
            return buildString {
                appendLine("[⚠ change approach - repeated execution failures]")
                appendLine("The last $priorConsecutiveFailures `$toolName` runs failed back-to-back (this is attempt ${priorConsecutiveFailures + 1}).")
                appendLine("Re-running a slightly different version keeps hitting the same wall. Instead: (1) write the SMALLEST snippet that isolates the failing piece (a few lines), (2) for syntax errors build the file incrementally and run after each small addition, (3) read the exact error line before retrying, or (4) call delegate_to_strong_model with the code and the exact error.")
            }.trim()
        }

        /** A delegated run's report up to this size (chars) reaches the parent whole; a longer one is cut head+tail. */
        const val SUBAGENT_REPORT_INLINE_MAX = 16 * 1024

        /** Max raw output size (chars) to preserve in-context for DATA_PRODUCING tools */
        const val DATA_PRODUCING_RAW_OUTPUT_BUFFER = 16_000

        /** Max raw output size (chars) for read_file — lazy compression deferred to RECENT_WORK */
        const val READ_FILE_RAW_OUTPUT_BUFFER = 524_288

        /** Max tokens of enriched context to inject into coding tools */
        const val CODING_TOOL_CONTEXT_TOKENS = 8_000

        /**
         * Decide what content to store in conversation history for a tool result.
         * Returns (effectiveContent, isSummarized).
         */
        internal fun resolveEffectiveContent(
            rawOutput: String,
            summaryText: String,
            wasSummarized: Boolean,
            isDataProducing: Boolean,
            toolName: String = "",
            previewLimit: Int = ToolOutputFormatting.defaultLimit,
            hasEditDiff: Boolean = false
        ): Pair<String, Boolean> {
            val rawLen = rawOutput.length
            val isDelegatedReport = toolName.equals("invoke_subagent", ignoreCase = true) ||
                toolName.equals("delegate_to_strong_model", ignoreCase = true)
            return when {
                // The change summary contains the actual edit and next steps even when
                // the tool's plain status text would fit in the preview.
                hasEditDiff && wasSummarized -> summaryText to true
                rawLen <= previewLimit -> rawOutput to false
                ToolOutputFormatting.isDiagnosticTool(toolName) -> {
                    val body = if (wasSummarized) summaryText else rawOutput
                    ToolOutputFormatting.preview(body, previewLimit) to wasSummarized
                }

                // A delegated run's report is the only thing the parent gets from that run. Stored as
                // final content so the conversation does not cut it to a short preview; past the limit
                // head and tail survive and the history tells the parent how to read the rest.
                isDelegatedReport && rawLen <= SUBAGENT_REPORT_INLINE_MAX -> rawOutput to true
                isDelegatedReport ->
                    pl.jclab.refio.core.services.context.ToolResultCompression
                        .headTailTruncate(rawOutput, SUBAGENT_REPORT_INLINE_MAX) to true

                // read_file: keep raw up to 512KB, let RECENT_WORK compress lazily
                toolName == "read_file" && rawLen <= READ_FILE_RAW_OUTPUT_BUFFER ->
                    rawOutput to false

                isDataProducing && rawLen <= DATA_PRODUCING_RAW_OUTPUT_BUFFER && wasSummarized ->
                    rawOutput to true
                wasSummarized ->
                    summaryText to true
                else -> ToolOutputFormatting.preview(rawOutput, previewLimit) to false
            }
        }
    }

    /**
     * Execute list of tool calls with parallel support for READ_ONLY tools.
     */
    suspend fun executeToolCalls(
        taskId: String,
        toolCalls: List<ToolCallData>,
        mode: TaskMode,
        executionMode: ExecutionMode,
        listener: TurnEventListener?,
        iteration: Int,
        config: TurnLoopConfig,
        profileOverrides: TurnProfileOverrides? = null,
        runId: String,
        depth: Int,
        /** Stable agent name for A2A routing (multi-agent). Falls back to profileOverrides.subagentName. */
        agentName: String? = null,
        /** Multi-agent session id used by send_message / answer_message + inbox lookups. Defaults to taskId. */
        sessionId: String? = null,
        /** Per-turn phase callback; falls back to legacy [turnStateUpdater] property if omitted. */
        stateUpdater: ((TurnPhase) -> Unit)? = this.turnStateUpdater,
    ): List<Pair<ToolCallData, ToolResultData>> = coroutineScope {
        // Create subtasks for all tool calls (PENDING status).
        // Allocate each order_index via createNext: parallel subagents share this parent taskId,
        // so a plain getMaxOrderIndex+create races and hits the uk_task_order UNIQUE constraint
        // (which used to throw out of the turn and leave the subagent's graph node stuck RUNNING).
        val subtaskIds = mutableMapOf<String, String>()
        // Position of each call in the whole task: working memory ages facts by it, so a fact from
        // a new turn is not mistaken for an old one when the turn's iteration counter restarts.
        val subtaskSteps = mutableMapOf<String, Int>()
        toolCalls.forEach { toolCall ->
            val kind = toolRegistry.toSubtaskKind(toolCall.name)
            val description = buildToolDescription(toolCall)

            val subtask = subtaskRepository.createNext(
                taskId = taskId,
                kind = kind,
                description = description,
                paramsJson = toolCall.arguments,
                status = TaskStatus.PENDING,
                agentInstanceId = profileOverrides?.agentInstanceId
            )
            subtaskIds[toolCall.id] = subtask.id
            subtaskSteps[toolCall.id] = subtask.orderIndex

            logger.debug { "[SUBTASK_CREATED] toolCall=${toolCall.name}, subtaskId=${subtask.id}, status=PENDING" }
        }

        val indexedCalls = toolCalls.mapIndexed { index, call -> index to call }
        val (allowedIndexed, profileBlockedIndexed) = indexedCalls.partition { (_, toolCall) ->
            isToolAllowedByProfile(toolCall.name, profileOverrides)
        }

        val blockedResults = profileBlockedIndexed.map { (index, toolCall) ->
            val subtaskId = subtaskIds[toolCall.id]!!
            val errorText = buildProfileBlockedError(toolCall.name, profileOverrides)
            subtaskRepository.updateStatus(subtaskId, TaskStatus.FAILED)
            subtaskRepository.updateResult(subtaskId, result = null, errorMessage = errorText)
            listener?.onToolExecutionCompleted(taskId, toolCall, errorText, false)
            hookService?.trigger("after_tool", mapOf(
                "toolName" to toolCall.name,
                "taskId" to taskId,
                "success" to "false",
                "mode" to mode.name
            ), listener)
            logger.warn {
                "[TOOL_BLOCKED] runId=$runId, depth=$depth, tool=${toolCall.name}, " +
                    "subagent=${profileOverrides?.subagentName ?: "-"}"
            }
            index to (
                toolCall to ToolResultData(
                    toolCallId = toolCall.id,
                    subtaskId = subtaskId,
                    content = errorText,
                    isSummarized = false,
                    success = false,
                    rawOutput = null,
                    metadata = null,
                    blocked = true
                )
            )
        }

        if (allowedIndexed.isEmpty()) {
            return@coroutineScope blockedResults
                .sortedBy { it.first }
                .map { it.second }
        }

        // If any tool requires ASK approval, run sequentially to avoid multiple simultaneous dialogs
        val containsAskTool = permissionsService != null && approvalService != null &&
            allowedIndexed.any { (_, toolCall) ->
                approvalLevel(toolCall, mode, taskId) == PermissionLevel.ASK
            }
        // Recursion protection for delegation tools lives in InvokeSubagentTool.execute()
        // (subagentChain check), so running multiple invoke_subagent in parallel is safe.
        // LLM-level concurrency is bounded per-endpoint by OllamaRequestGate.
        val shouldDisableParallel = containsAskTool

        // Parallel execution for READ_ONLY tools. invoke_subagent is read-only itself, but a subagent
        // that writes files, or one served by a one-slot Ollama, runs in order like a write tool.
        if (config.parallelReadTools && allowedIndexed.size > 1 && !shouldDisableParallel) {
            val (readOnlyIndexed, writeIndexed) = allowedIndexed.partition { (_, tc) ->
                toolRegistry.getTool(tc.name)?.mode == ToolMode.READ_ONLY && !subagentRunsInOrder(tc, mode) &&
                    // A batch may hold writes and approvals, so it never runs beside other calls.
                    tc.name != BatchTool.NAME
            }

            if (readOnlyIndexed.isNotEmpty() && writeIndexed.isEmpty()) {
                // Cap concurrency: weak local models occasionally batch 7+ reads in one turn
                // (gpt-5.4-mini in particular). Running them all in parallel doesn't help —
                // the bottleneck is the next LLM call, not the reads. Chunk into windows of
                // `maxParallelReadTools` so we keep parallelism gains without unbounded fan-out.
                val cap = config.maxParallelReadTools.coerceAtLeast(1)
                if (readOnlyIndexed.size > cap) {
                    logger.warn {
                        "[PARALLEL_CAPPED] ${readOnlyIndexed.size} READ_ONLY tools in batch — " +
                            "capping concurrency at $cap (chunked execution)"
                    }
                } else {
                    logger.info {
                        "[PARALLEL] Executing ${readOnlyIndexed.size} READ_ONLY in parallel (no WRITE tools in batch)"
                    }
                }

                val readOnlyResults = readOnlyIndexed.chunked(cap).flatMap { chunk ->
                    val queuedAt = System.nanoTime()
                    chunk.map { (originalIndex, toolCall) ->
                        async {
                            val subtaskId = subtaskIds[toolCall.id]!!
                            val result = executeSingleTool(
                                queuedAt = queuedAt,
                                taskId = taskId,
                                toolCall = toolCall,
                                subtaskId = subtaskId,
                                listener = listener,
                                iteration = iteration,
                                _config = config,
                                mode = mode,
                                executionMode = executionMode,
                                runId = runId,
                                depth = depth,
                                profileOverrides = profileOverrides,
                                _subtaskIds = subtaskIds,
                                taskStep = subtaskSteps[toolCall.id] ?: iteration,
                                agentName = agentName,
                                sessionId = sessionId,
                                stateUpdater = stateUpdater,
                            )
                            originalIndex to (toolCall to result)
                        }
                    }.awaitAll()
                }

                val allResults = (blockedResults + readOnlyResults)
                    .sortedBy { it.first }
                    .map { it.second }

                return@coroutineScope allResults
            }
        }

        if (config.parallelReadTools && shouldDisableParallel) {
            logger.info { "[PARALLEL] Disabled for this batch: containsAskTool=$containsAskTool" }
        }

        // Sequential execution
        val sequentialResults = mutableListOf<Pair<Int, Pair<ToolCallData, ToolResultData>>>()
        for ((index, toolCall) in allowedIndexed) {
            if (GlobalMetrics.isCancelled(taskId)) {
                throw kotlinx.coroutines.CancellationException("Operation cancelled by user")
            }
            val subtaskId = subtaskIds[toolCall.id]!!
            val resultData = executeSingleTool(
                taskId = taskId,
                toolCall = toolCall,
                subtaskId = subtaskId,
                listener = listener,
                iteration = iteration,
                _config = config,
                mode = mode,
                executionMode = executionMode,
                runId = runId,
                depth = depth,
                profileOverrides = profileOverrides,
                _subtaskIds = subtaskIds,
                taskStep = subtaskSteps[toolCall.id] ?: iteration,
                agentName = agentName,
                sessionId = sessionId,
                stateUpdater = stateUpdater,
            )
            sequentialResults.add(index to (toolCall to resultData))
        }

        (blockedResults + sequentialResults)
            .sortedBy { it.first }
            .map { it.second }
    }

    /**
     * Content hashes of the files a file-writing call is about to touch, read just before it runs.
     * Empty for every other call. Paired with [recordFileWrites] after execution so a path that was
     * edited and then put back is visible as such - the tree alone cannot show it.
     */
    private fun captureWriteTargets(toolCall: ToolCallData, tool: Tool?): Map<String, String?> {
        if (snapshotService == null || tool?.mode != ToolMode.WRITE || !isFileWriteTool(toolCall.name)) {
            return emptyMap()
        }
        return extractEditPaths(toolCall.arguments).associateWith { snapshotService.currentContentHash(it) }
    }

    /** Record what actually happened to the paths [captureWriteTargets] measured before the call. */
    private fun recordFileWrites(taskId: String, before: Map<String, String?>) {
        if (before.isEmpty() || snapshotService == null) return
        before.forEach { (path, hashBefore) ->
            TurnFileWriteTracker.recordWrite(
                taskId = taskId,
                path = path,
                hashBefore = hashBefore,
                hashAfter = snapshotService.currentContentHash(path),
            )
        }
    }

    /**
     * Snapshot a write tool's target file before execution so the edit can be rolled back.
     * Covers the non-streaming execution path (toolExecutor.executeTool); streaming editors
     * already snapshot inside ToolExecutor.executeToolsWithStreaming. No-op for reads, for
     * disabled snapshots, or when no path / snapshot service is available. The group is tagged with
     * the user message of the running turn, so undo can restore the files turn by turn.
     */
    private suspend fun maybeSnapshotBeforeWrite(
        taskId: String,
        subtaskId: String,
        toolCall: ToolCallData,
        tool: Tool?,
        config: TurnLoopConfig
    ) {
        if (!config.enableSnapshots || snapshotService == null) {
            return
        }
        if (tool?.mode != ToolMode.WRITE) {
            return
        }
        try {
            val paths = extractEditPaths(toolCall.arguments)
            if (paths.isEmpty()) {
                // A write with no recognisable target leaves no restore point. Say so - a silent
                // return is how the batch-edit gap (paths live in `edits[].path`) stayed invisible.
                logger.warn {
                    "[SNAPSHOT] No file path found in ${toolCall.name} arguments — write runs without " +
                        "a restore point"
                }
                return
            }
            val snapshotId = snapshotService.createSnapshot(taskId, subtaskId, paths, currentTurnUserMessageId())
            if (snapshotId != null) {
                subtaskRepository.linkSnapshot(subtaskId, snapshotId)
            }
        } catch (e: Exception) {
            logger.warn(e) { "[SNAPSHOT] Failed to create snapshot for ${toolCall.name}" }
        }
    }

    /**
     * Wall-clock budget for a single call of [toolName], in ms. 0 means "no budget" - see
     * [TIMEOUT_EXEMPT_TOOLS].
     */
    private fun resolveToolTimeoutMs(toolName: String, config: TurnLoopConfig): Long {
        if (toolName in TIMEOUT_EXEMPT_TOOLS) {
            return 0
        }
        val budget = if (isNetworkBound(toolName)) config.networkToolTimeout else config.toolTimeout
        return try {
            budget.toMillis()
        } catch (e: Exception) {
            0
        }
    }

    /** True for calls whose wall-clock is set by a remote server or a local model, not by this JVM. */
    private fun isNetworkBound(toolName: String): Boolean =
        toolName in NETWORK_BOUND_TOOLS || toolName.startsWith(MCP_TOOL_PREFIX)

    /**
     * Run [block] under a hard wall-clock budget of [timeoutMs] (0 disables it).
     *
     * Why not plain `withTimeout`: cancellation in coroutines is cooperative, so a tool that never
     * suspends - a quadratic regex over one very long line, a blocking read - would keep the caller
     * parked long past the deadline. Why not `runInterruptible`: it takes a *blocking* lambda, and
     * `Tool.execute` is `suspend`, so the tool call cannot be handed to it.
     *
     * So the call runs in a detached coroutine on [Dispatchers.IO] with a watchdog beside it. When
     * the watchdog fires, the caller is released with a normal error result, the worker is cancelled
     * and its thread interrupted. The interrupt unblocks blocking IO; `java.util.regex` ignores it,
     * which is why GrepSearchTool caps the length of a line it will match against.
     */
    private suspend fun executeWithBudget(
        toolName: String,
        timeoutMs: Long,
        block: suspend () -> ToolResult
    ): ToolResult {
        if (timeoutMs <= 0) {
            return block()
        }

        val handle = WorkerThreadHandle()
        val outcome = CompletableDeferred<ToolResult>()
        // Detached Job: the point is to be able to walk away from a tool that ignores cancellation.
        val scope = CoroutineScope(currentCoroutineContext() + Dispatchers.IO + Job())
        try {
            scope.launch {
                handle.attach(Thread.currentThread())
                try {
                    outcome.complete(block())
                } catch (e: Throwable) {
                    // A tool can cancel independently. Wake the waiter immediately. If the
                    // watchdog already won, completeExceptionally leaves its result intact.
                    outcome.completeExceptionally(e)
                } finally {
                    handle.detach()
                }
            }
            scope.launch {
                delay(timeoutMs)
                if (outcome.complete(ToolResult.error(toolTimeoutMessage(toolName, timeoutMs)))) {
                    logger.warn {
                        "[TOOL_TIMEOUT] tool=$toolName exceeded ${timeoutMs}ms — abandoning the call " +
                            "so the turn can continue"
                    }
                }
            }
            return outcome.await()
        } finally {
            // Reached as soon as the result is decided - by the tool, by the watchdog, or by the
            // caller being cancelled. Stops the worker in all three cases; the interrupt is a no-op
            // once the tool has left the thread.
            scope.cancel()
            handle.interrupt()
        }
    }

    /**
     * Lets the watchdog interrupt the worker thread without leaving a pooled thread interrupted
     * after the tool has already finished (the interrupt would then hit an unrelated task).
     */
    private class WorkerThreadHandle {
        private val lock = Any()
        private var thread: Thread? = null
        private var finished = false

        fun attach(worker: Thread) {
            synchronized(lock) { thread = worker }
        }

        /** Called on the worker thread itself, so clearing the flag clears it where it was set. */
        fun detach() {
            synchronized(lock) {
                thread = null
                finished = true
                Thread.interrupted()
            }
        }

        fun interrupt() {
            synchronized(lock) {
                if (!finished) {
                    thread?.interrupt()
                }
            }
        }
    }

    /**
     * The tool's level for this call once the command rules are applied: an ASK rule asks even for
     * a tool set to ON, an ALLOW rule lets a safe command of a tool set to ASK run without asking.
     */
    private fun approvalLevel(toolCall: ToolCallData, mode: TaskMode, taskId: String): PermissionLevel {
        val level = permissionsService?.getPermission(toolCall.name, mode, taskId) ?: return PermissionLevel.ON
        val approvals = approvalService ?: return level
        if (toolCall.name !in pl.jclab.refio.core.tools.security.CommandPrefixPolicy.COMMAND_TOOLS) return level
        return approvals.approvalLevel(toolCall.name, TurnJsonUtils.parseJsonToMap(toolCall.arguments), level, projectRoot)
    }

    /**
     * Execute a single tool call.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun executeSingleTool(
        taskId: String,
        toolCall: ToolCallData,
        subtaskId: String,
        listener: TurnEventListener?,
        iteration: Int,
        _config: TurnLoopConfig,
        mode: TaskMode,
        executionMode: ExecutionMode,
        runId: String,
        depth: Int,
        profileOverrides: TurnProfileOverrides?,
        _subtaskIds: Map<String, String>,
        agentName: String? = null,
        sessionId: String? = null,
        /** The call's position in the whole task (its subtask's order index). */
        taskStep: Int = iteration,
        /** Per-turn phase callback; falls back to legacy [turnStateUpdater] property if omitted. */
        stateUpdater: ((TurnPhase) -> Unit)? = this.turnStateUpdater,
        queuedAt: Long = System.nanoTime(),
    ): ToolResultData {
        val timing = ToolProfile(queuedAt)
        timing.mark("queue")
        if (toolCall.error != null) {
            val errorText = "Error: ${toolCall.error}"
            listener?.onToolExecutionCompleted(taskId, toolCall, errorText, false)
            hookService?.trigger("after_tool", mapOf(
                "toolName" to toolCall.name,
                "taskId" to taskId,
                "success" to "false",
                "mode" to mode.name
            ), listener)
            subtaskRepository.updateStatus(subtaskId, TaskStatus.FAILED)
            subtaskRepository.updateResult(subtaskId, result = null, errorMessage = errorText)
            logger.debug { "[SUBTASK_FAILED] subtaskId=$subtaskId, tool=${toolCall.name}, error=$errorText" }
            return ToolResultData(
                toolCallId = toolCall.id,
                subtaskId = subtaskId,
                content = errorText,
                isSummarized = false,
                success = false,
                rawOutput = null,
                metadata = null
            )
        }

        // --- before_tool hook ---
        // Before the approval question, so the user is never asked about a call a hook refuses.
        // A batch is not a call of its own: its steps come back through here one by one.
        if (toolCall.name != BatchTool.NAME) {
            val hookDecision = hookService?.decide(
                "before_tool",
                mapOf(
                    "toolName" to toolCall.name,
                    "taskId" to taskId,
                    "mode" to mode.name
                ),
                listener = listener,
                input = HookInput(toolArgs = toolCall.arguments),
            )
            if (hookDecision != null && hookDecision.blocked) {
                // Same shape as a call a permission rule refused: the turn goes on and the model is
                // told why this call did not run.
                val reason = hookDecision.reason ?: "no reason given"
                val errorText = "Error: Blocked by a hook: $reason. This call did not run; " +
                    "retrying it unchanged will be blocked again."
                listener?.onToolExecutionStarted(taskId, toolCall)
                listener?.onToolExecutionCompleted(taskId, toolCall, errorText, false)
                subtaskRepository.updateStatus(subtaskId, TaskStatus.FAILED)
                subtaskRepository.updateResult(subtaskId, result = null, errorMessage = "Blocked by a hook: $reason")
                logger.info { "[HOOK_BLOCKED] tool='${toolCall.name}': $reason" }
                return ToolResultData(
                    toolCallId = toolCall.id,
                    subtaskId = subtaskId,
                    content = errorText,
                    isSummarized = false,
                    success = false,
                    rawOutput = null,
                    metadata = null,
                    notPermitted = true,
                )
            }
        }
        // --- end before_tool hook ---

        // --- ASK permission check ---
        if (approvalService != null && permissionsService != null) {
            val permissionLevel = approvalLevel(toolCall, mode, taskId)
            if (permissionLevel == PermissionLevel.ASK) {
                val argumentsMap = TurnJsonUtils.parseJsonToMap(toolCall.arguments)
                stateUpdater?.invoke(TurnPhase.WAITING_FOR_PERMISSION)

                val request = ToolApprovalService.ApprovalRequest(
                    requestId = "${taskId}_${toolCall.id}",
                    taskId = taskId,
                    toolName = toolCall.name,
                    arguments = argumentsMap,
                    description = buildToolDescription(toolCall),
                    proposedChange = proposedChangeBuilder?.build(toolCall.name, argumentsMap),
                    projectRoot = projectRoot,
                )

                val decision = approvalService.requestApproval(request)

                stateUpdater?.invoke(TurnPhase.EXECUTING_TOOLS)

                // Who let the call run is kept on its step, so a person's approvals can later be
                // told apart from calls a rule let through.
                subtaskRepository.recordApproval(subtaskId, approvalStatusOf(decision))

                when (decision) {
                    is ToolApprovalService.ApprovalDecision.Approved -> { /* continue */ }
                    is ToolApprovalService.ApprovalDecision.ApprovedByRule -> { /* continue, no prompt was shown */ }
                    is ToolApprovalService.ApprovalDecision.ApprovedPrefix -> { /* continue, prefix saved */ }
                    is ToolApprovalService.ApprovalDecision.Trusted -> { /* continue, pattern saved */ }
                    is ToolApprovalService.ApprovalDecision.NotPermitted -> {
                        // A rule said no to this one call, so the turn keeps going and the model is
                        // told what was blocked - the same shape as any other failed tool result.
                        // Naming the blocked call and telling it not to retry matters: without that
                        // the model re-issues the identical command and burns the iteration budget.
                        val errorText = FileDeleteDenialHint.appendTo(
                            "Error: not permitted - ${decision.reason ?: "no reason"}. " +
                                "This call was blocked and retrying it will be blocked again; " +
                                "reach the goal another way or continue without it.",
                            (argumentsMap["command"] ?: argumentsMap["cmd"])?.toString(),
                            projectRoot,
                        )
                        listener?.onToolExecutionCompleted(taskId, toolCall, errorText, false)
                        subtaskRepository.updateStatus(subtaskId, TaskStatus.FAILED)
                        subtaskRepository.updateResult(
                            subtaskId, result = null,
                            errorMessage = "Not permitted: ${decision.reason ?: "no reason"}"
                        )
                        logger.info { "[NOT_PERMITTED] tool='${toolCall.name}': ${decision.reason ?: "no reason"}" }
                        return ToolResultData(
                            toolCallId = toolCall.id,
                            subtaskId = subtaskId,
                            content = errorText,
                            isSummarized = false,
                            success = false,
                            rawOutput = null,
                            metadata = null,
                            notPermitted = true,
                        )
                    }
                    is ToolApprovalService.ApprovalDecision.Rejected -> {
                        val errorText = "Error: User rejected — ${decision.reason ?: "no reason"}"
                        // Drive the temp-message lifecycle to FAILED before throwing, so the
                        // in-memory bubble flips to "✗ Failed" immediately (without waiting
                        // for the post-turn DB reload to correct it).
                        listener?.onToolExecutionCompleted(taskId, toolCall, errorText, false)
                        subtaskRepository.updateStatus(subtaskId, TaskStatus.FAILED)
                        subtaskRepository.updateResult(
                            subtaskId, result = null,
                            errorMessage = "User rejected: ${decision.reason ?: "no reason"}"
                        )
                        throw ToolRejectedException(
                            toolName = toolCall.name,
                            toolCallId = toolCall.id,
                            reason = decision.reason
                        )
                    }
                }
            }
        }
        // --- end ASK permission check ---

        if (toolCall.name == BatchTool.NAME) {
            return executeBatch(
                taskId = taskId,
                toolCall = toolCall,
                subtaskId = subtaskId,
                listener = listener,
                iteration = iteration,
                config = _config,
                mode = mode,
                executionMode = executionMode,
                runId = runId,
                depth = depth,
                profileOverrides = profileOverrides,
                agentName = agentName,
                sessionId = sessionId,
                stateUpdater = stateUpdater,
            )
        }

        timing.mark("policy")
        // --- Re-read-after-write suppression ---
        // If this read_file targets a path a write tool already produced this turn (with no failure
        // since), return a short in-band notice instead of the file content. The write's diff is
        // authoritative; re-reading just burns tokens. A later failure auto-reopens reads (see
        // [shouldSuppressReadAfterWrite]).
        if (toolCall.name.equals("read_file", ignoreCase = true)) {
            val readPath = extractEditPath(toolCall.arguments)
            val hasReadRange = readHasRange(toolCall.arguments)
            val suppress = readPath != null && try {
                val subs = transaction { subtaskRepository.findByTaskId(taskId) }
                val lastUserMessageAt = chatMessageRepository?.let { repo ->
                    transaction { repo.findByTaskId(taskId) }
                        .filter { it.role == MessageRole.USER }
                        .maxOfOrNull { it.createdAt }
                }
                shouldSuppressReadAfterWrite(readPath, subs, subtaskId, hasReadRange, lastUserMessageAt)
            } catch (e: Exception) {
                logger.debug { "[READ_AFTER_WRITE] query failed, allowing read: ${e.message}" }
                false
            }
            if (suppress) {
                val notice = readAfterWriteSkipNotice(readPath!!)
                logger.info {
                    "[READ_AFTER_WRITE] short-circuit read_file path=$readPath taskId=$taskId — " +
                        "written this turn, no failure since"
                }
                listener?.onToolExecutionStarted(taskId, toolCall)
                listener?.onToolExecutionCompleted(taskId, toolCall, notice, true)
                hookService?.trigger("after_tool", mapOf(
                    "toolName" to toolCall.name,
                    "taskId" to taskId,
                    "success" to "true",
                    "mode" to mode.name
                ), listener)
                subtaskRepository.updateStatus(subtaskId, TaskStatus.SUCCESS)
                subtaskRepository.updateResult(subtaskId, result = notice, summary = notice)
                return ToolResultData(
                    toolCallId = toolCall.id,
                    subtaskId = subtaskId,
                    content = notice,
                    isSummarized = false,
                    success = true,
                    rawOutput = notice,
                    metadata = null
                )
            }
        }
        // --- end re-read-after-write suppression ---

        timing.mark("history")
        val toolToken = GlobalMetrics.beginOperation(
            OperationInfo.TurnToolExecution(toolCall.name, iteration)
        )

        try {
            subtaskRepository.updateStatus(subtaskId, TaskStatus.RUNNING)
            timing.mark("dbRunning")
            logger.debug { "[SUBTASK_RUNNING] subtaskId=$subtaskId, tool=${toolCall.name}" }

            listener?.onToolExecutionStarted(taskId, toolCall)

            val tool = toolRegistry.getTool(toolCall.name)
            val argumentsMap = TurnJsonUtils.parseJsonToMap(toolCall.arguments).toMutableMap()
            // Only Refio sets these: a mode, a task or a depth the model wrote itself would be
            // taken for the real one (`_mode: AGENT` in a PLAN turn).
            argumentsMap.keys.removeAll(ToolInternalParams.ALL)
            injectNestedSubagentMetadata(
                args = argumentsMap,
                toolCall = toolCall,
                taskId = taskId,
                mode = mode,
                executionMode = executionMode,
                runId = runId,
                depth = depth,
                profileOverrides = profileOverrides,
                listener = listener
            )

            // Inject taskId into params for every tool so tools that perform their own
            // sub-LLM calls (e.g. advance_code_editing, multi_line_editor) can attribute
            // their token/cost usage to the owning task. Kept as legacy magic-string key
            // for tools that read params["taskId"]; typed ToolInternalParams.TASK_ID is
            // injected below for tools that prefer the constant.
            // An MCP server's tool may have an argument of its own with that name.
            if (tool?.origin == ToolOrigin.MCP) argumentsMap.putIfAbsent("taskId", taskId) else argumentsMap["taskId"] = taskId

            // Inject internal metadata for SYSTEM tools (tasks, memory, etc.)
            // Also inject TASK_ID/SUBTASK_ID (via ToolInternalParams) for tools that
            // internally call llmClient.complete (AdvCodeEditor, MultiLineEditor,
            // fetch_webpage) so those calls auto-attribute via LLMClient centralization.
            val isSystemOrDelegation = tool?.category == ToolCategory.SYSTEM || isDelegationTool(toolCall.name)
            val isInnerLlmTool = toolCall.name in codingToolNames || toolCall.name == "fetch_webpage"
            if (isSystemOrDelegation || isInnerLlmTool) {
                argumentsMap.putIfAbsent(pl.jclab.refio.core.tools.base.ToolInternalParams.TASK_ID, taskId)
                argumentsMap.putIfAbsent(pl.jclab.refio.core.tools.base.ToolInternalParams.SUBTASK_ID, subtaskId)
            }
            if (toolCall.name == "check_code" || toolCall.name == "monitor_process") {
                // check_code decides from these whether it may build and reach the network,
                // monitor_process whether it may stop a process.
                argumentsMap[pl.jclab.refio.core.tools.base.ToolInternalParams.TASK_ID] = taskId
                argumentsMap[pl.jclab.refio.core.tools.base.ToolInternalParams.MODE] = mode.name
            }
            if (isSystemOrDelegation) {
                argumentsMap.putIfAbsent(pl.jclab.refio.core.tools.base.ToolInternalParams.MODE, mode.name)
                argumentsMap.putIfAbsent(pl.jclab.refio.core.tools.base.ToolInternalParams.ITERATION, taskStep)
                profileOverrides?.agentInstanceId?.let {
                    argumentsMap.putIfAbsent(pl.jclab.refio.core.tools.base.ToolInternalParams.AGENT_INSTANCE_ID, it)
                }
                // SESSION_ID is the multi-agent session id when provided (see TurnRequest.emitSessionId);
                // falls back to taskId for single-agent runs.
                argumentsMap.putIfAbsent(pl.jclab.refio.core.tools.base.ToolInternalParams.SESSION_ID, sessionId ?: taskId)
                // AGENT_NAME: subagentName for nested invocations, request.agentName for peer multi-agent.
                val resolvedAgentName = profileOverrides?.subagentName ?: agentName
                resolvedAgentName?.let { argumentsMap.putIfAbsent(pl.jclab.refio.core.tools.base.ToolInternalParams.AGENT_NAME, it) }
                // AGENT_ID accompanies every agent context (subagent or multi-agent peer). Single-agent
                // turns (no overrides, no agentName) keep the previous behavior where AGENT_ID is unset.
                if (profileOverrides != null || resolvedAgentName != null) {
                    argumentsMap.putIfAbsent(pl.jclab.refio.core.tools.base.ToolInternalParams.AGENT_ID, runId)
                }
                profileOverrides?.parentRunId?.let { argumentsMap.putIfAbsent(pl.jclab.refio.core.tools.base.ToolInternalParams.PARENT_RUN_ID, it) }
            }

            // Inject enriched conversation context for LLM-based coding tools
            if (toolCall.name in codingToolNames) {
                val context = buildCodingToolContext(taskId, CODING_TOOL_CONTEXT_TOKENS)
                if (context.isNotBlank()) {
                    argumentsMap["conversation_context"] = context
                    logger.info {
                        "[CODING_CONTEXT] Injected ${context.length} chars (${ContextTokenEstimator.estimateTokens(context)} tokens) into ${toolCall.name}"
                    }
                }
            }

            val toolCallRequest = CoreToolCall(
                name = toolCall.name,
                params = argumentsMap
            )

            val tExecStart = System.currentTimeMillis()
            // Streaming editors snapshot inside ToolExecutor.executeToolsWithStreaming; every other
            // write is snapshotted here, outside the time budget (a large file must not eat it).
            val streamingListener = listener?.takeIf { toolCall.name in streamingToolNames }
            if (streamingListener == null) {
                maybeSnapshotBeforeWrite(taskId, subtaskId, toolCall, tool, _config)
            }
            // Read before the call, compared after it. Covers the streaming editors too, which
            // snapshot themselves further down and would otherwise be the ones missing from the
            // record - they are the tools that rewrite whole files.
            val writeTargetsBefore = captureWriteTargets(toolCall, tool)
            val activity = TurnPause.current(taskId)?.activity
            val entry = activity?.begin(toolCall.name)
            timing.mark("prepare")
            val toolResult = try {
                executeWithBudget(
                    toolName = toolCall.name,
                    timeoutMs = resolveToolTimeoutMs(toolCall.name, _config)
                ) {
                    timing.mark("dispatch")
                    if (streamingListener != null) {
                        val subtask = subtaskRepository.findById(subtaskId)
                            ?: throw IllegalStateException("Subtask not found for tool call: $subtaskId")

                        val executionListener = object : ExecutionEventListener {
                            override fun onToolCodeGenerationStream(
                                step: Subtask,
                                toolName: String,
                                filePath: String,
                                streamContent: String,
                                isComplete: Boolean
                            ) {
                                if (step.id == subtaskId) {
                                    streamingListener.onToolStreamChunk(taskId, toolCall.id, "", streamContent)
                                }
                            }
                        }

                        val executionResult = toolExecutor.executeToolsWithStreaming(
                            toolCalls = listOf(toolCallRequest),
                            subtask = subtask,
                            listener = executionListener
                        )

                        val output = executionResult.outputs.firstOrNull()?.result
                            ?: throw IllegalStateException("Missing tool output for ${toolCall.name}")

                        ToolResult(
                            success = output.success,
                            output = output.output,
                            error = output.error,
                            metadata = output.metadata,
                            filesChanged = output.affectedFiles,
                            nextActionHints = output.nextActionHints,
                            recovery = output.recovery,
                            changeSummary = output.changeSummary
                        )
                    } else {
                        toolExecutor.executeTool(toolCallRequest, taskId).also { timing.mark("execute") }
                    }
                }

            } catch (failure: Throwable) {
                if (entry != null) activity.finish(entry, false, null)
                throw failure
            }
            timing.mark("resume")
            if (entry != null) activity.finish(entry, toolResult.success, toolResult.changeSummary)
            recordFileWrites(taskId, writeTargetsBefore)
            val review = ReviewSession.current(taskId)
            val snapshots = snapshotService
            val change = toolResult.changeSummary
            if (review != null && toolResult.success && change != null && snapshots != null &&
                writeTargetsBefore.size == 1 && change.oldHash != null && change.newHash != null) {
                runCatching {
                    val path = writeTargetsBefore.keys.single()
                    if (writeTargetsBefore[path] != change.oldHash) return@runCatching
                    val group = subtaskRepository.findById(subtaskId)?.snapshotIdBeforeWrite ?: return@runCatching
                    val before = snapshots.getFileContent(group, path) ?: return@runCatching
                    val after = snapshots.currentText(path) ?: return@runCatching
                    if (before.length + after.length <= 512000 &&
                        pl.jclab.refio.core.tools.DiffUtils.sha256(before) == change.oldHash &&
                        pl.jclab.refio.core.tools.DiffUtils.sha256(after) == change.newHash) {
                        review.record(path, before, after)
                    }
                }
            }

            val execMs = System.currentTimeMillis() - tExecStart
            // Delegation tools (invoke_subagent, delegate_to_strong_model) run a whole nested turn
            // loop, so multi-minute durations are expected, not a contention symptom - skip the warning.
            if (execMs >= slowToolWarnMs && !isDelegationTool(toolCall.name)) {
                logger.warn {
                    "[SLOW_TOOL] tool=${toolCall.name} iteration=$iteration execMs=$execMs — tool " +
                        "execution phase exceeded ${slowToolWarnMs}ms. Read-only tool (no LLM call) => " +
                        "suspect VFS/file-lock/dispatcher contention with concurrent RAG indexing; " +
                        "LLM-calling tool => suspect OllamaRequestGate queue behind embeddings."
                }
            }

            if (toolResult.success) {
                val rawOutput = toolResult.output ?: "Success (no output)"
                // Append next-step hints from the tool itself (e.g. grep_search "no matches" hints,
                // file_search "broaden the glob" hints). The agent sees these directly in the
                // tool result, no separate nudge round-trip needed.
                val hintsBlock = toolResult.nextActionHints
                    ?.takeIf { it.isNotEmpty() }
                    ?.joinToString(prefix = "[next-step hints]\n- ", separator = "\n- ")

                // Progressive nudge: if the agent just ran an identical tool call (same
                // name + arguments) that also succeeded, it's burning turns on a loop —
                // common failure mode for small local models (qwen/gemma) which keep
                // retrying `advance_code_editing` with the same description hoping for
                // different output. Detect by comparing against the previous subtask's
                // paramsJson; nudge the agent toward a different approach in-band so it
                // arrives with the tool result rather than via a round-trip.
                val repeatedCallNudge = buildRepeatedCallNudge(
                    taskId = taskId,
                    currentSubtaskId = subtaskId,
                    toolName = toolCall.name,
                    argumentsJson = toolCall.arguments
                )

                val outputWithWarnings = listOfNotNull(rawOutput, hintsBlock, repeatedCallNudge)
                    .joinToString("\n\n")
                val isInvokeSubagent = toolCall.name.equals("invoke_subagent", ignoreCase = true)
                val isDelegateStrong = toolCall.name.equals("delegate_to_strong_model", ignoreCase = true)
                val isMemoryGetSubtaskOutput = toolCall.name.equals("memory", ignoreCase = true)
                    && argumentsMap["action"]?.toString().equals("get_subtask_output", ignoreCase = true)
                val displayOutput = when {
                    isInvokeSubagent -> {
                        val subagentName = argumentsMap["subagent_name"]?.toString()?.trim().orEmpty()
                        val header = if (subagentName.isNotBlank()) {
                            "Subagent [$subagentName] result:"
                        } else {
                            "Subagent result:"
                        }
                        "$header\n\n$outputWithWarnings"
                    }
                    isDelegateStrong -> "Strong model result:\n\n$outputWithWarnings"
                    else -> outputWithWarnings
                }

                val tSummStart = System.currentTimeMillis()
                val summaryToken = GlobalMetrics.beginOperation(
                    OperationInfo.TurnToolSummarization(toolCall.name, iteration)
                )
                // Skip the LLM summarizer entirely when the tool already produced a structured
                // ChangeSummary (write tools). The diff + stats are more informative AND
                // deterministic — no need to spend a WEAK-model call paraphrasing them.
                val previewLimit = ToolOutputFormatting.limit(configService, taskId)
                val structuredChangeSummary = toolResult.changeSummary
                val summaryResult = try {
                    when {
                        isInvokeSubagent || isDelegateStrong || isMemoryGetSubtaskOutput ->
                            ToolResultSummary(displayOutput, wasSummarized = false, 0, 0, 0.0)
                        structuredChangeSummary != null -> {
                            val cs = structuredChangeSummary
                            val deterministic = buildString {
                                if (cs.created) append("Created ") else append("Edited ")
                                append(toolResult.filesChanged?.firstOrNull() ?: "(unknown)")
                                append(" (+${cs.addedLines}/-${cs.removedLines}")
                                cs.replacements?.let { append(", ${it} replacement(s)") }
                                append(")")
                                cs.unifiedDiff?.takeIf { it.isNotBlank() }?.let { diff ->
                                    append("\n```diff\n").append(diff.trimEnd()).append("\n```")
                                }
                                // The summary stands in for the raw output, so it carries what was
                                // appended to that output: the tool's hints and the repeat nudge.
                                listOfNotNull(hintsBlock, repeatedCallNudge).forEach { append("\n\n").append(it) }
                            }
                            ToolResultSummary(deterministic, wasSummarized = true, 0, 0, 0.0)
                        }
                        outputWithWarnings.length <= previewLimit ->
                            ToolResultSummary(outputWithWarnings, wasSummarized = false, 0, 0, 0.0)
                        outputWithWarnings.isNotBlank() ->
                            // Pass argumentsMap so the summarizer can pick the right context
                            // type — e.g. read_file on .json should not run code-analysis prompt.
                            toolResultSummarizer.summarizeToolResult(
                                toolName = toolCall.name,
                                rawOutput = outputWithWarnings,
                                taskId = taskId,
                                toolArgs = argumentsMap
                            )
                        else ->
                            ToolResultSummary(outputWithWarnings, wasSummarized = false, 0, 0, 0.0)
                    }
                } catch (e: Exception) {
                    // Summarizer LLM failure should NOT propagate as a tool execution error.
                    // The tool itself succeeded — fall back to deterministic compression.
                    logger.warn(e) {
                        "[SUMMARIZER_FALLBACK] Summarizer failed for tool=${toolCall.name}, " +
                            "falling back to deterministic compression: ${e.message}"
                    }
                    val compressed = toolResultSummarizer.compressToolResult(
                        outputWithWarnings, null,
                        pl.jclab.refio.core.services.context.CompressionLevel.SUMMARY
                    )
                    ToolResultSummary(compressed, wasSummarized = true, 0, 0, 0.0)
                } finally {
                    GlobalMetrics.endOperation(summaryToken)
                }

                val summMs = System.currentTimeMillis() - tSummStart
                if (summMs >= slowToolWarnMs) {
                    logger.warn {
                        "[SLOW_SUMMARIZER] tool=${toolCall.name} iteration=$iteration summMs=$summMs " +
                            "wasSummarized=${summaryResult.wasSummarized} — WEAK-model tool-result " +
                            "summarizer call was slow. Usual causes: high latency on the WEAK " +
                            "model/provider (cloud API under load), or — for a local WEAK model — " +
                            "queueing on OllamaRequestGate behind RAG embeddings. Check the matching " +
                            "API log latency to tell which."
                    }
                }

                listener?.onToolExecutionCompleted(taskId, toolCall, summaryResult.summary, true)
                val hookNote = afterToolHookNote(taskId, toolCall, mode, success = true, listener, outputWithWarnings)

                timing.mark("postprocess")
                subtaskRepository.updateStatus(subtaskId, TaskStatus.SUCCESS)
                subtaskRepository.updateResult(subtaskId, result = outputWithWarnings, summary = summaryResult.summary)
                logger.debug { "[SUBTASK_SUCCESS] subtaskId=$subtaskId, tool=${toolCall.name}" }

                timing.mark("dbResult")
                workingMemoryIntegration?.recordToolKnowledge(
                    taskId = taskId,
                    toolName = toolCall.name,
                    params = argumentsMap,
                    result = outputWithWarnings,
                    iteration = taskStep,
                    metadata = toolResult.metadata,
                    originId = subtaskId,
                    agentInstanceId = profileOverrides?.agentInstanceId
                )

                // Decide what content to store in conversation history.
                // Raw output is always preserved in subtask for reference.
                val toolDef = toolRegistry.getTool(toolCall.name)
                val isDataProducing = toolDef?.category == ToolCategory.DATA_PRODUCING
                        || toolDef?.category == ToolCategory.FILE_PRODUCING

                val (effectiveContent, effectivelySummarized) = resolveEffectiveContent(
                    rawOutput = outputWithWarnings,
                    summaryText = summaryResult.summary,
                    wasSummarized = summaryResult.wasSummarized,
                    isDataProducing = isDataProducing,
                    toolName = toolCall.name,
                    previewLimit = previewLimit,
                    hasEditDiff = !structuredChangeSummary?.unifiedDiff.isNullOrBlank()
                )
                if (isDataProducing && effectiveContent == outputWithWarnings && summaryResult.wasSummarized) {
                    logger.info {
                        "[TOOL_DATA_PRESERVED] name=${toolCall.name}, rawChars=${outputWithWarnings.length}, " +
                        "summaryChars=${summaryResult.summary.length} (raw preserved, summary in subtask)"
                    }
                }

                logger.info {
                    "[TOOL_EXECUTED] name=${toolCall.name}, " +
                    "summarized=${effectivelySummarized}, dataProducing=$isDataProducing, " +
                    "chars=${outputWithWarnings.length}->${effectiveContent.length}"
                }

                val metadataMap = buildToolResultMetadata(toolCall.name, argumentsMap, toolResult.metadata)
                val metadataJson = metadataMap.takeIf { it.isNotEmpty() }?.let { gson.toJson(it) }

                // Surface sub-LLM usage (advance_code_editing / multi_line_editor) on the
                // TOOL ChatMessage so per-message stats reflect real cost.
                val subTokensIn = (toolResult.metadata?.get("tokens_in") as? Number)?.toInt()
                val subTokensOut = (toolResult.metadata?.get("tokens_out") as? Number)?.toInt()
                val subCost = (toolResult.metadata?.get("cost_usd") as? Number)?.toDouble()

                val resultData = ToolResultData(
                    toolCallId = toolCall.id,
                    subtaskId = subtaskId,
                    content = hookNote?.let { "$effectiveContent\n\n$it" } ?: effectiveContent,
                    isSummarized = effectivelySummarized,
                    success = true,
                    rawOutput = outputWithWarnings,
                    // `rawOutput` above (the tool's own output, before hints/repeatedCallNudge) — NOT
                    // outputWithWarnings, whose nudge embeds a per-call subtask UUID that would defeat
                    // the byte-identical repeated-call abort.
                    loopSignature = rawOutput,
                    metadata = metadataJson,
                    // Structured futile-edit signal for the turn loop (no JSON re-parse): a WRITE tool
                    // sets metadata["noop"]=true when the generated content was identical to the file.
                    noop = (toolResult.metadata?.get("noop") as? Boolean) == true,
                    subTokensIn = subTokensIn,
                    subTokensOut = subTokensOut,
                    subCost = subCost,
                    filesChanged = toolResult.filesChanged.orEmpty()
                )

                return resultData
            } else {
                val errorDetail = toolResult.error
                    ?: toolResult.output?.takeIf { it.isNotBlank() }
                    ?: "Unknown error"
                // Surface tool-provided recovery + next-step hints to the agent so it can
                // attempt a corrected retry instead of guessing or giving up. Lesson 03E04:
                // failed tool results should explain *what to do next*, not just *what failed*.
                val errorText = buildString {
                    append("Error: ").append(errorDetail)
                    toolResult.recovery?.takeIf { it.isNotBlank() }?.let {
                        append("\nRecovery: ").append(it)
                    }
                    toolResult.nextActionHints?.takeIf { it.isNotEmpty() }?.let { hints ->
                        append("\nNext steps:")
                        hints.forEach { append("\n- ").append(it) }
                    }
                    buildRepeatedFileEditNudge(taskId, subtaskId, toolCall.name, toolCall.arguments)?.let {
                        append("\n\n").append(it)
                    }
                    buildRepeatedExecFailureNudge(taskId, subtaskId, toolCall.name)?.let {
                        append("\n\n").append(it)
                    }
                }
                listener?.onToolExecutionCompleted(taskId, toolCall, errorText, false)
                val hookNote = afterToolHookNote(taskId, toolCall, mode, success = false, listener, errorText)

                subtaskRepository.updateStatus(subtaskId, TaskStatus.FAILED)
                subtaskRepository.updateResult(subtaskId, result = null, errorMessage = errorText)
                logger.debug { "[SUBTASK_FAILED] subtaskId=$subtaskId, tool=${toolCall.name}, error=$errorText" }

                logger.info { "[TOOL_EXECUTED] name=${toolCall.name}, success=false" }

                return ToolResultData(
                    toolCallId = toolCall.id,
                    subtaskId = subtaskId,
                    content = hookNote?.let { "$errorText\n\n$it" } ?: errorText,
                    isSummarized = false,
                    success = false,
                    rawOutput = null,
                    // A failed subagent still reports how far it got; keep that for the history
                    // and the run document. Plain failures carry no metadata and stay as before.
                    metadata = toolResult.metadata?.takeIf { it.isNotEmpty() }?.let {
                        gson.toJson(buildToolResultMetadata(toolCall.name, argumentsMap, it))
                    },
                    // A subagent that failed half-way has still changed these.
                    filesChanged = toolResult.filesChanged.orEmpty(),
                    // Negative codes mean the command timed out or never started.
                    commandFailed = (toolResult.exitCode ?: 0) > 0
                )
            }
        } catch (e: CancellationException) {
            // The user stopped the turn. Reporting that as a failed tool would write a fake error
            // into the history and mark the subtask FAILED for work nobody asked to finish. Left
            // RUNNING, the step would show as still working in the steps list.
            runCatching { subtaskRepository.updateStatus(subtaskId, TaskStatus.CANCELED) }
            throw e
        } catch (e: Exception) {
            logger.error(e) { "[TOOL_ERROR] Failed to execute ${toolCall.name}: ${e.message}" }
            val errorText = "Error: ${e.message}"
            listener?.onToolExecutionCompleted(taskId, toolCall, errorText, false)
            hookService?.trigger("after_tool", mapOf(
                "toolName" to toolCall.name,
                "taskId" to taskId,
                "success" to "false",
                "mode" to mode.name
            ), listener)

            subtaskRepository.updateStatus(subtaskId, TaskStatus.FAILED)
            subtaskRepository.updateResult(
                subtaskId,
                result = null,
                errorMessage = errorText,
                errorStacktrace = e.stackTraceToString()
            )
            logger.debug { "[SUBTASK_FAILED] subtaskId=$subtaskId, tool=${toolCall.name}, exception=${e.message}" }

            return ToolResultData(
                toolCallId = toolCall.id,
                subtaskId = subtaskId,
                content = errorText,
                isSummarized = false,
                success = false,
                rawOutput = null,
                metadata = null
            )
        } finally {
            timing.mark("finish")
            if (timing.totalMs >= slowToolWarnMs) {
                logger.warn { "[TOOL_PROFILE] tool=${toolCall.name} iteration=$iteration totalMs=${timing.totalMs} ${timing.phases}" }
            }
            GlobalMetrics.endOperation(toolToken)
        }
    }

    /**
     * Runs the `after_tool` hooks. A hook that blocks cannot undo a call that already ran, so its
     * reason comes back as a note to append to the result the model sees; null when none blocked.
     */
    private suspend fun afterToolHookNote(
        taskId: String,
        toolCall: ToolCallData,
        mode: TaskMode,
        success: Boolean,
        listener: TurnEventListener?,
        resultText: String,
    ): String? {
        val decision = hookService?.decide(
            "after_tool",
            mapOf(
                "toolName" to toolCall.name,
                "taskId" to taskId,
                "success" to success.toString(),
                "mode" to mode.name
            ),
            listener = listener,
            input = HookInput(toolArgs = toolCall.arguments, toolResult = resultText),
        ) ?: return null
        return if (decision.blocked) "Hook note: ${decision.reason ?: "no reason given"}" else null
    }

    /**
     * Runs the steps of a `batch` call in order. Each step becomes its own tool call (id
     * `<batch id>-<n>`) and goes through [executeToolCalls] exactly like a call the model made, so
     * mode permissions, the profile filter, approval, snapshots, hooks and subtasks all apply. A user
     * who rejects a step ends the turn as for any call; the rejection is reported under the batch
     * call's id, the one the model knows.
     */
    private suspend fun executeBatch(
        taskId: String,
        toolCall: ToolCallData,
        subtaskId: String,
        listener: TurnEventListener?,
        iteration: Int,
        config: TurnLoopConfig,
        mode: TaskMode,
        executionMode: ExecutionMode,
        runId: String,
        depth: Int,
        profileOverrides: TurnProfileOverrides?,
        agentName: String?,
        sessionId: String?,
        stateUpdater: ((TurnPhase) -> Unit)?,
    ): ToolResultData {
        subtaskRepository.updateStatus(subtaskId, TaskStatus.RUNNING)
        listener?.onToolExecutionStarted(taskId, toolCall)

        fun finish(content: String, success: Boolean, steps: List<Pair<ToolCallData, ToolResultData>>): ToolResultData {
            listener?.onToolExecutionCompleted(taskId, toolCall, content, success)
            subtaskRepository.updateStatus(subtaskId, if (success) TaskStatus.SUCCESS else TaskStatus.FAILED)
            if (success) {
                subtaskRepository.updateResult(subtaskId, result = content, summary = content)
            } else {
                subtaskRepository.updateResult(subtaskId, result = content, errorMessage = content.lineSequence().first())
            }
            return ToolResultData(
                toolCallId = toolCall.id,
                subtaskId = subtaskId,
                content = content,
                isSummarized = false,
                success = success,
                rawOutput = content,
                loopSignature = content,
                metadata = null,
                filesChanged = steps.flatMap { it.second.filesChanged }.distinct(),
                batchSteps = steps,
            )
        }

        if (toolRegistry.getTool(BatchTool.NAME)?.isAvailable == false) {
            return finish("Error: batch is turned off (tools.batch_enabled=false). Make the calls one by one.", false, emptyList())
        }
        val request = BatchTool.parse(toolCall.arguments).getOrElse {
            return finish("Error: ${it.message}", false, emptyList())
        }

        val stepCap = (BatchTool.TOTAL_OUTPUT_MAX_CHARS / request.steps.size)
            .coerceAtMost(ToolOutputFormatting.limit(configService, taskId))
        val report = StringBuilder()
        val ranSteps = mutableListOf<Pair<ToolCallData, ToolResultData>>()
        val stepResults = mutableMapOf<Int, String>()
        var succeeded = 0
        var failed = 0
        var stopped = false

        for ((index, step) in request.steps.withIndex()) {
            val number = index + 1
            if (stopped) {
                report.append("\n[$number] ${step.tool}: skipped, an earlier step failed")
                continue
            }
            if (GlobalMetrics.isCancelled(taskId)) {
                throw CancellationException("Operation cancelled by user")
            }
            val refusal = batchStepRefusal(step.tool, mode, taskId)
            val arguments = if (refusal == null) BatchTool.substitute(step.args, stepResults, number) else null
            val problem = refusal ?: arguments?.exceptionOrNull()?.message
            val (ok, text) = if (problem != null) {
                false to "Error: $problem"
            } else {
                val stepCall = ToolCallData(id = "${toolCall.id}-$number", name = step.tool, arguments = arguments!!.getOrThrow())
                val stepResult = try {
                    executeToolCalls(
                        taskId = taskId,
                        toolCalls = listOf(stepCall),
                        mode = mode,
                        executionMode = executionMode,
                        listener = listener,
                        iteration = iteration,
                        config = config,
                        profileOverrides = profileOverrides,
                        runId = runId,
                        depth = depth,
                        agentName = agentName,
                        sessionId = sessionId,
                        stateUpdater = stateUpdater,
                    ).single().second
                } catch (e: ToolRejectedException) {
                    val text = "Error: User rejected step $number (${step.tool}) - ${e.reason ?: "no reason"}"
                    listener?.onToolExecutionCompleted(taskId, toolCall, text, false)
                    subtaskRepository.updateStatus(subtaskId, TaskStatus.FAILED)
                    subtaskRepository.updateResult(subtaskId, result = null, errorMessage = text)
                    throw ToolRejectedException(toolName = e.toolName, toolCallId = toolCall.id, reason = e.reason)
                }
                ranSteps += stepCall to stepResult
                if (stepResult.success) {
                    stepResults[number] = stepResult.loopSignature ?: stepResult.rawOutput ?: stepResult.content
                }
                stepResult.success to stepResult.content
            }
            if (ok) succeeded++ else failed++
            report.append("\n[$number] ${step.tool}: ${if (ok) "ok" else "failed"}\n")
            report.append(ToolOutputFormatting.preview(text.trim(), stepCap))
            if (!ok && !request.continueOnError) {
                stopped = true
            }
        }

        val skipped = request.steps.size - succeeded - failed
        val header = "batch: ${request.steps.size} step(s), $succeeded succeeded, $failed failed, $skipped skipped"
        logger.info { "[BATCH] taskId=$taskId call=${toolCall.id} $header" }
        return finish(header + "\n" + report.toString(), failed == 0, ranSteps)
    }

    /**
     * Why a step cannot run as part of a batch, or null when it may. Mirrors what the model is
     * offered in this mode, so a batch never reaches a tool the model could not call directly.
     */
    private fun batchStepRefusal(toolName: String, mode: TaskMode, taskId: String): String? {
        if (toolName == BatchTool.NAME || isDelegationTool(toolName)) {
            return "'$toolName' cannot be a batch step; call it on its own"
        }
        val tool = toolRegistry.getTool(toolName) ?: return "Unknown tool '$toolName'"
        if (mode != TaskMode.AGENT && tool.mode != ToolMode.READ_ONLY) {
            return "Tool '$toolName' changes files or runs commands and is not allowed in ${mode.name} mode"
        }
        if (permissionsService?.getPermission(toolName, mode, taskId) == PermissionLevel.OFF) {
            return "Tool '$toolName' is turned off in ${mode.name} mode"
        }
        return null
    }

    /**
     * Build human-readable description for tool call subtask.
     */
    private fun approvalStatusOf(decision: ToolApprovalService.ApprovalDecision): ApprovalStatus = when (decision) {
        is ToolApprovalService.ApprovalDecision.Approved,
        is ToolApprovalService.ApprovalDecision.ApprovedPrefix,
        is ToolApprovalService.ApprovalDecision.Trusted -> ApprovalStatus.APPROVED
        is ToolApprovalService.ApprovalDecision.ApprovedByRule -> ApprovalStatus.AUTO_APPROVED
        is ToolApprovalService.ApprovalDecision.NotPermitted,
        is ToolApprovalService.ApprovalDecision.Rejected -> ApprovalStatus.SKIPPED
    }

    fun buildToolDescription(toolCall: ToolCallData): String {
        if (toolCall.error != null) {
            return "${toolCall.name}: invalid arguments"
        }
        val params = TurnJsonUtils.parseJsonToMap(toolCall.arguments)

        val keyInfo = when (toolCall.name) {
            "read_file" -> params["path"]?.toString() ?: ""
            "read_directory" -> params["path"]?.toString() ?: ""
            "file_search" -> "pattern: ${params["pattern"]}"
            "grep_search" -> "pattern: ${params["pattern"]}"
            // The approval panel shows this line and nothing else, so it has to carry the command
            // itself - approving a bare "run_terminal_command" is approving an unknown command.
            "run_terminal_command" -> describeCommand(params["command"])
            "run_process_background" -> describeCommand(params["command"])
            "code_editing" -> params["path"]?.toString() ?: ""
            "create_new_file" -> params["path"]?.toString() ?: ""
            "multi_edit" -> "${(params["edits"] as? List<*>)?.size ?: 0} files"
            "multi_line_editor" -> params["path"]?.toString() ?: ""
            "advance_code_editing" -> params["path"]?.toString() ?: ""
            else -> ""
        }

        return if (keyInfo.isNotBlank()) {
            "${toolCall.name}: $keyInfo"
        } else {
            toolCall.name
        }
    }

    /**
     * Check if tool is allowed by profile.
     */
    // Execution gate. Delegates to the single source of truth (incl. the SYSTEM_TOOLS carve-out) so
    // a persona that instructs `think(...)` under a whitelist is not falsely blocked.
    fun isToolAllowedByProfile(toolName: String, profileOverrides: TurnProfileOverrides?): Boolean {
        if (profileOverrides == null) return true
        return pl.jclab.refio.core.subagents.SubagentToolFilter.isToolAllowedUnderProfile(
            toolName, profileOverrides.allowedTools, profileOverrides.disallowedTools
        )
    }

    /**
     * Build a self-correcting error that tells the LLM which tools it actually has. Weak models
     * hallucinate tool names from conversation history — listing the real whitelist lets them
     * recover on the next iteration instead of repeating the same blocked call.
     */
    private fun buildProfileBlockedError(
        toolName: String,
        profileOverrides: TurnProfileOverrides?,
    ): String {
        val allowed = profileOverrides?.allowedTools?.takeIf { it.isNotEmpty() }
        val disallowed = profileOverrides?.disallowedTools?.takeIf { it.isNotEmpty() }
        val scope = profileOverrides?.subagentName?.let { "subagent '$it'" } ?: "current run profile"
        val details = when {
            allowed != null -> {
                val didYouMean = pl.jclab.refio.core.utils.NameSuggestion.closest(toolName, allowed)
                    ?.let { "Did you mean '$it'? " }.orEmpty()
                "${didYouMean}Your available tools are: ${allowed.joinToString(", ")}. Pick one of these or produce a final response."
            }
            disallowed != null -> "This tool is on the blocklist for this profile (${disallowed.joinToString(", ")}). Use a different approach."
            else -> "Check the <available_tools> section and use only tools listed there."
        }
        return "Error: Tool '$toolName' is not available to the $scope. $details"
    }

    /**
     * Count write tool calls in list.
     */
    fun countWriteToolCalls(toolCalls: List<ToolCallData>): Int {
        return toolCalls.count { isWriteTool(it.name) }
    }

    /**
     * Count only calls that produce a real FILE deliverable (edit/create), excluding the execution
     * tools (run_code / run_terminal_command). A `mkdir`/`ls`/build via run_terminal_command is
     * mode=WRITE for approval but leaves no file, so it must not be mistaken for a delivered turn.
     */
    fun countFileWriteToolCalls(toolCalls: List<ToolCallData>): Int {
        return toolCalls.count { isFileWriteTool(it.name) }
    }

    /**
     * File-write calls that landed, for the turn's deliverable tally. See [countLandedCalls] for
     * why the results, and not the requests, decide this.
     */
    fun countLandedFileWriteToolCalls(
        toolCalls: List<ToolCallData>,
        toolResults: List<ToolResultData>,
    ): Int = countLandedCalls(toolCalls, toolResults) { isFileWriteTool(it) }

    fun countVerificationToolCalls(toolCalls: List<ToolCallData>): Int {
        return toolCalls.count { isVerificationTool(it.name) }
    }

    /** A read-only / self-verification tool (compile/run, check, search, read, diff) - never a deliverable itself. */
    fun isVerificationTool(toolName: String): Boolean =
        toolName in setOf("run_terminal_command", "grep_search", "read_file", "view_diff", "check_code")

    /**
     * A WRITE tool that actually produces a FILE deliverable (edit/create). Excludes the execution
     * tools (run_code / run_terminal_command) which are mode=WRITE for approval purposes but produce
     * no file - so a loop of failing commands with no real edit is never mistaken for a delivered turn.
     */
    fun isFileWriteTool(toolName: String): Boolean =
        isWriteTool(toolName) && toolName !in EXECUTION_TOOL_NAMES && toolName !in NON_PROJECT_WRITE_TOOL_NAMES

    /**
     * Count information-gathering calls (reads/searches) in a batch. Feeds the consolidation
     * nudge's "long read-only spree" counter. See [isGatheringCall].
     */
    fun countGatheringToolCalls(toolCalls: List<ToolCallData>): Int =
        toolCalls.count {
            val tool = toolRegistry.getTool(it.name)
            isGatheringCall(it.name, tool?.mode, tool?.category)
        }

    /**
     * True when a batch wrote/persisted/delivered/delegated — i.e. did something other than pure
     * reading — so the read-only spree counter should reset. See [isConsolidationProgressCall].
     */
    fun batchMakesConsolidationProgress(
        toolCalls: List<ToolCallData>,
        noopCallIds: Set<String> = emptySet()
    ): Boolean =
        toolCalls.any {
            val tool = toolRegistry.getTool(it.name)
            isConsolidationProgressCall(it.name, tool?.mode, tool?.category, isNoopWrite = it.id in noopCallIds)
        }

    /**
     * Check if tool is WRITE type.
     */
    fun isWriteTool(toolName: String): Boolean {
        return toolRegistry.getTool(toolName)?.mode == ToolMode.WRITE
    }

    private fun injectNestedSubagentMetadata(
        args: MutableMap<String, Any>,
        toolCall: ToolCallData,
        taskId: String,
        mode: TaskMode,
        executionMode: ExecutionMode,
        runId: String,
        depth: Int,
        profileOverrides: TurnProfileOverrides?,
        listener: TurnEventListener? = null
    ) {
        if (!isDelegationTool(toolCall.name)) return

        val chain = (profileOverrides?.subagentChain.orEmpty() + listOfNotNull(profileOverrides?.subagentName))
            .distinct()

        args[ToolInternalParams.TASK_ID] = taskId
        args[ToolInternalParams.MODE] = mode.name
        args[ToolInternalParams.EXECUTION_MODE] = executionMode.name
        args[ToolInternalParams.PARENT_RUN_ID] = runId
        args[ToolInternalParams.PARENT_DEPTH] = depth
        args[ToolInternalParams.SUBAGENT_CHAIN] = chain

        // Inject the turn event listener so the subagent can stream progress back to the UI
        if (listener != null) args[ToolInternalParams.TURN_EVENT_LISTENER] = listener
    }

    /**
     * Build enriched context for coding tools (advance_code_editing, multi_line_editor).
     *
     * Combines multiple context sources to give the coding LLM a fuller picture:
     * 1. Task description (what the user asked for)
     * 2. Recent conversation messages (user requests + assistant reasoning, no tool outputs)
     * 3. Working memory (facts from previous tool executions)
     */
    private fun buildCodingToolContext(taskId: String, maxTokens: Int): String {
        val sb = StringBuilder()
        var tokensUsed = 0

        // 1. Task description — gives the coding LLM the "big picture"
        val taskDescBudget = maxTokens / 4  // ~25% for task description
        if (taskRepository != null) {
            try {
                val task = transaction { taskRepository.findById(taskId) }
                if (task != null && task.name.isNotBlank()) {
                    val taskSection = "<TASK_DESCRIPTION>\n${task.name}\n</TASK_DESCRIPTION>\n\n"
                    val truncated = ContextTokenEstimator.truncateToTokens(taskSection, taskDescBudget)
                    sb.append(truncated)
                    tokensUsed += ContextTokenEstimator.estimateTokens(truncated)
                }
            } catch (e: Exception) {
                logger.warn { "[CODING_CONTEXT] Failed to fetch task description: ${e.message}" }
            }
        }

        // 2. Recent conversation messages — user intent + assistant reasoning
        val conversationBudget = maxTokens / 2  // ~50% for conversation
        if (chatMessageRepository != null) {
            try {
                val messages = transaction { chatMessageRepository.findByTaskId(taskId) }
                // Filter: only USER and ASSISTANT messages with text content (skip tool results)
                val relevantMessages = messages.filter { msg ->
                    msg.role in setOf(MessageRole.USER, MessageRole.ASSISTANT) &&
                        msg.content.isNotBlank() &&
                        msg.toolCallId == null  // skip tool result messages
                }

                if (relevantMessages.isNotEmpty()) {
                    val conversationSb = StringBuilder("<CONVERSATION_HISTORY>\n")
                    // Take last N messages that fit in budget, newest first then reverse
                    val selected = mutableListOf<String>()
                    var conversationTokens = ContextTokenEstimator.estimateTokens(conversationSb.toString())

                    for (msg in relevantMessages.asReversed()) {
                        val roleLabel = when (msg.role) {
                            MessageRole.USER -> "User"
                            MessageRole.ASSISTANT -> "Assistant"
                            else -> continue
                        }
                        // For assistant messages, skip tool-call-only messages (no readable content)
                        val content = msg.content.trim()
                        if (content.isEmpty()) continue

                        // Truncate long assistant messages (they may contain verbose reasoning)
                        val maxMsgTokens = if (msg.role == MessageRole.ASSISTANT) 400 else 600
                        val truncatedContent = ContextTokenEstimator.truncateToTokens(content, maxMsgTokens)

                        val line = "$roleLabel: $truncatedContent"
                        val lineTokens = ContextTokenEstimator.estimateTokens(line)
                        if (conversationTokens + lineTokens > conversationBudget) break

                        selected.add(line)
                        conversationTokens += lineTokens
                    }

                    if (selected.isNotEmpty()) {
                        selected.reverse()  // chronological order
                        for (line in selected) {
                            conversationSb.appendLine(line)
                        }
                        conversationSb.append("</CONVERSATION_HISTORY>\n\n")
                        sb.append(conversationSb)
                        tokensUsed += conversationTokens
                    }
                }
            } catch (e: Exception) {
                logger.warn { "[CODING_CONTEXT] Failed to fetch conversation: ${e.message}" }
            }
        }

        // 3. Working memory — facts from tool executions (files read, changes made, search results)
        val workingMemoryBudget = maxTokens - tokensUsed
        if (workingMemoryIntegration != null && workingMemoryBudget > 100) {
            val wmSection = workingMemoryIntegration.buildWorkingMemorySection(
                taskId = taskId,
                _query = "",
                maxTokens = workingMemoryBudget
            )
            if (wmSection.isNotBlank()) {
                sb.append(wmSection)
            }
        }

        return sb.toString().trim()
    }

    private fun buildToolResultMetadata(
        toolName: String,
        argumentsMap: Map<String, Any>,
        toolMetadata: Map<String, Any>?
    ): Map<String, Any> {
        val merged = mutableMapOf<String, Any>()
        if (toolMetadata != null) {
            merged.putAll(toolMetadata)
        }

        merged.putIfAbsent("tool_name", toolName)

        if (toolName.equals("invoke_subagent", ignoreCase = true)) {
            val subagentName = argumentsMap["subagent_name"]?.toString()?.trim().orEmpty()
            if (subagentName.isNotBlank()) {
                merged.putIfAbsent("subagent_name", subagentName)
            }
        }

        return merged
    }

}
