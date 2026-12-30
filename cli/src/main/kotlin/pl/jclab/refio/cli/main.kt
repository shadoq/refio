package pl.jclab.refio.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.parameters.options.check
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.versionOption
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.double
import com.github.ajalt.clikt.parameters.types.enum
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.path
import com.github.ajalt.clikt.parameters.types.restrictTo
import kotlinx.coroutines.runBlocking
import pl.jclab.refio.api.models.ContextReference
import pl.jclab.refio.api.models.TaskMode
import pl.jclab.refio.cli.acp.AcpAgent
import pl.jclab.refio.cli.acp.AcpPeer
import pl.jclab.refio.cli.acp.AcpStdio
import pl.jclab.refio.cli.acp.StandaloneAcpBackend
import pl.jclab.refio.cli.tui.launchTuiApp
import pl.jclab.refio.core.api.CreateTaskRequest
import pl.jclab.refio.core.api.MultiAgentSessionRequest
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.config.ConfigPrintView
import pl.jclab.refio.core.config.RefioHome
import pl.jclab.refio.core.config.RunConfigOverrides
import pl.jclab.refio.core.context.ContextRefSpec
import pl.jclab.refio.core.context.mcp.MCPManager
import pl.jclab.refio.core.context.mcp.MCPServerConfig
import pl.jclab.refio.core.context.mcp.MCPServerConfigFile
import pl.jclab.refio.core.utils.ProjectIdGenerator
import pl.jclab.refio.core.debug.SESSION_DEBUG_SCHEMA_VERSION
import pl.jclab.refio.core.debug.SessionDebugOptions
import pl.jclab.refio.core.debug.StabilizationGate
import pl.jclab.refio.core.session.MessageTurn
import pl.jclab.refio.core.session.MessageTurnHooks
import pl.jclab.refio.core.session.MessageTurnOutcome
import pl.jclab.refio.core.services.longtask.LongTaskCommand
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Refio CLI entry point.
 *
 * Usage:
 *   refio --project /path/to/project
 *   refio -p . --mode plan
 *   refio -p . --headless --prompt "Explain the architecture"
 *   refio -p . --headless --multi-agent agents.yaml
 */
class RefioCommand : CliktCommand(name = "refio") {
    init {
        // The version comes from the jar manifest; a run from the IDE or a test has none.
        versionOption(RefioCommand::class.java.`package`?.implementationVersion ?: "dev", names = setOf("--version", "-V"))
    }

