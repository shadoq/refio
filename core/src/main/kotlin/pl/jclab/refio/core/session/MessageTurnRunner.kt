package pl.jclab.refio.core.session

import kotlinx.coroutines.CancellationException
import pl.jclab.refio.api.models.ContextReference
import pl.jclab.refio.core.api.StreamCallback
import pl.jclab.refio.core.api.TurnRequest
import pl.jclab.refio.core.api.routers.ChatRouter
import pl.jclab.refio.core.api.routers.LongTaskRouter
import pl.jclab.refio.core.db.ExecutionMode
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.TaskStatus
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.debug.TurnStopReason
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.models.api.ChatRequest
import pl.jclab.refio.core.models.api.ChatResponse
import pl.jclab.refio.core.models.api.LLMParams
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.services.longtask.LongTaskListener
import pl.jclab.refio.core.services.longtask.LongTaskState
import pl.jclab.refio.core.services.longtask.LongTaskStatus
import pl.jclab.refio.core.services.longtask.RoundRecord
import pl.jclab.refio.core.services.turn.TurnEventListener
import pl.jclab.refio.core.subagents.SubagentRouter

private val logger = dualLogger("MessageTurnRunner")

/** One message the user sent to a task, as every front end hands it to [MessageTurnRunner]. */
data class MessageTurn(
    val taskId: String,
    val mode: TaskMode,
    val input: String,
    val executionMode: ExecutionMode = ExecutionMode.AUTO,
    val contextRefs: List<ContextReference> = emptyList(),
    val model: String? = null,
    val provider: String? = null,
    /** Continue the task's stopped long task with its next round instead of sending [input]. */
    val resume: Boolean = false,
)

/** What each front end shows on its own while the message runs. */
data class MessageTurnHooks(
    /** Live tokens of the reply; null asks the provider for one non-streamed answer. */
    val streamCallback: StreamCallback? = null,
    val turnListener: TurnEventListener? = null,
    val longTaskListener: LongTaskListener? = null,
)

/** How a message ended. */
sealed class MessageTurnOutcome {
    /** A CHAT reply; the chat service has already recorded the task's status. */
    data class Chat(val response: ChatResponse) : MessageTurnOutcome() {
        val tokensIn: Int get() = response.costs.tokensIn
        val tokensOut: Int get() = response.costs.tokensOut
        val cost: Double get() = response.costs.usdEst
        val cachedTokens: Int get() = response.costs.cachedTokens
    }

    /**
     * A PLAN or AGENT turn, or the rounds of a long task. [status] is what the task now shows in
     * history; [loop] is the long task's state when this message ran in rounds.
     */
    data class Turn(val result: TurnResult, val status: TaskStatus, val loop: LongTaskState?) : MessageTurnOutcome()

    /** A resume found no stopped long task; nothing ran and the task is unchanged. */
    object NothingToResume : MessageTurnOutcome()
}

/**
 * Runs a user's message the same way for the IDE, the TUI, headless runs and ACP: CHAT goes to the
 * chat service; PLAN and AGENT run a single turn, or rounds until the task's end condition holds,
 * with `@name` running that subagent. The task's status in history is set here, also when the
 * message is stopped or fails. What a front end shows stays in the front end.
 */
