package pl.jclab.refio.core.session

import pl.jclab.refio.core.db.DatabaseFactory
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.utils.GsonInstance.gson

/**
 * A shell command the user typed as `!command`. It runs through `run_terminal_command`, so it gets the
 * same working directory, time limit, output limit and BLOCK rules as a command the model runs; there is
 * no approval step because the user typed it. No model is called. The command and its output are kept
 * in the conversation as a user message, so the next turn can see them.
 */
class UserShellCommand(
    private val toolRegistry: ToolRegistry?,
    private val chatMessageRepository: ChatMessageRepository,
) {
    private val logger = dualLogger("UserShellCommand")

    data class Result(
        val command: String,
        val output: String,
        val exitCode: Int?,
        val success: Boolean,
        /** False when nothing ran (no terminal tool here), so nothing was added to the conversation. */
        val ran: Boolean = true,
    )

    suspend fun run(taskId: String, command: String): Result {
        val tool = toolRegistry?.getTool(TOOL_NAME)
            ?: return Result(command, "Shell commands need an open project.", null, success = false, ran = false)
        logger.info { "User shell command in task $taskId: $command" }
        val result = tool.execute(mapOf("command" to command, ToolInternalParams.TASK_ID to taskId))
        val output = listOfNotNull(result.output, result.error).joinToString("\n").trim()
        // No exit code and no success: the command never started (a BLOCK rule, a bad working
        // directory). Saying "I ran" in the conversation would be false.
        if (!result.success && result.exitCode == null) {
            return Result(command, output, null, success = false, ran = false)
        }
        DatabaseFactory.dbQuery {
            chatMessageRepository.create(
                taskId = taskId,
                role = MessageRole.USER,
                content = conversationText(command, output, result.exitCode),
                metadata = gson.toJson(mapOf("type" to MESSAGE_TYPE, "command" to command, "exit_code" to result.exitCode)),
            )
        }
        return Result(command, output, result.exitCode, result.success)
    }

    companion object {
        const val TOOL_NAME = "run_terminal_command"

        /** `metadata.type` of the message that holds a user shell command and its output. */
        const val MESSAGE_TYPE = "user_shell"

        /** How the command and its output read in the conversation the model sees. */
        fun conversationText(command: String, output: String, exitCode: Int?): String = buildString {
            append("I ran this command in the project directory")
            if (exitCode != null) append(" (exit code ").append(exitCode).append(")")
            append(":\n$ ").append(command).append("\n```\n")
            append(output.ifBlank { "(no output)" })
            append("\n```")
        }

        /** The command of a `!command` or `!!command` input, or null when [input] is not one. */
        fun parse(input: String): String? = parseInput(input)?.command

        /**
         * `!command` runs the command and keeps its output in the conversation, for the model to read
         * with the next message. `!!command` does the same, then sends [followUpPrompt] at once.
         */
        fun parseInput(input: String): Input? {
            val trimmed = input.trim()
            if (!trimmed.startsWith("!")) return null
            val askModel = trimmed.startsWith("!!")
            val command = trimmed.removePrefix(if (askModel) "!!" else "!").trim().takeIf { it.isNotEmpty() } ?: return null
            return Input(command, askModel)
        }

        /** The message a `!!command` sends to the model once the output is in the conversation. */
        fun followUpPrompt(command: String): String =
            "Look at the output of `$command` above and tell me what it shows; if it points to a problem, say how to fix it."

        /** Shown once after a plain `!command`, so the user knows the model has not answered on purpose. */
        const val NEXT_MESSAGE_HINT =
            "The output is in the conversation; the model reads it with your next message. !!command asks the model right away."
    }

    data class Input(val command: String, val askModel: Boolean)
}

/**
 * A message the user wrote: a USER row that is not the output of a `!command`. That output stays in the
 * conversation for the model to read, but it is no request: it must not become the "original request"
 * the agent works to finish, the latest clarification, or the search query.
 */
fun pl.jclab.refio.core.db.ChatMessage.isUserRequest(): Boolean =
    role == pl.jclab.refio.core.db.MessageRole.USER &&
        pl.jclab.refio.core.services.turn.HarnessMessageTypes.typeOf(metadata) != UserShellCommand.MESSAGE_TYPE