    val project by option("--project", "-p", help = "Path to project directory")
        .path(mustExist = true, canBeFile = false)
        .default(Path.of("."))
    val mode by option("--mode", "-m", help = "Task mode: CHAT, PLAN, AGENT")
        .enum<TaskMode>()
    val model by option("--model", help = "LLM model override")
    val background by option("--background", help = "Queue the prompt at the current Git commit").flag()
    val jobs by option("--jobs", help = "work, list, show, diff, cancel, retry, apply or discard")
    val jobId by option("--job-id")
    val confirm by option("--confirm", help = "Version from the job preview")
    val headless by option("--headless", help = "Run without GUI").flag()
    val acp by option(
        "--acp",
        help = "Run as an Agent Client Protocol agent over stdin/stdout, for IDEs such as JetBrains AI Assistant or Zed. The IDE picks the project directory."
    ).flag()
    val prompt by option("--prompt", help = "Prompt for headless mode")
    val multiAgent by option("--multi-agent", help = "Multi-agent YAML definition file")
        .path(mustExist = true, canBeDir = false)
    val noEgress by option("--no-egress", help = "Block cloud LLM providers").flag()
    val config by option(
        "--config",
        help = "Run-scope config override key=value (repeatable). Works in both headless and interactive TUI. E.g. --config agent.max_turn_minutes=20 or --config providers.ollama.ollama_endpoint=http://127.0.0.1:11434"
    ).multiple()
    val configFile by option(
        "--config-file",
        help = "File of key=value config overrides, one per line (# comments allowed). Works in both headless and interactive TUI."
    ).path(mustExist = true, canBeDir = false)
    val printConfig by option(
        "--print-config",
        help = "Print the resolved config (with overrides applied) and exit. No LLM call."
    ).flag()
    val promptFile by option(
        "--prompt-file",
        help = "Read the headless prompt from a file (avoids shell quoting issues)"
    ).path(mustExist = true, canBeDir = false)
    val outputFormat by option(
        "--output",
        help = "Headless output format: text (default) or json"
    ).choice("text", "json").default("text")
    val outputFile by option(
        "--output-file",
        help = "Write structured output (with --output json) to this file instead of stdout"
    ).path(canBeDir = false)
    val debugLevel by option(
        "--debug-level",
        help = "JSON detail level: minimal|standard|full|judge (default standard)"
    ).choice("minimal", "standard", "full", "judge").default("standard")
    val maxCost by option(
        "--max-cost",
        help = "Hard per-session cost ceiling in USD (headless). Aborts the turn once reached. 0 disables."
    ).double()
    val attempts by option(
        "--attempts",
        help = "Run each AGENT message as N independent attempts and keep the best (1-8). Sugar over attempts.count; holds for the whole run, /attempts cannot change it."
    ).int()
    val attemptIsolation by option(
        "--attempt-isolation",
        help = "Where attempts run: worktree (a git worktree each, in parallel) or sequential (one after another, undone from a copy). Sugar over attempts.isolation; holds for the whole run, /attempts cannot change it."
    ).choice("worktree", "sequential")
    val autoApprove by option(
        "--auto-approve",
        help = "Headless only: auto-approve tool calls whose command matches this regex, starting at the program name; others are rejected. Each command of a chained line has to match. E.g. --auto-approve \"git (status|log)\""
    )
    val verbose by option(
        "--verbose", "-v",
        help = "Headless: stream live LLM tokens to stderr (on top of the always-on turn/tool progress). Helps tell whether a model is producing output or hanging."
    ).flag()
    val gateDir by option(
        "--gate",
        help = "Aggregate an e2e gate out-dir (its results.jsonl) into a pass-rate verdict and exit 0 (green) / 1 (red). No LLM call, writes nothing."
    ).path(mustExist = true, canBeFile = false)
    val gateBaseline by option(
        "--gate-baseline",
        help = "Baseline pass-rate [0..1] the gate must not regress below (used with --gate)."
    ).double()
    val gateMinPassRate by option(
        "--gate-min-pass-rate",
        help = "Absolute pass-rate floor [0..1] every scenario must clear. Default 1.0 for the single-gate path; with --gate-baseline-file the floor is off (0.0) by default so the per-scenario baseline governs."
    ).double()
    val gateTolerance by option(
        "--gate-tolerance",
        help = "Allowed pass-rate drop vs --gate-baseline before the gate turns red (default 0.0)."
    ).double().default(0.0)
    val gateBaselineFile by option(
        "--gate-baseline-file",
        help = "Per-scenario baseline JSON ({\"scenario\": passRate}). When set, each scenario is checked against its own baseline instead of the single --gate-baseline."
    ).path(mustExist = true, canBeDir = false)
    val gateWriteBaseline by option(
        "--gate-write-baseline",
        help = "Write the current per-scenario pass-rates to this file as a baseline snapshot and exit (used with --gate). No red/green check."
    ).path()
    val gateHistory by option(
        "--gate-history",
        help = "Append this gate run's summary (per-scenario pass-rates) as one line to an e2e-history.jsonl, attributed to --gate-commit. Used with --gate."
    ).path()
    val gateCommit by option(
        "--gate-commit",
        help = "Commit SHA to attribute a --gate-history entry to (default: env GATE_COMMIT, else 'unknown')."
    )
    val gateTrend by option(
        "--gate-trend",
        help = "Read an e2e-history.jsonl and print a per-scenario pass-rate trend to stdout, then exit. No results dir or LLM needed."
    ).path(mustExist = true, canBeDir = false)
    val refioHome by option(
        "--refio-home",
        help = "Use this directory instead of ~/.refio for the database, user config.yaml and file registries. Keeps a test run out of your real environment."
    ).path(canBeFile = false)
    val mcpServer by option(
        "--mcp-server",
        help = "Declare an MCP server for this run from a JSON file (repeatable). Connected like a stored server but never written to the database."
    ).path(mustExist = true, canBeDir = false).multiple()
    val contextRef by option(
        "--context-ref",
        help = "Attach a context reference to the headless turn (repeatable), same syntax as the chat input: @file:src/Main.kt, @folder:src, @rules, @clipboard, or @<mcp-server-id>:<query> for an MCP resource."
    ).multiple()
    val mcpProbe by option(
        "--mcp-probe",
        help = "Connect the MCP servers, print what they expose, and exit. No LLM call. Tells a server that failed to connect apart from a model that did not call its tool."
    ).flag()
    val until by option(
        "--until",
        help = "Headless AGENT: run the task in rounds until this shell command exits with 0, checked in the project after every round. E.g. --until \"npm test\"."
    )
    val goal by option(
        "--goal",
        help = "Headless AGENT: run the task in rounds until the judge at the end of a turn finds this goal met."
    )
    val maxRounds by option(
        "--max-rounds",
        help = "With --until or --goal: most rounds before the task ends as incomplete (default long_task.max_rounds)."
    ).int().restrictTo(1..LongTaskCommand.MAX_ROUNDS)
    val maxHours by option(
        "--max-hours",
        help = "With --until or --goal: most hours of work before the task ends as incomplete (default long_task.max_minutes)."
    ).double().check("must be above 0 and at most 168") { it > 0 && it <= LongTaskCommand.MAX_HOURS }
    val resume by option(
        "--resume",
        help = "Continue the task with this id (it must belong to --project). With --prompt or --prompt-file, headless sends the prompt as the task's next message; headless without a prompt continues a stopped long task with its next round (it keeps its own request and end condition; --max-rounds and --max-hours raise its limits); the TUI opens the task."
    )
    val continueLast by option(
        "--continue",
        help = "Headless: send --prompt to the last session of this project instead of a new task. The TUI opens the last session anyway."
    ).flag()
    val fork by option(
        "--fork",
        help = "Copy the conversation of the task with this id into a new task and continue there (headless with --prompt, or in the TUI); the original stays as it was."
    )
    val newSession by option(
        "--new",
        help = "TUI: start a new session instead of reopening the last one."
    ).flag()
    val trust by option(
        "--trust",
        help = "Let the project's own commands run for this run only: hooks, verify.command and MCP servers from its .refio/config.yaml, and the build check after AGENT turns. Not saved; a project you marked as not trusted stays so."
    ).flag()
    val noTrust by option(
        "--no-trust",
        help = "Keep the project's own commands off for this run, even when you trusted the project. Not saved."
    ).flag()

    /** Parsed once in [run] so a broken file fails before any heavy initialization. */
    private var runScopeMcpServers: List<MCPServerConfig> = emptyList()
    private var contextRefs: List<ContextReference> = emptyList()
    /** `--trust` / `--no-trust`, checked in [run]. */
    private var trustOverride: Boolean? = null

