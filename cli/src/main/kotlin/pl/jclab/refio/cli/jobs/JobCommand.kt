package pl.jclab.refio.cli.jobs

import pl.jclab.refio.core.tools.DiffUtils
import pl.jclab.refio.core.tools.PathSandbox
import java.nio.file.*
import java.util.Properties

internal class JobCommand(project: Path) {
    private val store = JobStore(project)

    fun run(action: String, arg: String = "", confirm: String? = null, config: Map<String, String> = emptyMap(), trustOverride: Boolean? = null): String {
        if (action == "work") {
            JobWorker(store, config, trustOverride).work()
            return "Stopped"
        }
        if (action == "enqueue") return "Queued " + store.enqueue(arg)
        if (action == "list") {
            val heartbeat = store.dir.resolve("heartbeat")
            val recent = Files.isRegularFile(heartbeat, LinkOption.NOFOLLOW_LINKS) &&
                System.currentTimeMillis() - Files.getLastModifiedTime(heartbeat).toMillis() in 0..5000
            return store.list().joinToString("\n") { describe(it) }.ifEmpty { "No jobs" } +
                if (recent) "\nWorker active" else "\nWorker not seen recently. Run --jobs work in another terminal."
        }
        return store.locked("state") {
            val job = store.read(arg)
            val state = JobState.valueOf(job.getProperty("state"))
            when (action) {
                "show" -> describe(job) + " base=${job["base"]} task=${job["task"] ?: "-"}" +
                    " model=${job["model"] ?: "-"} step=${job["step"] ?: "-"}"
                "cancel" -> {
                    when (state) {
                        JobState.RUNNING -> Files.writeString(store.file(arg, "cancel"), "", StandardOpenOption.CREATE_NEW)
                        JobState.QUEUED -> { job["state"] = "CANCELLED"; store.save(job) }
                        else -> error("Cannot cancel $state")
                    }
                    "Cancellation requested"
                }
                "retry" -> {
                    require(state in setOf(JobState.CANCELLED, JobState.FAILED, JobState.INTERRUPTED, JobState.CONFLICT))
                    "Queued " + store.enqueue(job.getProperty("prompt"))
                }
                "diff", "apply" -> {
                    require(state == JobState.READY || state == JobState.CONFLICT)
                    val patch = store.file(arg, "patch")
                    val content = Files.readString(patch)
                    verifyResult(job, content)
                    val version = DiffUtils.sha256("$arg\n$content")
                    if (action == "diff" || confirm == null) {
                        content.replace(Regex("[\\p{Cntrl}&&[^\\n\\t]]"), "?") + "\nConfirm with --jobs apply --job-id $arg --confirm $version"
                    } else {
                        require(confirm == version) { "Preview has changed" }
                        apply(job, patch)
                    }
                }
                "discard" -> {
                    require(state !in setOf(JobState.RUNNING, JobState.QUEUED, JobState.DISCARDED))
                    val version = DiffUtils.sha256("discard:$arg:$state")
                    if (confirm == null) "Confirm with --jobs discard --job-id $arg --confirm $version"
                    else {
                        require(confirm == version)
                        val tree = store.file(arg, "tree")
                        if (Files.exists(tree)) {
                            require(tree.toRealPath() == tree)
                            require(store.git(tree, "rev-parse", "HEAD").trim() == job["base"])
                            require(Path.of(store.git(tree, "rev-parse", "--show-toplevel").trimEnd()).toRealPath() == tree)
                            val common = store.git(tree, "rev-parse", "--path-format=absolute", "--git-common-dir").trimEnd()
                            require(common == store.git(store.root, "rev-parse", "--path-format=absolute", "--git-common-dir").trimEnd())
                            if (job["digest"] != null) {
                                val patch = store.file(arg, "patch")
                                val content = Files.readString(patch)
                                verifyResult(job, content)
                                require(store.git(tree, "diff", "--src-prefix=a/", "--dst-prefix=b/", "--no-ext-diff", "--no-textconv", "--no-renames", job.getProperty("base"), "--") == content)
                                require(store.git(tree, "ls-files", "--others").isBlank())
                                require(store.git(tree, "diff", "--cached", "--name-only", "--ita-invisible-in-index").isEmpty())
                                store.git(tree, "apply", "--reverse", "--", patch.toString())
                                store.git(tree, "reset", "--mixed", "HEAD")
                            }
                            require(store.git(tree, "status", "--untracked-files=all", "--ignored", "--porcelain").isBlank()) {
                                "Copy contains changes. Preserve or clean them before discard."
                            }
                            store.git(store.root, "worktree", "remove", tree.toString())
                        }
                        Files.deleteIfExists(store.file(arg, "patch"))
                        Files.deleteIfExists(store.file(arg, "paths"))
                        job.remove("prompt")
                        job["state"] = "DISCARDED"
                        store.save(job)
                        "Discarded"
                    }
                }
                else -> error("Unknown jobs command")
            }
        }
    }

    private fun describe(job: Properties) =
        "${job["id"]} ${job["state"]} verification=${job["verification"] ?: "Not run"} ${job["error"] ?: ""}"

    private fun verifyResult(job: Properties, patch: String) {
        val paths = Files.readString(store.file(job.getProperty("id"), "paths"))
        require(DiffUtils.sha256(patch + "\u0000" + paths) == job["digest"]) { "Job files changed" }
    }

    private fun apply(job: Properties, patch: Path): String {
        val root = store.root
        val sandbox = PathSandbox(root)
        val paths = Files.readString(store.file(job.getProperty("id"), "paths")).split('\u0000').filter(String::isNotEmpty)
        require(paths.isNotEmpty())
        val clean = store.git(root, "rev-parse", "HEAD").trim() == job["base"] && paths.all { name ->
            checkPath(name)
            sandbox.resolve(name)
            store.git(root, "--literal-pathspecs", "status", "--porcelain", "--ignored", "--", name).isEmpty()
        }
        if (!clean) {
            job["state"] = "CONFLICT"
            store.save(job)
            return "CONFLICT"
        }
        store.git(root, "apply", "--check", "--", patch.toString())
        verifyResult(job, Files.readString(patch))
        store.git(root, "apply", "--", patch.toString())
        job["state"] = "APPLIED"
        store.save(job)
        return "Applied. Verification not run."
    }

    companion object {
        fun checkPath(name: String) {
            require(!Path.of(name).isAbsolute && name.none { it.isISOControl() || it == ':' || it == '\\' })
            require(name.split('/').none { it.lowercase() in setOf("", ".", "..", ".git", ".refio", ".idea", "agents.md", ".env") })
        }
    }
}
