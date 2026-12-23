package pl.jclab.refio.cli.jobs

import kotlinx.coroutines.*
import pl.jclab.refio.cli.AutoApproveListener
import pl.jclab.refio.cli.StandaloneCoreBootstrap
import pl.jclab.refio.core.api.CreateTaskRequest
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.session.*
import java.nio.file.*
import java.util.Properties

internal class JobWorker(
    private val store: JobStore,
    private val config: Map<String, String>,
    private val trustOverride: Boolean? = null,
    private val executeTurn: (suspend (Path, Properties) -> Boolean)? = null
) {
    fun work() = store.locked("worker") {
        store.locked("state") {
            store.list().filter { it["state"] == "RUNNING" }.forEach {
                it["state"] = "INTERRUPTED"
                store.save(it)
            }
        }
        while (!Thread.currentThread().isInterrupted) {
            Files.writeString(store.dir.resolve("heartbeat"), System.currentTimeMillis().toString(), LinkOption.NOFOLLOW_LINKS,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
            if (!runNext()) Thread.sleep(1000)
        }
    }

    internal fun runNext(): Boolean {
        val job = store.locked("state") {
            store.list().firstOrNull { it["state"] == "QUEUED" }?.also {
                it["state"] = "RUNNING"
                store.save(it)
            }
        } ?: return false
        execute(job)
        return true
    }

    private fun execute(job: Properties) {
        val id = job.getProperty("id")
        val tree = store.file(id, "tree")
        val cancel = store.file(id, "cancel")
        val base = job.getProperty("base")
        val state = try {
            check(Files.notExists(tree, LinkOption.NOFOLLOW_LINKS))
            store.git(store.root, "worktree", "add", "--detach", tree.toString(), base)
            check(tree.toRealPath() == tree && store.git(tree, "rev-parse", "HEAD").trim() == base)
            Files.walk(tree).use { paths -> check(paths.noneMatch { Files.isSymbolicLink(it) }) }
            pl.jclab.refio.core.tools.PathSandbox.restrictBackgroundTree(tree).use {
                runBlocking {
                    val turn = async(Dispatchers.IO) { executeTurn?.invoke(tree, job) ?: runTurn(tree, job) }
                    while (!turn.isCompleted) {
                        if (Files.exists(cancel)) turn.cancel()
                        val idOfTask = job.getProperty("task")
                        val activity = pl.jclab.refio.core.services.turn.TurnPause.current(idOfTask)?.activity
                        val step = activity?.snapshot()?.lastOrNull()
                        if (step != null) {
                            val label = "${step.id} ${step.tool} ${step.result}"
                            if (job["step"] != label) {
                                job["step"] = label
                                store.save(job)
                            }
                        }
                        Files.writeString(store.dir.resolve("heartbeat"), System.currentTimeMillis().toString(),
                            LinkOption.NOFOLLOW_LINKS, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
                        delay(1000)
                    }
                    check(turn.await())
                }
            }
            store.git(tree, "add", "-N", "--", ".")
            val patch = store.git(tree, "diff", "--src-prefix=a/", "--dst-prefix=b/", "--no-ext-diff", "--no-textconv", "--no-renames", base, "--")
            require(patch.isNotBlank() && !patch.contains("Binary files "))
            val paths = store.git(tree, "diff", "--name-only", "-z", "--no-renames", base, "--")
            paths.split('\u0000').filter(String::isNotEmpty).forEach { JobCommand.checkPath(it) }
            Files.writeString(store.file(id, "patch"), patch, StandardOpenOption.CREATE_NEW)
            Files.writeString(store.file(id, "paths"), paths, StandardOpenOption.CREATE_NEW)
            job["digest"] = pl.jclab.refio.core.tools.DiffUtils.sha256(patch + "\u0000" + paths)
            job["verification"] = runCatching { JobVerification.check(store.root, tree, cancel, trustOverride) }
                .getOrDefault("Not run (unavailable)")
            JobState.READY
        } catch (e: Exception) {
            job["error"] = e.javaClass.simpleName
            JobState.FAILED
        }
        store.locked("state") {
            job["state"] = if (Files.exists(cancel)) "CANCELLED" else state.name
            store.save(job)
        }
    }

    private suspend fun runTurn(tree: Path, job: Properties): Boolean = coroutineScope {
        val source = pl.jclab.refio.core.config.ConfigYaml.getProjectConfigPath(store.root)
        val restricted = if (Files.notExists(source.toPath())) false else {
            require(!Files.isSymbolicLink(source.toPath()))
            val yaml = requireNotNull(pl.jclab.refio.core.config.ConfigYaml.loadProjectConfig(store.root))
            yaml.general?.noEgressEnabled == true
        }
        val policy = if (restricted) config + ("general.no_egress_enabled" to "true") else config
        val boot = StandaloneCoreBootstrap(tree, policy + mapOf("verify.enabled" to "false", "attempts.count" to "1"), trustOverride = false, backgroundJob = true)
        try {
            val router = boot.initialize()
            val task = router.taskRouter.createTask(CreateTaskRequest(name = "Background ${job["id"]}", mode = TaskMode.AGENT))
            job["task"] = task.id
            job["model"] = config["ui.selected_model"] ?: "default"
            store.save(job)
            val listener = AutoApproveListener(router.toolApprovalService, null, this)
            try {
                val result = router.messageTurnRunner.run(
                    MessageTurn(task.id, TaskMode.AGENT, job.getProperty("prompt")),
                    MessageTurnHooks(streamCallback = {})
                )
                result is MessageTurnOutcome.Turn && result.result.success
            } finally { listener.job.cancelAndJoin() }
        } finally { boot.shutdown() }
    }
}
