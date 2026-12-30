package pl.jclab.refio.core.services.turn

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.security.RegexSafetyValidator
import pl.jclab.refio.core.tools.security.CommandPrefixPolicy
import java.util.concurrent.ConcurrentHashMap

private val logger = dualLogger("ToolApprovalService")

/**
 * Manages tool approval flow for PermissionLevel.ASK.
 *
 * When a tool requires approval, TurnToolExecutor calls [requestApproval] which suspends
 * until the UI resolves via [resolveApproval]. Session-level trust rules allow auto-approval
 * for previously trusted tool+pattern combinations, and the command prefixes the user approved
 * for the project ([commandPrefixes]) let matching terminal commands through without a prompt.
 *
 * A terminal command is never trusted as a whole tool: "trust" for `run_terminal_command` or
 * `run_process_background` trusts the command's prefix only (`./gradlew test`), since one click
 * used to let every later command of the session run unseen.
 */
class ToolApprovalService(
    /**
     * Timeout in milliseconds for user to respond. 0 = no timeout. Default: 5 minutes.
     *
     * Settable because the router builds this service before the caller knows who answers: an IDE
     * client (ACP) has its own cancel button and a person who may step away, so it turns the
     * timeout off rather than let a request expire into a silent rejection.
     */
    @Volatile var approvalTimeoutMs: Long = DEFAULT_TIMEOUT_MS
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS = 5 * 60 * 1000L // 5 minutes
    }

    /**
     * The command prefixes approved for this service's project; null when there is no project (or
     * in tests that do not need them). Settable for the same reason as [approvalTimeoutMs]: the
     * router builds this service before the configuration it reads from.
     */
    @Volatile var commandPrefixes: CommandPrefixGate? = null

    /**
     * False when another gate decides alone, as the headless `--auto-approve` pattern does: the
     * prefixes the user approved in the IDE or the TUI, and the ALLOW command rules, then let
     * nothing through.
     */
    @Volatile var approvedPrefixesApply: Boolean = true

    /**
     * The level a call is handled at once the command rules are applied to the tool's [level]:
     * an ASK rule asks even when the tool is ON, an ALLOW rule runs a safe command of a tool set
     * to ASK without asking (see [CommandRuleApproval]).
     */
    fun approvalLevel(
        toolName: String,
        arguments: Map<String, Any?>,
        level: pl.jclab.refio.core.services.PermissionLevel,
        projectRoot: java.nio.file.Path? = null,
    ): pl.jclab.refio.core.services.PermissionLevel =
        CommandRuleApproval.level(
            level, toolName, arguments, commandPrefixes?.decisionMatcher(), approvedPrefixesApply, projectRoot = projectRoot,
        )

    data class ApprovalRequest(
        val requestId: String,
        val taskId: String,
        val toolName: String,
        val arguments: Map<String, Any>,
        val description: String,
        /** Concrete file change for editing tools, so the UI can show a diff before the write. */
        val proposedChange: ProposedChange? = null,
        /**
         * For a terminal command: the prefix "trust" and "always allow in this project" would
         * approve, shown to the user word for word. Null when no prefix can be offered safely
         * (a chained command, a shell, `sudo` ...); then only a one-time approval is offered.
         * Filled in by [requestApproval].
         */
        val commandPrefix: List<String>? = null,
        /** The folder the command runs in; a git command is checked against its repository settings. */
        val projectRoot: java.nio.file.Path? = null,
    )

    sealed class ApprovalDecision {
        /** One-time approval by a person — next time we ask again */
        data object Approved : ApprovalDecision()

        /**
         * Approved without asking anyone: a session trust rule, an approved command prefix or the
         * headless `--auto-approve` pattern. Kept apart from [Approved] so the record of the call
         * says no person looked at it.
         */
        data class ApprovedByRule(val rule: String) : ApprovalDecision()

        /**
         * Approve + remember for the session. [commandPrefix] limits the rule to terminal commands
         * starting with those words; otherwise [argsPattern] is matched against the arguments, and
         * with neither every usage of the tool is trusted (refused for terminal commands).
         */
        data class Trusted(
            val toolName: String,
            val argsPattern: Regex? = null,
            val commandPrefix: List<String>? = null,
        ) : ApprovalDecision()

        /**
         * Approve this call and keep approving commands that start with [prefix] in this project,
         * in later sessions too.
         */
        data class ApprovedPrefix(val prefix: List<String>) : ApprovalDecision()

        /** Reject — stops the agent loop, returns to user prompt */
        data class Rejected(val reason: String? = null) : ApprovalDecision()

        /**
         * Deny this one call and let the turn continue.
         *
         * A policy refusing one command is a different speech act from a human clicking reject: the
         * human is saying "stop working", a rule is saying "not that way". Both used to end the turn,
         * which in a headless run meant a single unmatched command killed everything after it -
         * measured on the e2e set, four runs were scored as failures after they had already written
         * their deliverable and were only cleaning up.
         *
         * The denial is handed back to the model as a failed tool result, so it can pick another
         * route the way it does with any other refusal.
         */
        data class NotPermitted(val reason: String? = null) : ApprovalDecision()
    }

    /**
     * A session trust rule as a UI lists it. [argsPattern] is the regex source matched against the
     * call's arguments rendered as `key=value` pairs; [commandPrefix] the words a trusted command
     * starts with; both null means every call of the tool is trusted.
     */
    data class TrustRuleView(val toolName: String, val argsPattern: String?, val commandPrefix: List<String>? = null)

    /** One session trust rule; see [ApprovalDecision.Trusted]. */
    private data class SessionTrustRule(val argsPattern: Regex?, val commandPrefix: List<String>?)

    private data class PendingEntry(
        val request: ApprovalRequest,
        val deferred: CompletableDeferred<ApprovalDecision>,
        /**
         * Completed once this request is the one the user can actually act on (the head of the
         * queue, which is all either UI renders) or once it leaves the queue for any other reason.
         */
        val exposed: CompletableDeferred<Unit> = CompletableDeferred()
    )

    /**
     * Pending requests: requestId → (request + deferred), in arrival order. A LinkedHashMap, not a
     * ConcurrentHashMap: requests are shown one at a time, so an arbitrary hash order decided which
     * one the user saw and could starve the rest. Every access is inside [pendingLock].
     */
    private val pending = LinkedHashMap<String, PendingEntry>()
    private val pendingLock = Any()

    /** Session-level trust rules: toolName → rules (no pattern and no prefix = unconditional trust) */
    private val sessionTrustRules = ConcurrentHashMap<String, MutableList<SessionTrustRule>>()
    private val sessionTrustRulesLock = Any()

    private val _pendingRequests = MutableStateFlow<List<ApprovalRequest>>(emptyList())
    val pendingRequests: StateFlow<List<ApprovalRequest>> = _pendingRequests.asStateFlow()

    /**
     * Request approval from the user. Suspends until [resolveApproval] is called.
     * If a command prefix approved for the project or a session trust rule covers the call,
     * returns [ApprovalDecision.ApprovedByRule] immediately.
     */
    suspend fun requestApproval(request: ApprovalRequest): ApprovalDecision {
        val command = CommandPrefixPolicy.commandOf(request.toolName, request.arguments)
        val gate = commandPrefixes
        // A git command of a repository whose settings name a program (`core.fsmonitor` ...) runs
        // that program; the model can write those settings, so no saved prefix covers it.
        val asksAboutChain = command != null && gate?.decisionMatcher()?.asksAboutChain(command) == true
        val prefixesCover = command != null && !asksAboutChain &&
            !pl.jclab.refio.core.tools.security.RepositoryGitConfig.chainRunsRepositoryPrograms(command, request.projectRoot)
        val trustRules = synchronized(sessionTrustRulesLock) {
            sessionTrustRules[request.toolName]?.toList().orEmpty()
        }
        val trustedPrefixes = trustRules.mapNotNull { it.commandPrefix }
        if (prefixesCover && command != null && gate != null && approvedPrefixesApply) {
            val prefix = gate.approvingPrefix(command, request.projectRoot, trustedPrefixes)
            if (prefix != null) {
                logger.info { "[APPROVAL] Auto-approved by prefix '${CommandPrefixPolicy.display(prefix)}' (${request.toolName})" }
                return ApprovalDecision.ApprovedByRule("approved command prefix: ${CommandPrefixPolicy.display(prefix)}")
            }
        }

        if (trustRules.isNotEmpty()) {
            val argsString = serializeArgs(request.arguments)
            val isTrusted = trustRules.any { rule ->
                when {
                    rule.commandPrefix != null ->
                        prefixesCover && command != null && CommandPrefixPolicy.matches(command, trustedPrefixes, gate?.blockMatcher() ?: CommandPrefixPolicy.builtInBlockMatcher, projectRoot = request.projectRoot)
                    rule.argsPattern != null -> rule.argsPattern.containsMatchIn(argsString)
                    else -> true
                }
            }
            if (isTrusted) {
                logger.info { "[APPROVAL] Auto-approved ${request.toolName} (session trust)" }
                return ApprovalDecision.ApprovedByRule("session trust")
            }
        }

        val shown = if (command != null && request.commandPrefix == null && !asksAboutChain) {
            request.copy(commandPrefix = gate?.derivePrefix(command, request.projectRoot, trustedPrefixes) ?: CommandPrefixPolicy.derive(command))
        } else {
            request
        }
        val deferred = CompletableDeferred<ApprovalDecision>()
        val entry = PendingEntry(shown, deferred)
        synchronized(pendingLock) {
            pending[shown.requestId] = entry
            publishPending()
        }

        logger.info { "[APPROVAL] Waiting for user decision on ${shown.toolName} (requestId=${shown.requestId})" }

        return try {
            // Concurrent tool calls (parallel subagents) queue up, but only the head is rendered.
            // Timing out a request the user was never shown rejects it behind their back, so the
            // clock measures the time it was on screen, not the time it spent waiting in line.
            entry.exposed.await()
            if (approvalTimeoutMs > 0) {
                withTimeout(approvalTimeoutMs) { deferred.await() }
            } else {
                deferred.await()
            }
        } catch (_: TimeoutCancellationException) {
            logger.warn { "[APPROVAL] Timeout after ${approvalTimeoutMs}ms for ${shown.toolName}" }
            ApprovalDecision.Rejected("Approval timeout (${approvalTimeoutMs / 1000}s)")
        } finally {
            synchronized(pendingLock) {
                pending.remove(shown.requestId)
                publishPending()
            }
        }
    }

    /**
     * Republish the queue and hand the head its exposure signal. Must be called while holding
     * [pendingLock]; [CompletableDeferred.complete] is non-blocking and idempotent, so signalling
     * an already-exposed head is a no-op.
     */
    private fun publishPending() {
        _pendingRequests.value = pending.values.map { it.request }
        pending.values.firstOrNull()?.exposed?.complete(Unit)
    }

    /**
     * Resolve a pending approval request. Called by UI.
     */
    fun resolveApproval(requestId: String, decision: ApprovalDecision) {
        if (decision is ApprovalDecision.Trusted) {
            decision.argsPattern?.pattern?.let { RegexSafetyValidator.validate(it) }
            val wholeTool = decision.argsPattern == null && decision.commandPrefix == null
            if (wholeTool && decision.toolName in CommandPrefixPolicy.COMMAND_TOOLS) {
                // Approved once: trusting every command for the rest of the session is not offered.
                logger.warn { "[APPROVAL] Not trusting every ${decision.toolName} call; approved once" }
            } else {
                synchronized(sessionTrustRulesLock) {
                    sessionTrustRules
                        .getOrPut(decision.toolName) { mutableListOf() }
                        .add(SessionTrustRule(decision.argsPattern, decision.commandPrefix))
                }
                val scope = decision.commandPrefix?.let { CommandPrefixPolicy.display(it) } ?: decision.argsPattern?.pattern ?: "*"
                logger.info { "[APPROVAL] Trusted ${decision.toolName} for $scope" }
            }
        }
        if (decision is ApprovalDecision.ApprovedPrefix) {
            val saved = commandPrefixes?.addApprovedPrefix(decision.prefix) ?: false
            if (saved) {
                logger.info { "[APPROVAL] Approved prefix '${CommandPrefixPolicy.display(decision.prefix)}' for the project" }
            } else {
                logger.warn { "[APPROVAL] Prefix '${CommandPrefixPolicy.display(decision.prefix)}' not saved; approved once" }
            }
        }

        val entry = synchronized(pendingLock) {
            val removed = pending.remove(requestId)
            publishPending()
            removed
        }
        if (entry != null) {
            entry.deferred.complete(decision)
            // A queued request can be resolved without ever reaching the head (headless
            // auto-approval resolves the whole list); release its waiter too.
            entry.exposed.complete(Unit)
            logger.info { "[APPROVAL] Resolved requestId=$requestId decision=${decision::class.simpleName}" }
        } else {
            logger.warn { "[APPROVAL] No pending request for requestId=$requestId" }
        }
    }

    /**
     * Cancel all pending approvals (e.g. on task cancellation).
     */
    fun cancelAll() {
        synchronized(pendingLock) {
            pending.values.forEach { entry ->
                entry.deferred.cancel()
                // Queued requests are parked on `exposed`, not on `deferred`, so cancelling only
                // the decision would leave them waiting for a head they will never become.
                entry.exposed.cancel()
            }
            pending.clear()
            _pendingRequests.value = emptyList()
        }
        logger.info { "[APPROVAL] Cancelled all pending approvals" }
    }

    /**
     * Reset session trust rules (e.g. on session end).
     */
    fun resetSessionTrustRules() {
        synchronized(sessionTrustRulesLock) {
            sessionTrustRules.clear()
        }
        logger.info { "[APPROVAL] Reset session trust rules" }
    }

    fun onSessionEnd() {
        resetSessionTrustRules()
    }

    /**
     * The trust rules granted in this session, grouped by tool name and in grant order within a
     * tool. A snapshot: changing it does not change what is trusted. A rule granted twice is
     * listed once, since the second grant trusts nothing new.
     */
    fun activeTrustRules(): List<TrustRuleView> = synchronized(sessionTrustRulesLock) {
        sessionTrustRules.entries
            .sortedBy { it.key }
            .flatMap { (toolName, rules) -> rules.map { TrustRuleView(toolName, it.argsPattern?.pattern, it.commandPrefix) } }
            .distinct()
    }

    private fun serializeArgs(args: Map<String, Any>): String {
        return args.entries.joinToString(" ") { "${it.key}=${it.value}" }
    }
}