    override fun run() {
        // Before anything reads a path: the database, the user config.yaml and the file-based
        // registries all resolve through RefioHome, and a service that already resolved one would
        // not see a later change.
        refioHome?.let { RefioHome.override(it) }

        runScopeMcpServers = try {
            mcpServer.map { MCPServerConfigFile.parse(it.toFile()) }
        } catch (e: IllegalArgumentException) {
            throw UsageError(e.message ?: "Invalid --mcp-server file")
        }
        runScopeMcpServers.groupBy { it.id }.filterValues { it.size > 1 }.keys.firstOrNull()?.let {
            throw UsageError("--mcp-server declares id '$it' more than once")
        }

        contextRefs = try {
            contextRef.map { ContextRefSpec.parse(it) }
        } catch (e: IllegalArgumentException) {
            throw UsageError(e.message ?: "Invalid --context-ref")
        }
        contextRefs.filter { it.type == pl.jclab.refio.api.models.ContextType.IMAGE }.forEach { ref ->
            val check = pl.jclab.refio.cli.tui.input.TuiContextValidator.validate("@image:${ref.path}", project.toAbsolutePath().toString())
            if (!check.isValid) {
                throw UsageError("--context-ref: ${check.warning}")
            }
        }

        trustOverride = try {
            parseTrustFlags(trust, noTrust)
        } catch (e: IllegalArgumentException) {
            throw UsageError(e.message ?: "--trust and --no-trust cannot be combined")
        }

        // Parse run-scope config overrides up front so a bad key/value fails loud (non-zero exit)
        // before any heavy initialization.
        val overrides = try {
            if (config.isEmpty() && configFile == null) emptyMap()
            else RunConfigOverrides.parse(config, configFile?.readText())
        } catch (e: IllegalArgumentException) {
            throw UsageError(e.message ?: "Invalid config override")
        }

        // --max-cost is sugar over a run-scope override of agent.max_cost_usd.
        maxCost?.let { if (it < 0) throw UsageError("--max-cost must be >= 0") }
        attempts?.let { if (it !in 1..8) throw UsageError("--attempts must be between 1 and 8") }
        val effectiveOverrides = overrides +
            listOfNotNull(
                maxCost?.let { ConfigKeys.AGENT_MAX_COST_USD.key to it.toString() },
                attempts?.let { ConfigKeys.ATTEMPTS_COUNT.key to it.toString() },
                attemptIsolation?.let { ConfigKeys.ATTEMPTS_ISOLATION.key to it },
            )

        if (printConfig) {
            runPrintConfig(withNoEgress(effectiveOverrides, noEgress))
            return
        }

        if (mcpProbe) {
            runMcpProbe(withNoEgress(effectiveOverrides, noEgress))
            return
        }

        if (acp) {
            val conflicting = listOfNotNull(
                "--headless".takeIf { headless },
                "--prompt".takeIf { prompt != null },
                "--prompt-file".takeIf { promptFile != null },
                "--multi-agent".takeIf { multiAgent != null },
                "--auto-approve".takeIf { autoApprove != null },
                "--resume".takeIf { resume != null },
                "--continue".takeIf { continueLast },
                "--fork".takeIf { fork != null },
                "--new".takeIf { newSession },
                "--until".takeIf { until != null },
                "--goal".takeIf { goal != null },
            )
            if (conflicting.isNotEmpty()) {
                throw UsageError("--acp cannot be combined with ${conflicting.joinToString()}: the IDE sends the prompts and answers the approvals")
            }
            runAcp(withSelectedModel(withNoEgress(effectiveOverrides, noEgress), model))
            return
        }

        gateTrend?.let { history ->
            println(StabilizationGate.renderTrend(StabilizationGate.parseHistory(history.readText())))
            return
        }

        gateDir?.let { dir ->
            runGate(dir, gateBaseline, gateMinPassRate, gateTolerance, gateBaselineFile, gateWriteBaseline, gateHistory, gateCommit)
            return
        }

        val autoApproveRegex = autoApprove?.let {
            try { Regex(it) } catch (e: Exception) { throw UsageError("--auto-approve is not a valid regex: ${e.message}") }
        }

        val effectivePrompt = prompt ?: promptFile?.readText()
        if (background || jobs != null || jobId != null || confirm != null) {
            if (mode != null && mode != TaskMode.AGENT) throw UsageError("Background jobs support only AGENT mode")
            if (background == (jobs != null) || headless || acp || multiAgent != null || resume != null ||
                (background != (effectivePrompt != null)) || (jobId != null) != (jobs != null && jobs !in listOf("work", "list")) ||
                (confirm != null && jobs !in listOf("apply", "discard")) || jobs == "enqueue")
                throw UsageError("Use --background --prompt or --jobs <command> [--job-id <id>]")
            if (background && (noEgress || trustOverride != null || model != null || effectiveOverrides.isNotEmpty()))
                throw UsageError("Set model, trust and network options on --jobs work")
            try {
                echo(pl.jclab.refio.cli.jobs.JobCommand(project).run(jobs ?: "enqueue", effectivePrompt ?: jobId.orEmpty(),
                    confirm, withSelectedModel(withNoEgress(effectiveOverrides, noEgress), model), trustOverride))
            } catch (e: Exception) { throw UsageError(e.message ?: "Job failed") }
            return
        }
        validateSessionFlags(effectivePrompt != null)
        validateLongTaskFlags()

        // --no-egress reaches the egress gate as a run-scope override. The interactive TUI folds it
        // in by itself, because Ctrl+N must be able to replace it during the session.
        if (headless && multiAgent != null) {
            runMultiAgent(withSelectedModel(withNoEgress(effectiveOverrides, noEgress), model), autoApproveRegex)
        } else if (headless && resume != null && effectivePrompt == null) {
            runHeadless(withSelectedModel(withNoEgress(effectiveOverrides, noEgress), model), "", autoApproveRegex, resumeTaskId = resume)
        } else if (headless && effectivePrompt != null) {
            runHeadless(withSelectedModel(withNoEgress(effectiveOverrides, noEgress), model), effectivePrompt, autoApproveRegex, start = sessionStart(SessionStart.New))
        } else if (headless) {
            echo("Error: --headless requires --prompt, --prompt-file, --multi-agent <file> or --resume <taskId>", err = true)
            throw ProgramResult(HeadlessExit.FAILURE)
        } else {
            // Run-scope overrides apply to the interactive TUI too, so a user can point Ollama /
            // LM Studio at a different endpoint (or tweak any config key) for one session without
            // editing config.yaml or building a synthetic config. Same validated map as headless.
            launchTuiApp(project, mode, model, noEgress, effectiveOverrides, sessionStart(SessionStart.Last), trustOverride)
        }
    }

