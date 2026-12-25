package pl.jclab.refio.core.tools.base

/**
 * Constants for internal metadata parameters injected into tool argument maps.
 * Used by TurnToolExecutor (injection) and SYSTEM tools (reading).
 */
object ToolInternalParams {
    const val TASK_ID = "_task_id"
    const val MODE = "_mode"
    const val ITERATION = "_iteration"
    const val SESSION_ID = "_session_id"
    const val AGENT_NAME = "_agent_name"
    const val AGENT_ID = "_agent_id"
    const val PARENT_RUN_ID = "_parent_run_id"
    const val SUBTASK_ID = "_subtask_id"
    /** Set for subagent runs only: the invocation whose own memory space the tool should use. */
    const val AGENT_INSTANCE_ID = "_agent_instance_id"
    const val EXECUTION_MODE = "_execution_mode"
    const val PARENT_DEPTH = "_parent_depth"
    const val SUBAGENT_CHAIN = "_subagent_chain"
    const val TURN_EVENT_LISTENER = "_turn_event_listener"

    val ALL: Set<String> = setOf(
        TASK_ID,
        MODE,
        ITERATION,
        SESSION_ID,
        AGENT_NAME,
        AGENT_ID,
        PARENT_RUN_ID,
        SUBTASK_ID,
        AGENT_INSTANCE_ID,
        EXECUTION_MODE,
        PARENT_DEPTH,
        SUBAGENT_CHAIN,
        TURN_EVENT_LISTENER
    )
}