class MessageTurnRunner(
    private val chatRouter: ChatRouter,
    private val longTaskRouter: LongTaskRouter,
    private val subagentRouter: SubagentRouter?,
    private val taskRepository: TaskRepository,
) {

    /**
     * Runs [turn]. A stop rethrows the [CancellationException] after marking the task CANCELED; any
     * other error is rethrown after marking it FAILED.
     */
    suspend fun run(turn: MessageTurn, hooks: MessageTurnHooks = MessageTurnHooks()): MessageTurnOutcome {
        logger.info {
            "[MESSAGE_TURN] taskId=${turn.taskId}, mode=${turn.mode}, resume=${turn.resume}, inputChars=${turn.input.length}, " +
                "contextRefs=${turn.contextRefs.size}, model=${turn.model ?: "auto"}"
        }
        return try {
            when (turn.mode) {
                TaskMode.CHAT -> if (turn.resume) MessageTurnOutcome.NothingToResume else runChat(turn, hooks)
                TaskMode.PLAN, TaskMode.AGENT -> runAgentTurn(turn, hooks)
            }
        } catch (e: CancellationException) {
            markStatus(turn.taskId, TaskStatus.CANCELED)
            throw e
        } catch (e: Exception) {
            markStatus(turn.taskId, TaskStatus.FAILED)
            throw e
        }
    }

    private suspend fun runChat(turn: MessageTurn, hooks: MessageTurnHooks): MessageTurnOutcome.Chat {
        val response = chatRouter.chat(
            request = ChatRequest(
                taskId = turn.taskId,
                mode = turn.mode,
                input = turn.input,
                contextRefs = turn.contextRefs,
                params = LLMParams(model = turn.model, provider = turn.provider),
            ),
            stream = hooks.streamCallback != null,
            onChunk = hooks.streamCallback,
        )
        return MessageTurnOutcome.Chat(response)
    }

    private suspend fun runAgentTurn(turn: MessageTurn, hooks: MessageTurnHooks): MessageTurnOutcome {
        if (turn.resume && (turn.mode != TaskMode.AGENT || !longTaskRouter.canResume(turn.taskId))) {
            return MessageTurnOutcome.NothingToResume
        }
        val statusBefore = if (turn.resume) taskRepository.findById(turn.taskId)?.status else null
        // History shows the task as running for the whole turn, not as NEW until it ends.
        markStatus(turn.taskId, TaskStatus.RUNNING)

        val base = TurnRequest(
            taskId = turn.taskId,
            userInput = turn.input,
            mode = turn.mode,
            executionMode = turn.executionMode,
            model = turn.model,
            provider = turn.provider,
            userContextRefs = turn.contextRefs,
        )
        // `@name prompt` runs that subagent on its own prompt, tools and model. A resumed loop works
        // on the task's original request, so the continue text is never a subagent call.
        val request = if (turn.resume) base else subagentRouter?.toSubagentTurnRequest(base) ?: base
        val rounds = RoundWatch(hooks.longTaskListener)
        val result = if (turn.resume) {
            longTaskRouter.resume(request, hooks.streamCallback, hooks.turnListener, rounds)
        } else {
            longTaskRouter.runTurnOrLoop(request, hooks.streamCallback, hooks.turnListener, rounds)
        }
        if (result == null) {
            // Another process took the loop between the check above and the resume.
            statusBefore?.let { markStatus(turn.taskId, it) }
            return MessageTurnOutcome.NothingToResume
        }
        val loop = if (turn.resume || rounds.looped) longTaskRouter.state(turn.taskId) else null
        val status = taskStatusAfter(result, loop)
        markStatus(turn.taskId, status)
        logger.info {
            "[MESSAGE_TURN] done: taskId=${turn.taskId}, status=$status, iterations=${result.iterations}" +
                (loop?.let { ", rounds=${it.roundsDone}" } ?: "")
        }
        return MessageTurnOutcome.Turn(result, status, loop)
    }

    /** A status the history cannot show is logged; the turn's own outcome still reaches the caller. */
    private fun markStatus(taskId: String, status: TaskStatus) {
        runCatching { taskRepository.update(id = taskId, status = status) }
            .onFailure { logger.warn(it) { "[MESSAGE_TURN] Failed to mark task $status for $taskId" } }
    }

    /** Passes rounds on to the front end and notes whether this message ran in rounds at all. */
    private class RoundWatch(private val outer: LongTaskListener?) : LongTaskListener {
        @Volatile
        var looped = false
            private set

        override fun onRoundStarted(round: Int, state: LongTaskState) {
            looped = true
            outer?.onRoundStarted(round, state)
        }

        override fun onRoundFinished(record: RoundRecord, state: LongTaskState) {
            outer?.onRoundFinished(record, state)
        }

        override fun onAttemptsProgress(line: String) {
            outer?.onAttemptsProgress(line)
        }
    }
}

/**
 * The task status a finished turn leaves behind in history. When the message ran in rounds, the
 * loop's outcome in [loop] decides: only a loop that reached its condition is a success, and the
 * last round ending cleanly says nothing when the check still fails.
 */
internal fun taskStatusAfter(result: TurnResult, loop: LongTaskState? = null): TaskStatus = when {
    loop != null -> when (loop.status) {
        LongTaskStatus.SUCCEEDED -> TaskStatus.SUCCESS
        LongTaskStatus.CANCELLED -> TaskStatus.CANCELED
        else -> TaskStatus.INCOMPLETE
    }
    // Stop pressed between the model's steps, or between two rounds of a long task.
    result.stopReason == TurnStopReason.CANCELLED -> TaskStatus.CANCELED
    result.incomplete -> TaskStatus.INCOMPLETE
    result.success -> TaskStatus.SUCCESS
    else -> TaskStatus.FAILED
}
