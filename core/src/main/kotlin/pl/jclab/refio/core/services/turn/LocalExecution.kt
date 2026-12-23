package pl.jclab.refio.core.services.turn

import com.google.gson.Gson
import com.google.gson.JsonParser
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.services.ToolResultData
import java.util.UUID

/** Per-turn guidance only. The executor remains the authority for every operation. */
internal class LocalExecution(val profile: String, request: String) {
    private val requirements = request.lines().map(String::trim).filter(String::isNotEmpty)
        .let { if (it.size <= 6) it else it.take(3) + it.takeLast(3) }.map { it.take(160) }
    private val dirty = linkedSetOf<String>()
    private val errors = mutableSetOf<String>()
    private val unchecked = mutableSetOf<String>()
    private val changed = linkedSetOf<String>()
    private val reads = linkedMapOf<String, String>()
    private var lastCommand: String? = null
    private var revision = 0
    private var checkedRevision = -1
    val canFinish get() = revision > 0 && checkedRevision == revision &&
        !refused && !partial && errors.isEmpty() && verdict == "clean"

    private val recent = ArrayDeque<String>()
    var autoChecks = 0
        private set
    private var refused = false
    private var expanded = false
    var verdict = "pending"
        private set
    var shortenHistory = false
        private set
    val hasErrors get() = autoVerify && errors.isNotEmpty()
    val partial get() = unchecked.isNotEmpty() || dirty.isNotEmpty()
    val compact = profile in setOf("small", "medium", "prompt")
    val autoVerify = profile in setOf("small", "medium", "verify")
    val recovery = profile in setOf("small", "medium", "recover")
    val progress = profile in setOf("small", "medium", "state")
    val edit = profile in setOf("small", "medium", "edit")
    private val narrow = profile in setOf("small", "medium", "tools")
    private val specialist = Regex("""(?i)\b(mcp|subagent|delegate|web_search|fetch_webpage|http_request|skill|rag_search|deleguj)\b""")
        .containsMatchIn(request)

    val limited get() = narrow && !expanded && !specialist

    fun offered(name: String): Boolean {
        if (expanded || specialist) return true
        if (edit && name in setOf("multi_edit", "multi_line_editor")) return false
        if (!narrow) return true
        if (name in basic) return true
        if (name == "advance_code_editing") return true
        if (name == "memory" || name == "tasks") return true
        if (name == "view_diff") return profile == "medium"
        return profile == "medium" && name in setOf("code_intelligence", "ask_user", "project_memory")
    }

    // Keep tool definitions unchanged. Resolve a description-only edit to the registered
    // generator before approval, just like a direct call to that tool.
    fun route(call: ToolCallData): ToolCallData {
        if (!edit || call.name !in setOf("code_editing", "advance_code_editing") || call.error != null) return call
        val args = TurnJsonUtils.parseJsonToMap(call.arguments)
        if ((args["path"] as? String).isNullOrBlank()) return call
        // Never reinterpret a mixed or incomplete payload as an instruction to rewrite a file.
        return when {
            args.keys == setOf("path", "edit_description") && !(args["edit_description"] as? String).isNullOrBlank() ->
                call.copy(name = "advance_code_editing")
            args["old_string"] is String && args["new_string"] is String &&
                args.keys.all { it in setOf("path", "old_string", "new_string", "start_line", "replace_all") } ->
                call.copy(name = "code_editing")
            else -> call
        }
    }

    /** Only sent when the loop already needs a recovery notice. Normal steps reuse the existing task state. */
    fun checkpoint(): String {
        if (!progress) return ""
        return "\nProgress before interruption (data): " + gson.toJson(mapOf(
            "requestExcerpts" to requirements,
            "recent" to recent.toList(),
            "changed" to changed.toList().takeLast(6).map { it.take(100) },
            "pendingChecks" to dirty.take(8).map { it.take(120) },
            "readVersions" to reads,
            "lastCommand" to lastCommand,
            "revision" to revision,
            "lastCheck" to verdict
        ))
    }

    fun requestMore(text: String): Boolean {
        if (!narrow || specialist || expanded || text.trim() != "REQUEST_MORE_TOOLS") return false
        expanded = true
        return true
    }

