package pl.jclab.refio.cli.acp

import kotlinx.coroutines.Deferred
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.services.turn.ApprovalText
import pl.jclab.refio.core.services.turn.ProposedChange
import pl.jclab.refio.core.services.turn.ProposedChangeBuilder
import pl.jclab.refio.core.services.turn.TurnEventListener
import pl.jclab.refio.core.services.turn.TurnJsonUtils
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/** One ACP session = one Refio task. */
class AcpSession(
    val id: String,
    val cwd: Path,
    @Volatile var mode: TaskMode,
    private val peer: AcpPeer,
) {
    @Volatile var turn: Deferred<TurnResult>? = null
    @Volatile var cancelRequested: Boolean = false
    /** True once the session told the user which of the project's commands are off. */
    @Volatile var trustNoticeSent: Boolean = false

    /** Tool calls the IDE already knows about, so a later report updates them instead of adding a duplicate. */
    private val announced: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val diffs = ConcurrentHashMap<String, JsonObject>()
    private val diffBuilder = ProposedChangeBuilder(cwd)

    fun update(update: JsonObject) {
        peer.notify("session/update", buildJsonObject {
            put("sessionId", id)
            put("update", update)
        })
    }

    fun sendText(text: String) {
        update(buildJsonObject {
            put("sessionUpdate", "agent_message_chunk")
            put("content", AcpMappings.textBlock(text))
        })
    }

    /**
     * Reports a tool call the first time Refio mentions it (approval prompt or execution start);
     * returns the `ToolCall` body so a permission request can reuse it.
     */
    fun announceToolCall(
        toolCallId: String,
        toolName: String,
        arguments: Map<String, Any>,
        status: String,
        knownChange: ProposedChange? = null,
        /** The user is about to decide, so a call the diff does not show whole is spelled out. */
        forApproval: Boolean = false,
    ): JsonObject {
        val change = knownChange ?: diffBuilder.build(toolName, arguments)
        val diff = change?.let { AcpMappings.diffContent(it, cwd) }?.also { diffs[toolCallId] = it }
        val body = buildJsonObject {
            put("toolCallId", toolCallId)
            put("title", AcpMappings.toolTitle(toolName, arguments))
            put("kind", AcpMappings.toolKind(toolName))
            put("status", status)
            put("rawInput", rawInput(arguments))
            put("locations", buildJsonArray {
                AcpMappings.toolLocations(arguments, cwd).forEach { path -> add(buildJsonObject { put("path", path) }) }
            })
            val wholeCall = if (forApproval && change?.newContent == null) AcpMappings.textContent(ApprovalText.arguments(arguments)) else null
            if (diff != null || wholeCall != null) put("content", buildJsonArray { listOfNotNull(diff, wholeCall).forEach { add(it) } })
        }
        if (announced.add(toolCallId)) {
            update(buildJsonObject {
                put("sessionUpdate", "tool_call")
                body.forEach { (k, v) -> put(k, v) }
            })
        } else {
            updateToolCall(toolCallId, status, null)
        }
        return body
    }

    fun updateToolCall(toolCallId: String, status: String, text: String?) {
        update(buildJsonObject {
            put("sessionUpdate", "tool_call_update")
            put("toolCallId", toolCallId)
            put("status", status)
            if (text != null) {
                put("content", buildJsonArray {
                    diffs[toolCallId]?.let { add(it) }
                    add(AcpMappings.textContent(AcpMappings.clip(text)))
                })
            }
        })
    }

    fun isAnnounced(toolCallId: String): Boolean = toolCallId in announced

    /**
     * Replays a stored conversation (`session/load`) as the updates a live turn would have sent:
     * the user's words, the agent's answers, and each tool call with its clipped result. Harness and
     * system rows are the agent's own bookkeeping and stay out; diffs are not rebuilt, since the
     * files have changed since.
     */
    fun replay(history: List<AcpHistoryEntry>) {
        for (entry in history) {
            when (entry.role) {
                MessageRole.USER -> if (entry.content.isNotBlank()) {
                    update(buildJsonObject {
                        put("sessionUpdate", "user_message_chunk")
                        put("content", AcpMappings.textBlock(entry.content))
                    })
                }
                MessageRole.ASSISTANT -> {
                    val text = AcpMappings.storedAnswerText(entry.content)
                    if (text.isNotBlank()) sendText(text)
                    entry.toolCalls.filter { it.name.isNotBlank() }.forEach { call ->
                        val arguments = TurnJsonUtils.parseJsonToMap(call.arguments)
                        if (announced.add(call.id)) {
                            update(buildJsonObject {
                                put("sessionUpdate", "tool_call")
                                put("toolCallId", call.id)
                                put("title", AcpMappings.toolTitle(call.name, arguments))
                                put("kind", AcpMappings.toolKind(call.name))
                                put("status", "pending")
                                put("rawInput", rawInput(arguments))
                            })
                        }
                    }
                }
                MessageRole.TOOL -> {
                    val id = entry.toolCallId ?: continue
                    if (id !in announced) continue
                    val output = entry.rawOutput?.takeIf { it.isNotBlank() } ?: entry.content
                    updateToolCall(id, if (output.startsWith("Error:")) "failed" else "completed", output)
                }
                MessageRole.SYSTEM -> Unit
            }
        }
    }

    /** Bridges Refio's turn events to `session/update` notifications for this session. */
    fun listener(): TurnEventListener = object : TurnEventListener {
        override fun onToolExecutionStarted(taskId: String, toolCall: ToolCallData) {
            if (isAnnounced(toolCall.id)) {
                updateToolCall(toolCall.id, "in_progress", null)
            } else {
                announceToolCall(toolCall.id, toolCall.name, TurnJsonUtils.parseJsonToMap(toolCall.arguments), "in_progress")
            }
        }

        override fun onToolExecutionCompleted(taskId: String, toolCall: ToolCallData, result: String, success: Boolean) {
            // Some calls fail before they ever start (unknown tool, blocked by a rule).
            if (!isAnnounced(toolCall.id)) {
                announceToolCall(toolCall.id, toolCall.name, TurnJsonUtils.parseJsonToMap(toolCall.arguments), "in_progress")
            }
            updateToolCall(toolCall.id, if (success) "completed" else "failed", result)
        }

        override fun onHookNotice(taskId: String, message: String) {
            sendText("\n\u2691 hook: $message\n")
        }

        override fun onNotice(taskId: String, message: String) {
            sendText("\n$message\n")
        }

        override fun onTurnCompleted(taskId: String, result: TurnResult, runId: String, parentRunId: String?, depth: Int) {}
    }

    private fun rawInput(arguments: Map<String, Any>): JsonElement = TurnJsonUtils.parseMapToJsonElement(arguments)
}
