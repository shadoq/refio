package pl.jclab.refio.core.services

import org.jetbrains.exposed.sql.IColumnType
import org.jetbrains.exposed.sql.IntegerColumnType
import org.jetbrains.exposed.sql.TextColumnType
import org.jetbrains.exposed.sql.Transaction
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import pl.jclab.refio.core.db.TasksTable
import pl.jclab.refio.core.db.migrations.V11SessionSearchIndex
import java.sql.ResultSet
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One message of an earlier session that contains every word of a search. */
data class SessionSearchHit(
    val taskId: String,
    val sessionName: String,
    /** `USER` or `ASSISTANT`. */
    val role: String,
    val createdAt: Long,
    /** The part of the message around the words, on one line, at most [SessionSearchService.SNIPPET_CHARS] characters. */
    val snippet: String,
)

/**
 * Finds what the user and the model said in earlier sessions of a project, by words.
 *
 * Uses the `chat_messages_fts` word index when the database has it, ranked by relevance and then by
 * date; without it (a SQLite build with no FTS5) the messages are scanned with `LIKE`, newest first.
 * Every word of the query must occur in a message; the words are always taken literally, never as
 * search syntax. Tool results are not searched.
 */
class SessionSearchService {

    /**
     * Messages of tasks of [projectId] containing every word of [query], except those of
     * [excludeTaskId] (the session that asks). At most [limit] hits, and never more than [MAX_HITS].
     */
    fun search(projectId: String, query: String, excludeTaskId: String? = null, limit: Int = MAX_HITS): List<SessionSearchHit> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        val max = limit.coerceIn(1, MAX_HITS)
        return transaction {
            if (hasIndex()) {
                searchIndex(projectId, words, excludeTaskId, max)
            } else {
                scanMessages(projectId, words, excludeTaskId, max)
            }
        }
    }

    /** The project of task [taskId], or null when there is no such task. */
    fun projectIdOfTask(taskId: String): String? = transaction {
        TasksTable.selectAll().where { TasksTable.id eq taskId }.singleOrNull()?.get(TasksTable.projectId)
    }

    private fun Transaction.hasIndex(): Boolean =
        exec(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
            listOf(text(V11SessionSearchIndex.FTS_TABLE)),
        ) { it.next() } == true

    private fun Transaction.searchIndex(projectId: String, words: List<String>, excludeTaskId: String?, max: Int): List<SessionSearchHit> {
        val fts = V11SessionSearchIndex.FTS_TABLE
        val args = mutableListOf(text(ftsQuery(words)), text(projectId))
        val sql = buildString {
            append("SELECT m.task_id, t.name, m.role, m.created_at, snippet($fts, 0, '', '', '...', $SNIPPET_TOKENS) ")
            append("FROM $fts JOIN chat_messages m ON m.rowid = $fts.rowid JOIN tasks t ON t.id = m.task_id ")
            append("WHERE $fts MATCH ? AND t.project_id = ? AND m.role IN ${V11SessionSearchIndex.INDEXED_ROLES} ")
            if (excludeTaskId != null) {
                append("AND m.task_id <> ? ")
                args += text(excludeTaskId)
            }
            append("ORDER BY bm25($fts), m.created_at DESC LIMIT ?")
        }
        args += IntegerColumnType() to max
        return exec(sql, args) { rs -> readHits(rs) { it } }.orEmpty()
    }

    private fun Transaction.scanMessages(projectId: String, words: List<String>, excludeTaskId: String?, max: Int): List<SessionSearchHit> {
        val args = mutableListOf(text(projectId))
        val sql = buildString {
            append("SELECT m.task_id, t.name, m.role, m.created_at, m.content ")
            append("FROM chat_messages m JOIN tasks t ON t.id = m.task_id ")
            append("WHERE t.project_id = ? AND m.role IN ${V11SessionSearchIndex.INDEXED_ROLES} ")
            words.forEach { word ->
                append("AND m.content LIKE ? ESCAPE '\\' ")
                args += text("%" + escapeLike(word) + "%")
            }
            if (excludeTaskId != null) {
                append("AND m.task_id <> ? ")
                args += text(excludeTaskId)
            }
            append("ORDER BY m.created_at DESC LIMIT ?")
        }
        args += IntegerColumnType() to max
        return exec(sql, args) { rs -> readHits(rs) { content -> snippetAround(content, words.first()) } }.orEmpty()
    }

    private fun readHits(rs: ResultSet, snippetOf: (String) -> String): List<SessionSearchHit> {
        val hits = mutableListOf<SessionSearchHit>()
        while (rs.next()) {
            hits += SessionSearchHit(
                taskId = rs.getString(1),
                sessionName = rs.getString(2),
                role = rs.getString(3),
                createdAt = rs.getLong(4),
                snippet = oneLine(snippetOf(rs.getString(5).orEmpty())).take(SNIPPET_CHARS),
            )
        }
        return hits
    }

    private fun text(value: String): Pair<IColumnType, Any?> = TextColumnType() to value

    companion object {
        /** Most hits one search returns. */
        const val MAX_HITS = 10

        /** Longest snippet of a hit, in characters. */
        const val SNIPPET_CHARS = 300

        /** Words FTS5 puts into a snippet; about [SNIPPET_CHARS] characters of ordinary text. */
        private const val SNIPPET_TOKENS = 40

        private val WHITESPACE = Regex("\\s+")

        internal fun words(query: String): List<String> = query.trim().split(WHITESPACE).filter { it.isNotEmpty() }

        /** Each word as an FTS5 string (`"` doubled inside), all of them required. */
        internal fun ftsQuery(words: List<String>): String =
            words.joinToString(" AND ") { "\"" + it.replace("\"", "\"\"") + "\"" }

        private fun escapeLike(word: String): String =
            word.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

        private fun oneLine(text: String): String = text.replace(WHITESPACE, " ").trim()

        /** About [SNIPPET_CHARS] characters of [content] starting a little before [word]. */
        private fun snippetAround(content: String, word: String): String {
            val at = content.indexOf(word, ignoreCase = true).coerceAtLeast(0)
            val start = (at - SNIPPET_CHARS / 3).coerceAtLeast(0)
            val end = (start + SNIPPET_CHARS - 6).coerceAtMost(content.length)
            val prefix = if (start > 0) "..." else ""
            val suffix = if (end < content.length) "..." else ""
            return prefix + content.substring(start, end) + suffix
        }

        private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

        /** The hits as text for the model or the terminal: one line each, with the session id to open it. */
        fun format(query: String, hits: List<SessionSearchHit>): String {
            if (hits.isEmpty()) return "No earlier session of this project mentions: $query"
            return buildString {
                append("Earlier sessions of this project matching: ").append(query)
                hits.forEachIndexed { i, hit ->
                    append("\n").append(i + 1).append(". ").append(hit.sessionName)
                    append(" (session ").append(hit.taskId).append(", ")
                    append(DATE.format(Instant.ofEpochMilli(hit.createdAt))).append(", ")
                    append(hit.role.lowercase()).append("): ").append(hit.snippet)
                }
            }
        }
    }
}