    private fun runMultiAgent(runConfigOverrides: Map<String, String>, autoApproveRegex: Regex?) {
        var exitCode = HeadlessExit.SUCCESS
        runBlocking {
            val bootstrap = StandaloneCoreBootstrap(project, runConfigOverrides, runScopeMcpServers, trustOverride = trustOverride)
            try {
                val router = bootstrap.initialize()
                projectTrustLine(bootstrap.projectTrust)?.let { echo(it, err = true) }
                bootstrap.awaitMcpReady()
                val yamlContent = multiAgent!!.readText()
                val definition = pl.jclab.refio.core.agents.MultiAgentTaskParser.parse(yamlContent)

                echo("Refio Multi-Agent — project: ${project.toAbsolutePath()}", err = true)
                echo("Session: ${definition.name} (${definition.agents.size} agents)", err = true)

                // Split the combined "provider/model" (e.g. "ollama/qwen3.5:9b") like the single-turn
                // headless path does; passing it whole left the provider unset, so the turn resolved
                // it as "openrouter/ollama/qwen3.5:9b" — an invalid model id that failed every agent.
                val (maProvider, maModel) = splitProviderModel(model)
                val result = runMultiAgentSession(
                    router,
                    MultiAgentSessionRequest(
                        name = definition.name,
                        yamlDefinition = yamlContent,
                        model = maModel,
                        provider = maProvider
                    ),
                    autoApproveRegex,
                )

                // Print results per agent
                for (agent in result.agents) {
                    val status = if (agent.success == true) "OK" else agent.status
                    echo("[$status] ${agent.agentName}: tokens=${agent.tokensUsed}, cost=$${String.format(java.util.Locale.US, "%.4f", agent.costUsd)}", err = true)
                    if (agent.response != null) {
                        println("--- ${agent.agentName} ---")
                        println(agent.response)
                        println()
                    }
                    if (agent.error != null) {
                        System.err.println("  Error: ${agent.error}")
                    }
                }

                // Summary
                echo("Total: tokens=${result.totalTokens}, cost=$${String.format(java.util.Locale.US, "%.4f", result.totalCostUsd)}, duration=${result.durationMs}ms", err = true)

                // Emit a run.json so the e2e harness can assert on a multi-agent run the same way it
                // does a single turn (status gate, file needles, build) plus agent execution order.
                // Unlike runHeadless there is no single task to export; the snapshot is synthesized
                // from the per-agent session result, with agents sorted into real execution order.
                if (outputFormat == "json") {
                    val level = SessionDebugOptions.levelFromString(debugLevel)
                    val snapshot = router.sessionDebugExporter.exportMultiAgent(
                        result, model, SessionDebugOptions.forLevel(level)
                    ).copy(projectTrust = projectTrustInfo(bootstrap.projectTrust))
                    val json = router.sessionDebugExporter.toJson(snapshot)
                    val target = outputFile
                    if (target != null) {
                        target.toFile().writeText(json)
                        echo("Wrote run.json -> ${target.toAbsolutePath()} (${json.length} bytes)", err = true)
                    } else {
                        println(json)
                    }
                }

                // Any agent that did not succeed makes the run a failure for exit-code purposes.
                if (result.agents.any { it.success != true }) exitCode = HeadlessExit.FAILURE
            } catch (e: Exception) {
                echo("Error: ${e.message}", err = true)
                exitCode = HeadlessExit.FAILURE
            } finally {
                bootstrap.shutdown()
            }
        }
        if (exitCode != HeadlessExit.SUCCESS) throw ProgramResult(exitCode)
    }

    /**
     * Connects the declared MCP servers and reports what reached the agent's tool registry.
     * Exits non-zero when any server failed to connect, so a harness can gate on it.
     */
    private fun runMcpProbe(runConfigOverrides: Map<String, String>) {
        var exitCode = HeadlessExit.SUCCESS
        runBlocking {
            val bootstrap = StandaloneCoreBootstrap(project, runConfigOverrides, runScopeMcpServers, trustOverride = trustOverride)
            try {
                val router = bootstrap.initialize()
                val projectId = ProjectIdGenerator.generate(project.toAbsolutePath())
                val declared = MCPManager.getAllServers(projectId)

                McpProbe.awaitSettled(projectId, declared.map { it.id }, MCP_PROBE_TIMEOUT_MS)

                val report = McpProbe.render(
                    MCPManager.getConnectionInfo(projectId),
                    router.getToolRegistry().getToolNames()
                )
                println(report.text)
                if (!report.allConnected) exitCode = HeadlessExit.FAILURE
            } catch (e: Exception) {
                echo("Error: ${e.message}", err = true)
                exitCode = HeadlessExit.FAILURE
            } finally {
                bootstrap.shutdown()
            }
        }
        if (exitCode != HeadlessExit.SUCCESS) throw ProgramResult(exitCode)
    }

