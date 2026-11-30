package pl.jclab.refio.cli

import pl.jclab.refio.core.api.routers.TaskRouter
import java.nio.file.Path
import java.nio.file.Paths

/** Which task a CLI run (headless or TUI) works in: `--resume`, `--continue`, `--fork`, `--new`, or none of them. */
sealed interface SessionStart {
    /** `--new`, or a headless run without a session flag: a fresh task. */
    data object New : SessionStart

    /** `--continue`, and the TUI without a session flag: the project's last session. */
    data object Last : SessionStart

    /** `--resume <taskId>`: that task. */
    data class Resume(val taskId: String) : SessionStart

    /** `--fork <taskId>`: a copy of that task's conversation. */
    data class Fork(val taskId: String) : SessionStart

    companion object {
        /**
         * The existing task [start] points at, forking it first for [Fork]; null when the run starts
         * a new task ([New], or [Last] in a project with no session yet).
         *
         * @throws IllegalArgumentException with a message for the user when the task does not exist
         *   or belongs to another project: its tools would work in the wrong folder.
         */
        fun taskFor(start: SessionStart, tasks: TaskRouter, projectPath: Path, projectId: String): String? = when (start) {
            New -> null
            Last -> tasks.getLastSessionForProject(projectId)?.id
            is Resume -> start.taskId.also { requireInProject(tasks, it, projectPath) }
            is Fork -> {
                requireInProject(tasks, start.taskId, projectPath)
                tasks.forkTask(start.taskId)
            }
        }

        /** A task must exist in this Refio home and belong to [projectPath]. */
        fun requireInProject(tasks: TaskRouter, taskId: String, projectPath: Path) {
            val task = tasks.getTask(taskId)
                ?: throw IllegalArgumentException("There is no task $taskId in this Refio home")
            val taskProject = task.projectPath.takeIf { it.isNotBlank() && it != "unknown" }?.let { canonical(Paths.get(it)) }
            if (taskProject != null && taskProject != canonical(projectPath)) {
                throw IllegalArgumentException("Task $taskId belongs to $taskProject; run it with --project $taskProject")
            }
        }

        private fun canonical(path: Path): Path =
            runCatching { path.toRealPath() }.getOrElse { path.toAbsolutePath().normalize() }
    }
}
