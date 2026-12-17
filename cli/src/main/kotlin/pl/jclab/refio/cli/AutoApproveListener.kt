package pl.jclab.refio.cli

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pl.jclab.refio.core.services.turn.AutoApprover
import pl.jclab.refio.core.services.turn.ToolApprovalService

/**
 * Headless approval. Subscribes to [ToolApprovalService.pendingRequests] and resolves each request
 * at once, so a `--headless` run never blocks on the approval timeout: with [autoApprove] through
 * [AutoApprover], without it by refusing the call (nobody is there to answer the prompt; the model
 * is told and the turn goes on). Wired only under `--headless`; TUI/interactive runs always ask a
 * human.
 *
 * [job] runs until cancelled — the caller cancels it once the turn finishes.
 */
class AutoApproveListener(
    private val toolApprovalService: ToolApprovalService,
    private val autoApprove: Regex?,
    scope: CoroutineScope,
) {
    private val handled = HashSet<String>()

    init {
        // The pattern is the only gate of the run, as `--auto-approve` promises: prefixes saved in
        // the IDE or the TUI for this project must not approve what the pattern does not. Without
        // a pattern the run keeps the project's ALLOW rules and approved prefixes.
        if (autoApprove != null) toolApprovalService.approvedPrefixesApply = false
    }

    val job: Job = scope.launch {
        toolApprovalService.pendingRequests.collect { pending ->
            pending.forEach { req ->
                // requestId is unique per request; only resolve each one once (the flow re-emits the
                // whole list on every change).
                if (handled.add(req.requestId)) {
                    toolApprovalService.resolveApproval(
                        req.requestId,
                        if (autoApprove != null) AutoApprover.decide(req.toolName, req.arguments, autoApprove, req.projectRoot)
                        else ToolApprovalService.ApprovalDecision.NotPermitted(NO_PATTERN_REASON),
                    )
                }
            }
        }
    }

    companion object {
        const val NO_PATTERN_REASON = "a headless run without --auto-approve has nobody to approve this call"
    }
}