    private fun runPrintConfig(runConfigOverrides: Map<String, String>) {
        runBlocking {
            val bootstrap = StandaloneCoreBootstrap(project, runConfigOverrides, trustOverride = trustOverride)
            try {
                val router = bootstrap.initialize()
                val entries = ConfigKeys.allKeys()
                    .sortedBy { it.key }
                    .map { ck ->
                        ConfigPrintView.Entry(
                            key = ck.key,
                            value = router.configService.getTyped(ck)?.toString() ?: "",
                            isOverride = ck.key in runConfigOverrides
                        )
                    }
                println(ConfigPrintView.render(entries))
                println(projectTrustReport(bootstrap.projectTrust))
            } catch (e: Exception) {
                echo("Error: ${e.message}", err = true)
            } finally {
                bootstrap.shutdown()
            }
        }
    }

    /**
     * Write a run.json even when the headless turn threw before the normal export path ran (e.g.
     * the LLM stream aborting on the first call). Reuses the DB-backed exporter - the task row
     * already exists - so the document carries whatever was persisted, then appends the fatal error
     * and forces the FAILED status. Falls back to a minimal hand-built document only when there is
     * no task to export (createTask itself failed). Must never throw: it runs on the error path.
     */
    private fun writeEmergencyRunJson(
        router: pl.jclab.refio.core.api.CoreApiRouter?,
        taskId: String?,
        target: Path?,
        debugLevel: String,
        error: Throwable,
    ) {
        val fatal = "fatal: ${error::class.simpleName}: ${error.message}"
        val json: String = if (router != null && taskId != null) {
            // Force the outcome to FAILED so session.status reflects the crash, then export.
            runCatching {
                router.taskRepository.update(id = taskId, status = pl.jclab.refio.core.db.TaskStatus.FAILED)
            }
            val level = SessionDebugOptions.levelFromString(debugLevel)
            val snapshot = router.sessionDebugExporter.export(taskId, SessionDebugOptions.forLevel(level))
            val withError = snapshot.copy(
                errors = snapshot.errors + fatal,
                finalOutput = snapshot.finalOutput ?: fatal,
            )
            router.sessionDebugExporter.toJson(withError)
        } else {
            // No task to export - emit the smallest valid document the harness can still parse.
            val escaped = fatal.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", " ").replace("\r", " ")
            """{"schemaVersion":$SESSION_DEBUG_SCHEMA_VERSION,"session":{"status":"FAILED"},"errors":["$escaped"]}"""
        }
        if (target != null) {
            target.toFile().writeText(json)
            echo("Wrote emergency run.json -> ${target.toAbsolutePath()} (${json.length} bytes)", err = true)
        } else {
            println(json)
        }
    }

    /**
     * Aggregate an e2e gate out-dir into a pass-rate verdict and exit. Reads the runner's
     * results.jsonl (written when E2E_OUT_DIR is set), prints a human summary to stderr and the
     * machine-readable report to stdout, and exits red (FAILURE) when the pass-rate misses the floor
     * or regresses below the baseline. No LLM call.
     */
    private fun runGate(
        dir: Path,
        baseline: Double?,
        minPassRate: Double?,
        tolerance: Double,
        baselineFile: Path?,
        writeBaseline: Path?,
        history: Path?,
        commit: String?,
    ) {
        val resultsFile = dir.resolve("results.jsonl")
        if (!resultsFile.exists()) {
            echo("Error: $resultsFile not found (run e2e-run.sh with E2E_OUT_DIR=$dir first)", err = true)
            throw ProgramResult(HeadlessExit.FAILURE)
        }
        val report = StabilizationGate.aggregate(StabilizationGate.parseResults(resultsFile.readText()))

        // Snapshot the current per-scenario pass-rates as a baseline and exit (no verdict).
        if (writeBaseline != null) {
            writeBaseline.writeText(StabilizationGate.baselineJson(StabilizationGate.baselineFrom(report)))
            echo("gate: wrote per-scenario baseline (${report.byScenario.size} scenarios) to $writeBaseline", err = true)
            return
        }

        // Record this run in the commit-attributed history (every verdict run, green or red).
        if (history != null) {
            val attributedCommit = commit ?: System.getenv("GATE_COMMIT") ?: "unknown"
            val entry = StabilizationGate.historyEntry(report, attributedCommit, System.currentTimeMillis())
            history.toFile().appendText(StabilizationGate.historyEntryJson(entry) + "\n")
            echo("gate: appended history entry for $attributedCommit to $history", err = true)
        }

        echo("gate: ${report.passed}/${report.total} passed (${"%.1f".format(java.util.Locale.US, report.passRate * 100)}%)", err = true)
        if (report.byFailureMode.isNotEmpty()) {
            echo("  failures by mode: ${report.byFailureMode}", err = true)
        }

        // Per-scenario baseline: hold each scenario to its own entry, red if any scenario regresses.
        if (baselineFile != null) {
            val baselines = StabilizationGate.parseBaseline(baselineFile.readText())
            // Per-scenario mode: the baseline governs, so the absolute floor is off (0.0) unless set.
            val decision = StabilizationGate.decidePerScenario(report, baselines, minPassRate ?: 0.0, tolerance)
            decision.scenarios.forEach { s ->
                val deltaStr = s.delta?.let { " (${"%+.1f".format(java.util.Locale.US, it * 100)} pts vs baseline)" } ?: ""
                echo(
                    "  ${if (s.green) "GREEN" else "RED"} ${s.scenario}: ${"%.1f".format(java.util.Locale.US, s.passRate * 100)}%$deltaStr - ${s.reason}",
                    err = true
                )
            }
            echo("  ${if (decision.green) "GREEN" else "RED"} overall", err = true)
            println(StabilizationGate.reportJson(report, decision))
            if (!decision.green) {
                throw ProgramResult(HeadlessExit.FAILURE)
            }
            return
        }

        // Single global baseline (original behaviour): the floor defaults to 1.0.
        val decision = StabilizationGate.decide(report, baseline, minPassRate ?: 1.0, tolerance)
        if (report.byScenario.size > 1) {
            report.byScenario.forEach { (s, rate) -> echo("  scenario $s: ${"%.1f".format(java.util.Locale.US, rate * 100)}%", err = true) }
        }
        decision.delta?.let { echo("  delta vs baseline: ${"%+.1f".format(java.util.Locale.US, it * 100)} pts", err = true) }
        echo("  ${if (decision.green) "GREEN" else "RED"} - ${decision.reason}", err = true)
        println(StabilizationGate.reportJson(report, decision))
        if (!decision.green) {
            throw ProgramResult(HeadlessExit.FAILURE)
        }
    }