    fun recover(name: String?, results: List<ToolResultData>): Boolean {
        if (!recovery || shortenHistory || refused || results.any { it.blocked || it.notPermitted } ||
            name !in basic + setOf("multi_edit", "advance_code_editing", "run_code")) return false
        shortenHistory = true
        return true
    }

    fun recoveryNotice(name: String?): String =
        "Repeated $name made no progress. Switch strategy once. " + when (name) {
            "read_file", "grep_search", "file_search", "read_directory" -> "Use existing findings or ask for missing information."
            "check_code", "run_code", "run_terminal_command" ->
                "Do not repeat that command. Use the existing diagnostic to fix the source or report the limitation."
            else -> "Read the actual target lines and replace one unique fragment."
        } + checkpoint()

    fun observe(call: ToolCallData, result: ToolResultData) {
        if (recent.size == 5) recent.removeFirst()
        recent.addLast(call.name + if (result.success && !result.noop) ":ok" else ":no progress")
        if (result.notPermitted || result.blocked) refused = true
        if (result.filesChanged.isNotEmpty() && !result.noop) {
            revision++
            result.filesChanged.forEach { reads.remove(it) }
            changed.addAll(result.filesChanged)
            dirty.addAll(result.filesChanged.filter { it.substringAfterLast('.').lowercase() in sources })
        }
        if (call.name == "read_file" && result.success && progress) {
            val args = TurnJsonUtils.parseJsonToMap(call.arguments)
            val path = args["path"] as? String
            if (path != null && path.length <= 240 && "offset" !in args && "limit" !in args) {
                reads.remove(path)
                reads[path] = pl.jclab.refio.core.tools.DiffUtils.sha256(result.rawOutput ?: result.content).take(16)
                if (reads.size > 16) reads.remove(reads.keys.first())
            }
        }
        if (call.name == "run_terminal_command") {
            val status = when {
                result.blocked || result.notPermitted -> "blocked"
                result.success -> "ok"
                else -> "failed"
            }
            lastCommand = "revision=$revision outcome=$status"
            reads.clear()
            checkedRevision = -1
        }
        if (call.name != "check_code") return
        val status = result.metadata?.let { TurnJsonUtils.parseJsonToMap(it)["check_status"] }
        val params = TurnJsonUtils.parseJsonToMap(call.arguments)
        val paths = when (val paths = params["paths"] ?: params["path"]) {
            is List<*> -> paths.filterIsInstance<String>()
            is String -> if (paths.trimStart().startsWith("[")) {
                runCatching { JsonParser.parseString(paths).asJsonArray.map { it.asString } }.getOrDefault(emptyList())
            } else paths.split(',').map(String::trim)
            else -> emptyList()
        }
        val output = result.rawOutput ?: result.content
        val checked = paths.toSet()
        dirty.removeAll(checked)
        unchecked.removeAll(checked)
        val current = when {
            status == "ERRORS" || output.startsWith("ERRORS:") -> "errors"
            result.success && (status == "CLEAN" || output.startsWith("CLEAN:")) -> "clean"
            else -> "partial"
        }
        when (current) {
            "errors" -> errors.addAll(checked)
            "clean" -> errors.removeAll(checked)
            else -> unchecked.addAll(checked)
        }
        checkedRevision = if (current == "clean" && checked.isNotEmpty() && !partial) revision else -1
        verdict = when {
            errors.isNotEmpty() -> "errors"
            unchecked.isNotEmpty() -> "partial"
            else -> current
        }
    }

    fun check(allowed: Boolean, trusted: Boolean): ToolCallData? {
        if (!autoVerify || !allowed || refused || dirty.isEmpty() || autoChecks >= 3) return null
        autoChecks++
        return ToolCallData(UUID.randomUUID().toString(), "check_code", gson.toJson(mapOf(
            "paths" to (dirty + errors).take(24), "compiler" to trusted, "browser" to trusted
        )))
    }

    companion object {
        private val gson = Gson()
        private val basic = setOf("read_directory", "file_search", "grep_search", "read_file",
            "code_editing", "create_new_file", "check_code", "run_terminal_command")
        private val sources = "htm html js jsx ts tsx css java kt kts c cpp h hpp rs go py mjs cjs".split(" ").toSet()
    }
}
