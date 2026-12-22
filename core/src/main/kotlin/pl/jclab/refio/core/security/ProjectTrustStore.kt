package pl.jclab.refio.core.security

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import pl.jclab.refio.core.config.RefioHome
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.utils.GsonInstance
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Instant

/**
 * The user's trust decisions, one per project directory, in `<refio home>/trusted-projects.json`.
 *
 * The file lives outside every repository, so a repository cannot ship a decision. It is plain JSON
 * a person can read and edit:
 *
 * ```
 * { "version": 1,
 *   "projects": { "/work/app": { "decision": "trusted", "fingerprint": "sha256:...", "decidedAt": "..." } } }
 * ```
 *
 * The IDE and the CLI may write at the same moment, so every write reads the file again under an
 * exclusive lock on `trusted-projects.json.lock` and replaces it in one move. A file that cannot be
 * parsed is never overwritten: every project then counts as undecided and [problem] says why.
 */
class ProjectTrustStore(private val file: Path = RefioHome.resolve(FILE_NAME)) {

    private val logger = dualLogger("ProjectTrustStore")

    data class Entry(
        val decision: Decision,
        /** Digest of the commands the user trusted; null for an untrusted project. */
        val fingerprint: String?,
        val decidedAt: String?,
    )

    enum class Decision(val json: String) {
        TRUSTED("trusted"),
        UNTRUSTED("untrusted"),
    }

    /** Why the file could not be read, or null when it is fine or absent. */
    @Volatile
    var problem: String? = null
        private set

    /** The saved decision for [projectRoot], or null when there is none or the file is unreadable. */
    fun get(projectRoot: Path): Entry? = readOrNull()?.get(keyOf(projectRoot))

    /** Saves [decision] for [projectRoot], replacing an earlier one. */
    fun put(projectRoot: Path, decision: Decision, fingerprint: String?) {
        update { projects ->
            projects[keyOf(projectRoot)] = Entry(decision, fingerprint, Instant.now().toString())
        }
    }

    /** Forgets the decision for [projectRoot]; the project is undecided again. */
    fun remove(projectRoot: Path) {
        update { projects -> projects.remove(keyOf(projectRoot)) }
    }

    private fun update(change: (MutableMap<String, Entry>) -> Unit) {
        synchronized(JVM_LOCK) {
            Files.createDirectories(file.toAbsolutePath().parent)
            val lockFile = file.resolveSibling("${file.fileName}.lock")
            FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
                channel.lock().use {
                    val projects = read()?.toMutableMap()
                        ?: throw IllegalStateException(
                            "Refusing to overwrite $file because it cannot be read: $problem. " +
                                "Fix or delete the file, then decide again."
                        )
                    change(projects)
                    write(projects)
                }
            }
        }
    }

    /** All entries; empty when the file is absent; null when it exists but cannot be parsed. */
    private fun read(): Map<String, Entry>? {
        if (!Files.exists(file)) {
            problem = null
            return emptyMap()
        }
        return try {
            val root = JsonParser.parseString(Files.readString(file))
            if (!root.isJsonObject) throw JsonParseException("the top level is not an object")
            val projects = root.asJsonObject.get("projects")
                ?.takeUnless { it.isJsonNull }
                ?.also { if (!it.isJsonObject) throw JsonParseException("\"projects\" is not an object") }
                ?.asJsonObject
                ?: JsonObject()
            val entries = projects.entrySet().associate { (key, value) ->
                if (!value.isJsonObject) throw JsonParseException("the entry for $key is not an object")
                val obj = value.asJsonObject
                val decisionText = obj.get("decision")?.takeUnless { it.isJsonNull }?.asString
                val decision = Decision.values().firstOrNull { it.json == decisionText }
                    ?: throw JsonParseException("the entry for $key has decision \"$decisionText\"")
                key to Entry(
                    decision = decision,
                    fingerprint = obj.get("fingerprint")?.takeUnless { it.isJsonNull }?.asString,
                    decidedAt = obj.get("decidedAt")?.takeUnless { it.isJsonNull }?.asString,
                )
            }
            problem = null
            entries
        } catch (e: JsonParseException) {
            corrupt(e.message)
        } catch (e: IllegalStateException) {
            // Gson throws this when a value has another type than the one asked for.
            corrupt(e.message)
        } catch (e: UnsupportedOperationException) {
            corrupt(e.message)
        }
    }

    private fun corrupt(reason: String?): Map<String, Entry>? {
        val message = "$file cannot be read (${reason ?: "invalid JSON"}); every project counts as undecided"
        if (problem != message) {
            logger.error { message }
        }
        problem = message
        return null
    }

    private fun readOrNull(): Map<String, Entry>? = try {
        read()
    } catch (e: IOException) {
        corrupt(e.message)
    }

    private fun write(projects: Map<String, Entry>) {
        val json = JsonObject()
        json.addProperty("version", FORMAT_VERSION)
        val projectsJson = JsonObject()
        projects.toSortedMap().forEach { (key, entry) ->
            val obj = JsonObject()
            obj.addProperty("decision", entry.decision.json)
            entry.fingerprint?.let { obj.addProperty("fingerprint", it) }
            entry.decidedAt?.let { obj.addProperty("decidedAt", it) }
            projectsJson.add(key, obj)
        }
        json.add("projects", projectsJson)
        val parent = file.toAbsolutePath().parent
        val tmp = Files.createTempFile(parent, "trusted-projects", ".tmp")
        try {
            Files.writeString(tmp, GsonInstance.prettyGson.toJson(json) + "\n")
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    companion object {
        const val FILE_NAME = "trusted-projects.json"
        private const val FORMAT_VERSION = 1

        /** FileChannel.lock is per process; threads of one process take this one first. */
        private val JVM_LOCK = Any()

        private val WINDOWS = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

        /**
         * The key a project is saved under: its canonical path, so a checkout reached through a
         * symbolic link shares the decision; lower case on Windows, where paths ignore case.
         */
        fun keyOf(projectRoot: Path): String {
            val canonical = try {
                projectRoot.toRealPath()
            } catch (e: IOException) {
                projectRoot.toAbsolutePath().normalize()
            }
            val text = canonical.toString()
            return if (WINDOWS) text.lowercase() else text
        }
    }
}