    /**
     * ACP agent mode: the IDE launches this process and talks JSON-RPC over stdin/stdout.
     * stdout is claimed for the protocol before anything else runs (see [AcpStdio.claimStdout]).
     */
    private fun runAcp(runConfigOverrides: Map<String, String>) {
        val protocolOut = AcpStdio.claimStdout()

        val (selectedProvider, selectedModel) = splitProviderModel(model)
        val startMode = when (mode) {
            TaskMode.CHAT -> pl.jclab.refio.core.db.TaskMode.CHAT
            TaskMode.PLAN -> pl.jclab.refio.core.db.TaskMode.PLAN
            TaskMode.AGENT, null -> pl.jclab.refio.core.db.TaskMode.AGENT
        }
        val backend = StandaloneAcpBackend(runConfigOverrides, selectedModel, selectedProvider, runScopeMcpServers, trustOverride)
        runBlocking {
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
            val peer = AcpPeer(System.`in`, protocolOut, scope)
            val agent = AcpAgent(peer, backend, startMode, scope)
            agent.install()
            try {
                peer.run()
            } finally {
                agent.shutdown()
                scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
                backend.close()
            }
        }
    }

    /**
     * Split a combined "provider/model" string (e.g. "ollama/qwen3.5:122b") into
     * (provider, model). Mirrors the interactive TUI so headless resolves the model the
     * same way. Null/blank → (null, null) so runTurn/chat fall back to config.
     */
    private fun splitProviderModel(combined: String?): Pair<String?, String?> {
        if (combined.isNullOrBlank()) return Pair(null, null)
        val slashIdx = combined.indexOf('/')
        return if (slashIdx > 0) {
            Pair(combined.substring(0, slashIdx), combined.substring(slashIdx + 1))
        } else {
            Pair(null, combined)
        }
    }

    private fun runHeadless(
        runConfigOverrides: Map<String, String>,
        promptText: String,
        autoApproveRegex: Regex?,
        /** Set to continue a stopped long task with its next round; [promptText] is then empty. */
        resumeTaskId: String? = null,
        /** The task the prompt goes to when [resumeTaskId] is not set. */
        start: SessionStart = SessionStart.New,
    ) {
        var exitCode = HeadlessExit.SUCCESS
        runBlocking {
            val cliScope = this
            val bootstrap = StandaloneCoreBootstrap(project, runConfigOverrides, runScopeMcpServers, trustOverride = trustOverride)
            var autoApproveListener: AutoApproveListener? = null
            // Hoisted so the catch block can still emit an emergency run.json when the turn throws
            // (e.g. the LLM stream aborts on the first call) instead of leaving --output json empty.
            var routerRef: pl.jclab.refio.core.api.CoreApiRouter? = null
            var headlessTaskId: String? = null
            try {
                val router = bootstrap.initialize()
                routerRef = router
                projectTrustLine(bootstrap.projectTrust)?.let { echo(it, err = true) }
                // Before the first LLM call builds its tool schema, or an MCP tool that is still
                // connecting will simply be absent and the model will report it as unavailable.
                bootstrap.awaitMcpReady()
                // Headless approvals are decided at once (by the pattern, or refused without one) so
                // a command that needs approval does not hang on the timeout and fail the turn.
                autoApproveListener = AutoApproveListener(router.toolApprovalService, autoApproveRegex, cliScope)
                // An existing task (--resume, --continue, --fork) keeps its own mode unless --mode says otherwise.
                val existingTaskId = resumeTaskId?.also { checkResumable(router, it) } ?: existingTaskFor(router, start)
                val existingMode = existingTaskId?.let { id ->
                    router.taskRouter.getTask(id)?.mode?.let { m -> runCatching { TaskMode.valueOf(m) }.getOrNull() }
                }
                val headlessMode = mode ?: existingMode ?: TaskMode.AGENT
                echo("Refio CLI — project: ${project.toAbsolutePath()}, mode: $headlessMode", err = true)

                // Create task
                val coreMode = when (headlessMode) {
                    TaskMode.CHAT -> pl.jclab.refio.core.db.TaskMode.CHAT
                    TaskMode.PLAN -> pl.jclab.refio.core.db.TaskMode.PLAN
                    TaskMode.AGENT -> pl.jclab.refio.core.db.TaskMode.AGENT
                }
                val taskId = existingTaskId ?: router.taskRouter.createTask(CreateTaskRequest(
                    name = "headless-${System.currentTimeMillis()}",
                    mode = coreMode
                )).id
                headlessTaskId = taskId
                echo("Task: $taskId (continue it with --resume $taskId)", err = true)

                // Route exactly like the interactive TUI / IntelliJ plugin: PLAN/AGENT go through
                // the AgentTurnLoop (via the message runner) - the full agentic loop that actually
                // runs tools and writes files. CHAT goes through ChatService. The previous headless
                // path used WorkflowOrchestrator, whose AGENT branch only produced a plan and stopped
                // (one createPlan call, no execution), so headless runs never did the work.
                val (selectedProvider, selectedModel) = splitProviderModel(model)

                // Progress visibility: turn/tool events are mirrored to refio-cli.log AND printed
                // to stderr so a headless run isn't a black box.
                //
                // Always pass a stream callback so the turn LLM calls (and CHAT) stream from the
                // provider — matching the IntelliJ plugin, which always streams for its live UI.
                // Streaming keeps the socket alive token-by-token (Ktor socketTimeoutMillis resets on
                // every chunk), so it never trips the STREAM_IDLE_CEILING (300s socket-idle) timeout.
                // A single NON-streaming request, by contrast, sends no bytes until the whole response
                // is ready, so a slow/cold model that takes >300s to produce the full body looks like a
                // dead connection and is killed — which is exactly why qwen3.5 timed out headless but
                // worked in the plugin (same core, same num_ctx). --verbose only controls whether the
                // streamed deltas are ECHOED to stderr; streaming happens either way.
                // stdout stays reserved for the run.json document / final text result.
                val turnListener = HeadlessTurnListener { id ->
                    router.taskRepository.findById(id)?.let { TaskSpend(it.tokensIn + it.tokensOut, it.costUsd) }
                }
                val tokenStream: (pl.jclab.refio.core.api.StreamChunk) -> Unit = { chunk ->
                    if (verbose) { System.err.print(chunk.delta); System.err.flush() }
                }

                if (coreMode != pl.jclab.refio.core.db.TaskMode.CHAT) {
                    applyLongTaskFlags(router, taskId)
                }
                // A single turn, or rounds until --until / --goal holds, through the same runner the
                // TUI, the IDE and ACP use; it also keeps the task's status (RUNNING, then the
                // outcome) so the exported run.json reports what really happened. --resume goes on
                // with a stopped loop's next round instead.
                val outcome = router.messageTurnRunner.run(
                    MessageTurn(
                        taskId = taskId,
                        mode = coreMode,
                        input = promptText,
                        contextRefs = contextRefs,
                        model = selectedModel,
                        provider = selectedProvider,
                        resume = resumeTaskId != null,
                    ),
                    MessageTurnHooks(
                        streamCallback = tokenStream,
                        turnListener = turnListener,
                        longTaskListener = HeadlessRoundListener(),
                    ),
                )
                val output: String = when (outcome) {
                    is MessageTurnOutcome.Chat -> outcome.response.output
                    MessageTurnOutcome.NothingToResume -> throw UsageError("Task $taskId has no stopped long task to continue")
                    is MessageTurnOutcome.Turn -> {
                        outcome.loop?.let {
                            echo("■ long task ${it.status.name.lowercase()} after ${it.roundsDone} rounds" + (it.stopReason?.let { why -> ": $why" } ?: ""), err = true)
                        }
                        if (router.longTaskRouter.canResume(taskId)) {
                            echo("  continue it with: --resume $taskId", err = true)
                        }
                        // Exit code mirrors the outcome so a CI step gating on $? sees a FAILED /
                        // INCOMPLETE run (or a loop that did not reach its condition) as a failure.
                        exitCode = HeadlessExit.forStatus(outcome.status)
                        outcome.result.response
                    }
                }

                val jsonMode = outputFormat == "json"
                if (jsonMode) {
                    val level = SessionDebugOptions.levelFromString(debugLevel)
                    val snapshot = router.sessionDebugExporter.export(taskId, SessionDebugOptions.forLevel(level))
                        .copy(projectTrust = projectTrustInfo(bootstrap.projectTrust))
                    val json = router.sessionDebugExporter.toJson(snapshot)
                    val target = outputFile
                    if (target != null) {
                        target.toFile().writeText(json)
                        echo("Wrote run.json -> ${target.toAbsolutePath()} (${json.length} bytes)", err = true)
                    } else {
                        println(json)
                    }
                } else if (output.isNotBlank()) {
                    println(output)
                }
            } catch (e: Exception) {
                echo("Error: ${e.message}", err = true)
                exitCode = HeadlessExit.FAILURE
                // Emergency run.json. A fatal error (e.g. the LLM stream aborting on the first call)
                // used to leave --output json with NO file at all, so the harness recorded
                // "no run.json produced" and lost every diagnostic. Persist the FAILED outcome and
                // export a snapshot so each headless run always yields a machine-readable record.
                // Best-effort and self-contained: a failure here must not mask the original error.
                if (outputFormat == "json") {
                    runCatching {
                        writeEmergencyRunJson(routerRef, headlessTaskId, outputFile, debugLevel, e)
                    }.onFailure { echo("Failed to write emergency run.json: ${it.message}", err = true) }
                }
            } finally {
                autoApproveListener?.job?.cancel()
                bootstrap.shutdown()
            }
        }
        if (exitCode != HeadlessExit.SUCCESS) throw ProgramResult(exitCode)
    }

    /** The flags that pick the session the run works in, given whether a prompt was passed. */
    private fun sessionStart(default: SessionStart): SessionStart = when {
        resume != null -> SessionStart.Resume(resume!!)
        fork != null -> SessionStart.Fork(fork!!)
        continueLast -> SessionStart.Last
        newSession -> SessionStart.New
        else -> default
    }

    /** `--resume`, `--continue`, `--fork` and `--new` each pick one session; together they contradict each other. */
    private fun validateSessionFlags(hasPrompt: Boolean) {
        val picked = listOfNotNull(
            "--resume".takeIf { resume != null },
            "--continue".takeIf { continueLast },
            "--fork".takeIf { fork != null },
            "--new".takeIf { newSession },
        )
        if (picked.size > 1) {
            throw UsageError("${picked.joinToString(" and ")} cannot be combined: each picks the session to work in")
        }
        val flag = picked.firstOrNull() ?: return
        if (multiAgent != null) {
            throw UsageError("$flag cannot be combined with --multi-agent: a multi-agent run creates its own tasks")
        }
        if (!headless) {
            return
        }
        if (newSession) {
            throw UsageError("--new is for the TUI: a headless run starts a new task unless --resume, --continue or --fork is given")
        }
        if ((continueLast || fork != null) && !hasPrompt) {
            throw UsageError("$flag needs --prompt or --prompt-file in headless mode: it is the message sent to the session")
        }
    }

    /** The loop flags only make sense for a single headless AGENT task. */
    private fun validateLongTaskFlags() {
        // Without a prompt, a headless --resume continues a stopped long task with its next round.
        if (resume != null && headless && prompt == null && promptFile == null) {
            if ((mode ?: TaskMode.AGENT) != TaskMode.AGENT) {
                throw UsageError("--resume without --prompt continues a long task, which runs in AGENT mode; add --prompt to send the task a message instead")
            }
        }
        val loopFlags = until != null || goal != null || maxRounds != null || maxHours != null
        if (!loopFlags) {
            return
        }
        if (!headless || multiAgent != null) {
            throw UsageError("--until, --goal, --max-rounds and --max-hours need --headless with --prompt; in the TUI use /until and /long")
        }
        if ((mode ?: TaskMode.AGENT) != TaskMode.AGENT) {
            throw UsageError("--until and --goal need --mode AGENT: only an agent that can change files can make the check pass")
        }
        if (until == null && goal == null && resume == null) {
            throw UsageError("--max-rounds and --max-hours need --until <command>, --goal <text> or --resume <taskId>")
        }
    }

    /** A resumed long task must exist in this Refio home, belong to --project (its tools work in that folder) and be stopped. */
    private fun checkResumable(router: pl.jclab.refio.core.api.CoreApiRouter, taskId: String) {
        try {
            SessionStart.requireInProject(router.taskRouter, taskId, project)
        } catch (e: IllegalArgumentException) {
            throw UsageError(e.message ?: "Task $taskId cannot be resumed")
        }
        if (!router.longTaskRouter.canResume(taskId)) {
            throw UsageError("Task $taskId has no stopped long task to continue; add --prompt to send it a message instead")
        }
    }

    /** The task --resume, --continue or --fork points at for a headless prompt; null starts a new one. */
    private fun existingTaskFor(router: pl.jclab.refio.core.api.CoreApiRouter, start: SessionStart): String? {
        val projectId = ProjectIdGenerator.generate(project.toAbsolutePath().normalize())
        val taskId = try {
            SessionStart.taskFor(start, router.taskRouter, project, projectId)
        } catch (e: IllegalArgumentException) {
            throw UsageError(e.message ?: "Cannot open the session")
        }
        if (start == SessionStart.Last && taskId == null) {
            throw UsageError("There is no earlier session in this project to continue; leave out --continue to start one")
        }
        if (start is SessionStart.Fork && taskId != null) {
            echo("Forked task ${start.taskId} into $taskId", err = true)
        }
        return taskId
    }

    /** Applies --until, --goal, --max-rounds and --max-hours the way /until, /goal and /long do in the TUI. */
    private fun applyLongTaskFlags(router: pl.jclab.refio.core.api.CoreApiRouter, taskId: String) {
        goal?.let { router.taskRouter.setGoal(taskId, it) }
        val commands = listOfNotNull(
            until?.let { LongTaskCommand.Until(it) },
            maxRounds?.let { LongTaskCommand.Rounds(it) },
            maxHours?.let { LongTaskCommand.Hours(it) },
            LongTaskCommand.On.takeIf { goal != null },
        )
        if (commands.isEmpty()) {
            return
        }
        commands.forEach { router.longTaskRouter.handle(taskId, it) }
        echo(router.longTaskRouter.handle(taskId, LongTaskCommand.Status), err = true)
    }

    private companion object {
        /** Long enough for a stdio server to spawn an interpreter, short enough to fail fast. */
        const val MCP_PROBE_TIMEOUT_MS = 20_000L
    }
}

fun main(args: Array<String>) = RefioCommand().main(args)
