# AGENTS.md

This file provides guidance to AI coding agents when working with code in this repository.

The rules for how to work here (language, risk and approvals, tests, commits and branches, docs) are in `WORKFLOW.md`. Read it before starting any task.

## What is Refio

Local-first AI coding assistant for IntelliJ IDEA and the terminal. Kotlin/JVM project with three Gradle modules, each with its own source tree.

## Build Commands

```bash
# Build & run
./gradlew :intellij-plugin:runIde          # Launch sandbox IDE with plugin
./gradlew :intellij-plugin:buildPlugin     # Build plugin ZIP → intellij-plugin/build/distributions/
./gradlew :cli:installDist                 # Build CLI → cli/build/install/cli/bin/cli
./gradlew :cli:refioArchive                # Self-contained CLI with a jlink Java runtime → cli/build/refio-dist/refio-<ver>-<os>-<arch>.tar.gz|.zip + .sha256 (Gradle on JDK 21+)

# Run CLI
./cli/build/install/cli/bin/cli --project /path/to/project --mode AGENT --model ollama/qwen3.5:9b

# Testing
./gradlew test                             # All modules
./gradlew :core:test                       # Core tests only
./gradlew :core:test --tests "pl.jclab.refio.core.tools.implementations.ReadFileToolTest"  # Single test class
./gradlew :core:test --tests "*.ReadFileToolTest*should have correct tool name*"           # Single test method (names are backtick sentences)

# Quality
./gradlew :intellij-plugin:check           # Includes detectSensitiveLogging task
./gradlew :core:jacocoTestCoverageVerification # Coverage gate (50% minimum instructions, wired into :core:check)
./gradlew :intellij-plugin:jacocoTestReport    # Plugin coverage report (HTML/XML only, no threshold - tests live in :core)
```

## Module Architecture

Three Gradle modules, each with its own source directory:

- **`:core`** - IDE-independent logic (LLM clients, tools, RAG, agents, DB). Source in `core/src/main/kotlin/`. Targets JDK 17.
- **`:intellij-plugin`** - IntelliJ plugin UI and services. Uses the IntelliJ Platform Gradle Plugin 2.x. Source in `intellij-plugin/src/main/kotlin/`. Depends on `:core`. Targets IntelliJ 2026.1 (IC), builds `242`-`263.*`. Compiled against JDK 21.
- **`:cli`** - Standalone TUI. Source in `cli/src/main/kotlin/`. Depends on `:core`. Uses Clikt 5.0.2 + Mordant 3.0.1 + JLine 3.26.3. Targets JDK 17.

All modules use the Kotlin 2.3.20 compiler with `apiVersion`/`languageVersion` pinned to 1.9 for source compatibility.

## Key Architectural Layers

```
UI (IntelliJ Swing / TUI Mordant)
  → Service Layer (SessionManager, MessageDispatcher)
    → Domain Routers (14 routers: Task, Chat, Agent, Subtask, Config, Prompts, Tool, RAG, ApiLogs, MultiAgent, ProjectContext, Subagent, Snapshot, LongTask)
    → CoreApiRouter (composition root - creates dependencies, exposes routers, no business logic)
      → Execution (MessageTurnRunner, shared by IDE / TUI / headless / ACP
                   → ChatService for CHAT | AgentTurnLoop → TurnExecutor for PLAN/AGENT)
        → LLMClient (9 provider adapters) + ToolRegistry (37 tools) + ContextService (14 providers)
          → Infrastructure (SQLite via Exposed ORM, Ktor HTTP, Caffeine cache)
```

Callers access domain routers directly via `coreApiRouter.taskRouter`, `coreApiRouter.chatRouter`, etc. CoreApiRouter itself is a thin composition root (~360 LOC) with no facade methods.

## Three Execution Modes

- **CHAT** - No tools. Conversation-only via ChatRouter → ChatService.
- **PLAN** - Read-only tools (the read-only subset). AgentTurnLoop with max 200 iterations.
- **AGENT** - Full read/write tool set (37 tools). AgentTurnLoop with max 200 iterations. File snapshots before edits.

Subagents use a nested invocation model (max depth 3) with custom system prompts and tool filtering.

## Headless CLI Self-Testing

The CLI runs the **same** `AgentTurnLoop` / tools / context pipeline as the IntelliJ plugin, but headless and scriptable. This lets the agent (Claude) **reproduce and verify Refio's own runtime behavior** - turn loop, tool selection, guardrails, a model's tool-use discipline - without the IDE, and inspect the result from logs and a metrics file.

**Consent rule (mandatory).** Claude must **propose a concrete command and wait for the user to agree before running any headless turn.** Every run spends tokens / local GPU time and **writes files into `--project`**. Never auto-launch a turn, never point `--project` at a real repo you don't want mutated (use a throwaway dir), and prefer the safety rails below. `--print-config` is the only no-consent-needed call (it makes no LLM call and writes nothing).

### Build & invoke

```bash
# Build/refresh the installed dist (do this after any :cli or :core change)
gradlew.bat -p "D:/_work/Saas/refio" :cli:installDist      # Windows
./gradlew :cli:installDist                                  # macOS / Linux, from the repository root

# One headless AGENT turn, metrics to a file, prompt from a file (avoids shell quoting)
refio.bat -p <throwaway-project> --headless --model ollama/qwen3.6:35b \
  --prompt-file <prompt.md> --output json --output-file <run.json>
# macOS / Linux: the same arguments with ./refio in place of refio.bat
```

`refio.bat` and `./refio` wrap `cli/build/install/cli/bin/cli`. Headless needs one of `--prompt`, `--prompt-file`, or `--multi-agent <file>`.

### Key flags

| Flag | Purpose |
|---|---|
| `-p, --project <dir>` | Project root = **PathSandbox boundary**; agent file writes are confined here. |
| `-m, --mode CHAT\|PLAN\|AGENT` | Execution mode (default from config). |
| `--model <provider/model>` | Override the LLM. In headless it applies to **every slot** (turn, editing, plan, subagents) via `ui.selected_model` - see gotcha. |
| `--prompt` / `--prompt-file` | The instruction (file form avoids quoting issues). |
| `--output json` + `--output-file <f>` | Write a `run.json` with metrics (tokens/cost/iterations/status) instead of stdout. |
| `--debug-level minimal\|standard\|full\|judge` | Detail in the JSON output. |
| `--config k=v` (repeatable) / `--config-file <f>` | Run-scope config overrides (headless **and** interactive TUI). E.g. `--config agent.max_turn_minutes=20` or retarget a provider: `--config providers.ollama.ollama_endpoint=http://127.0.0.1:11434` / `--config providers.lmstudio.lmstudio_base_url=...`. |
| `--trust` / `--no-trust` | Let the project's own commands (hooks, `verify.command`, `mcp:` from `<project>/.refio/config.yaml`, and the build check after AGENT turns) run for this run only, or keep them off even when trusted; not saved, cannot be combined; allowed with `--acp`. `--trust` does not override a project marked as not trusted. |
| `--print-config` | Print resolved config (overrides applied) and exit - **no LLM call, writes nothing**. |
| `--acp` | Run as an Agent Client Protocol (v1) agent over stdin/stdout for JetBrains AI Assistant or Zed. The IDE sends the project directory, prompts and approvals; `--model`, `--mode`, `--config`, `--no-egress`, `--max-cost`, `--mcp-server` still apply; cannot be combined with `--headless`, `--prompt*`, `--auto-approve`, `--until`, `--goal`, `--resume`, `--continue`, `--fork`, `--new`. Supports `session/load` (the IDE reopens an earlier task and gets its conversation replayed), images in prompts (saved to `.refio/images/`), and runs `run_terminal_command` in the IDE's terminal when the IDE offers one; not yet: choosing the model from the IDE, the IDE's editor buffers. Code in `cli/acp/`. |
| `--until "<cmd>"` / `--goal "<condition>"` | Run the task as a long task: rounds of AGENT turns until the command exits 0 in the project after a round, or until the completion judge finds the goal met. |
| `--max-rounds N` / `--max-hours H` | Limits of a long task (defaults `long_task.max_rounds` 12 and `long_task.max_minutes` 240). |
| `--attempts N` / `--attempt-isolation worktree\|sequential` | Run each AGENT message as N independent attempts (each in its own git worktree, or one after another undone from a copy) and keep the best; see `docs/config.md`, "Attempts". |
| `--resume <taskId>` | Continue a task of this project (another project's task is refused). Headless with `--prompt` / `--prompt-file`: the prompt is the task's next message, in the task's mode unless `--mode` says otherwise. Headless without a prompt: continue a stopped long task with its next round; it keeps its own request and end condition, `--max-rounds` / `--max-hours` raise its limits, and a task that ended on its round or time limit gets the same allowance again. TUI: opens the task. |
| `--continue` | Headless: send the prompt to the last session of this project instead of a new task (the TUI reopens the last session anyway). |
| `--fork <taskId>` | Copy the task's conversation (messages and subtasks, under new ids) into a new task "<name> (fork)" and continue there, headless with a prompt or in the TUI; the original is not touched, and its goal, long-task state and snapshots are not copied. `/fork` in the TUI does the same for the open session. |
| `--new` | TUI: start a new session instead of reopening the last one. `--resume`, `--continue`, `--fork` and `--new` exclude each other and `--multi-agent`. |
| `-v, --verbose` | Stream live LLM tokens to stderr (on top of always-on turn/tool progress) - tells producing-vs-hanging apart. |

Interactively (TUI and IDE) the same long-task mode is `/until <cmd>`, or `/goal <condition>` plus `/long on`; `/long rounds N`, `/long hours H`, `/long off`, `/until off`; attempts per session are `/attempts N|off|worktree|sequential|parallel N`, their defaults in Settings > Advanced > Attempts (IDE and TUI). Typed while a loop runs, they apply from its next round (`/long off` ends it after the current one); the limits are checked before each round, so a started round runs to its own turn limit and check. Each round rewrites `.refio/progress.md` in the project. A `--multi-agent` YAML takes run limits `on_failure` (`skip` by default, `stop`, `continue`), `max_minutes`, `max_cost`, `max_parallel`, and per agent `profile`, `max_iterations`, `max_minutes`; a dependent agent's task gets its dependencies' status, changed files and report.

### Safety rails (prefer these for self-tests)

- `--max-cost <usd>` - hard per-session ceiling; aborts the turn once reached (`0` disables). Sugar over `agent.max_cost_usd`.
- `--auto-approve "<regex>"` - headless approval gate: auto-approve only tool calls whose command matches the regex, **reject all others**, prefixes saved in the IDE/TUI included (e.g. `--auto-approve "^git status"`); the regex must match every command of the line from its program name on (a word in the arguments does not count); a matching line that runs `git` anywhere is still refused while the project's repository has hooks or settings that run a program, or when the line is not made of plain `git <subcommand>` commands alone (another command in it, a redirect, a second git command, a wrapper such as `env`, a global option such as `-c`/`-C`, a `cd` anywhere in the line). Without it, the project's ALLOW rules and approved prefixes still apply and every other call that needs approval is refused at once (nobody can answer the prompt), so the turn goes on instead of waiting out the approval timeout. `run.json` records per call how it got permission (`toolCallDetails[].approval`: `not_asked`, `approved_by_rule`, `approved`, `refused`, `pending`).
- `--no-egress` - block all cloud LLM/web traffic (NetworkPolicy gate); keeps a self-test fully local.
- An untrusted project (no saved answer counts as untrusted in headless and ACP) does not run its `.refio/config.yaml` hooks, `verify.command` or `mcp:`, nor the detected build check after AGENT turns; headless prints "project not trusted" on stderr and `run.json` has `projectTrust`. e2e runs that need post-turn verification pass `--trust` (both harnesses do).

### Observability (where to look after a run)

- **stderr** - always-on concise progress from `HeadlessTurnListener` (`cli/HeadlessTurnListener.kt`): `▶ turn started`, `→ tool args`, `✓/✗ tool`, `■ turn complete: success/iterations/tokens/cost`. stdout stays reserved for the `run.json` document.
- **`~/.refio/refio-cli.log`** - full DEBUG trace (`[HEADLESS] …`, `TurnLLMCaller`, `OllamaAdapter`, `ToolExecutor`, context budget). The post-mortem source of truth.
- **`run.json`** (`--output json --output-file`) - machine-readable metrics for comparing runs/models; `longTask` lists each round of a long task, `agents` each subagent (iterations, stop reason, files), and a multi-agent run carries each agent's status, files and conversation.

### Multi-scenario / multi-model harness

`tools/e2e/e2e-run.sh` (with a `.ps1` sibling) runs the e2e scenarios in `test_data/e2e/*.json` through the headless CLI into a throwaway project, then asserts on the produced `run.json`. HARD tiers (fail the run): run status SUCCESS, content needle in the edited file, build exit 0, no silent context overflow; SOFT (warn only): tool order, judge. `--self-test` exercises just the assertion engine (no LLM call); `--list` shows scenarios; `--all` or `<id>` selects what to run; `--model <provider/model>` compares models on the same task. Set `E2E_OUT_DIR=<dir>` to persist each run as `<id>__<model>__<run>.run.json` plus a `results.jsonl` verdict record (`{scenario, model, run, verdict, reasons[], failure_mode, status, costUsd, tokensOut}`) - the per-run input a pass-rate stabilization gate aggregates over N runs.

**Every e2e run uses a 64k context window.** Both harnesses default `--ollama-ctx` / `-OllamaCtx` to `65536`, and a cross-model comparison only means something when all models share one window. At the previous 32768 the longer scenarios overshot the window by 1-10%, Ollama truncated the prompt head in silence, and `num_predict` was clamped to its 512-token floor in 17 of 21 calls - the model was handed ~2 KB to write a file with, having lost the start of its own instructions. Since every scenario asserts `no_context_overflow`, that was a HARD fail attributed to the model rather than to the setup. Override the window only when the window itself is what you are measuring, and say so in the report.

### Gotchas

- **`--model X` applies to every model slot** (headless, `--multi-agent`, `--acp` and the TUI), not just the turn LLM: it folds into `ui.selected_model`, which `ModelSelectionService` reads first, so `advance_code_editing` / `multi_line_editor` generate file content with X too. An explicit `--config ui.selected_model=...` still wins over `--model`; the editing tools fall back to the **CODING slot** (`default_model.agent`) only when neither is set. In the TUI it lasts for the run only and is never saved; a model picked with Ctrl+O or `/model` replaces it for the rest of the run.
- Infergenic: start a test daemon yourself (`INFERGENIC_ROOT=<tmp> INFERGENIC_ADDR=127.0.0.1:<port> INFERGENIC_CONTEXT_TOKENS=65536 infergenicd`) and run with `--model infergenic/<model> --config providers.infergenic.infergenic_endpoint=http://127.0.0.1:<port>`; the 64k window is set in the daemon, not in Refio. Refio never starts the daemon.
- Requires the target Ollama endpoint reachable; an unloaded/oversized model manifests as `LLM timeout after <api_timeout>ms` (a result, not a code bug) - lower it with `--config` to fail fast.

## Source Layout

Each module has its own source tree:
- **`:core`** - `core/src/main/kotlin/pl/jclab/refio/{core,api}/`
- **`:intellij-plugin`** - `intellij-plugin/src/main/kotlin/pl/jclab/refio/{actions,services,startup,ui}/`
- **`:cli`** - `cli/src/main/kotlin/pl/jclab/refio/cli/`

### Core module (`core/src/main/kotlin/pl/jclab/refio/`)

- `core/llm/adapters/` - LLM provider implementations (Ollama, OpenAI, Anthropic, Gemini, OpenRouter, LM Studio, Custom OpenAI, Z.AI, Infergenic); model data per provider in `core/llm/models/`
- `core/tools/` - Tool implementations (read_file, grep_search, code_editing, run_terminal_command, delegate_to_strong_model, etc.)
- `core/services/` - ~50 services (AgentTurnLoop, ContextService, RagIndexingService, ConfigService, etc.)
- `core/services/turn/` - AgentTurnLoop sub-components (TurnExecutor (the iteration loop), TurnLLMCaller, TurnPromptBuilder, TurnToolExecutor, TurnResponseProcessor, TurnGuardrails, ToolCallParser, TurnFinalizer, ToolApprovalService, etc.)
- `core/services/context/` - Context building helpers (ContextBudget, ContextSection, WorkingMemoryService, ProjectInstructionsLoader, ToolResultCompression, ContextTokenEstimator)
- `core/context/providers/` - IntelliJ-dependent context providers (excluded from `:core` module)
- `core/context/providers/standalone/` - IDE-independent context providers (included in `:core`)
- `core/security/` - NetworkPolicy (no-egress gate for web tools, MCP HTTP and embeddings), UrlPolicy, ExecutionSandbox (OS backends in `sandbox/`), ChildEnvironment, ProjectTrustService, SecureLogger
- `core/tools/security/` - CommandRule + CommandRuleDefaults, FileLimits; `PathSandbox` lives in `core/tools/`
- `core/db/` - Exposed ORM tables + repositories + migration system
- `core/subagents/` - Subagent parser, router, profiles; definitions in `src/main/resources/subagents/*.md`
- `core/agents/` - Multi-agent orchestration (events, runner, cycle detection)
- `services/` - IntelliJ plugin services (SessionManager, CoreConnectionManager)
- `ui/` - IntelliJ Swing UI components
- `cli/` - TUI (TuiApp, TuiViewModel, TuiRenderer, TuiInputHandler)
- `api/` - Shared API models between CLI and plugin

## Testing

JUnit 5 + MockK. Tests mirror source structure under `src/test/kotlin/`. The `:intellij-plugin` module runs `detectSensitiveLogging` as part of `check` - fails the build if API keys appear in log statements.

## Configuration

- User config: `~/.refio/config.yaml`
- Project config: `<project>/.refio/config.yaml`
- RAG exclusions: `<project>/.aiignore`
- Project instructions: `AGENTS.md` (`CLAUDE.md` where a folder has none), `.refio/agent.md`, `.refio/rules/*.md`; rules with globs and `AGENTS.md` of subfolders apply only while the agent works on a matching file and sit after the cached prompt part; `@path` imports inside the project, up to 4 levels
- Project trust: `~/.refio/trusted-projects.json` (under `--refio-home` when given), one decision per canonical project path, tied to a fingerprint of the project's commands; IDE dialog, TUI question at start plus `/trust` and `/trust off`, headless and ACP use `--trust` / `--no-trust`
- Custom subagents: `~/.refio/agents/*.md` (user) or `.refio/agents/*.md` (project)
- Skills: `<name>/SKILL.md` under `.refio/skills/`, `.claude/skills/`, `.agents/skills/` (project) or `~/.refio/skills/` (user)
- Memory across sessions: `.refio/memory.md` (project) and `~/.refio/memory.md` (user), in every prompt; written by the `project_memory` tool
- Hooks: `hooks:` in either config file, 8 events (incl. `on_turn_end` with `stopReason`); exit code 2 from `before_tool` / `before_turn_end` blocks; `on_failure: block` makes a failing `before_turn_loop` / `before_tool` hook block (see `docs/config.md`)
- Session search: `/search <words>` (TUI) and the `session_search` tool search earlier sessions of the project through `chat_messages_fts` (migration V11)
- Database: `~/.refio/data/database.sqlite` (SQLite, shared across projects); each project's RAG index in `~/.refio/data/rag/<folder>-<hash>.sqlite`

## Important Patterns

- **Thin router pattern**: CoreApiRouter is a composition root (~360 LOC) that creates dependencies and exposes 14 domain routers. Callers use domain routers directly (e.g., `coreApiRouter.taskRouter.createTask()`). No facade methods - zero business logic in CoreApiRouter.
- **StateFlow reactivity**: SessionManager exposes 20 StateFlows; UI observes via `Flow.collect`.
- **Separate source trees**: Each module has its own `src/main/kotlin`. When adding new core files, ensure they don't depend on IntelliJ Platform APIs - the `:core` module has no IntelliJ dependency.
- **Security layers**: PathSandbox restricts file ops to project root; CommandRule (regex-based ALLOW/BLOCK/ASK, defaults in CommandRuleDefaults, user lists `tools.command_allow_rules` / `tools.command_ask_rules`, edited in Settings > Tools and TUI `/rules allow|ask|block`) governs terminal commands: BLOCK refuses, ASK asks even at ON, ALLOW skips the ASK prompt only for lines `CommandPrefixPolicy.runsWithoutAsking` accepts (`CommandRuleApproval`); FileLimits enforces size/extension restrictions; NetworkPolicy is the single egress gate consulted by `WebSearchTool`, `FetchWebpageTool`, `HttpRequestTool`, the MCP HTTP transport and the embedding providers, so `general.no_egress_enabled` blocks all outbound traffic, not just LLM providers. ToolPermissionsService provides 3-level (ON/ASK/OFF) per-mode access control. ToolApprovalService handles user approval flow with session trust rules; approved command prefixes (`CommandPrefixPolicy`, per project, checked in `ToolApprovalService` before the prompt) let matching terminal commands skip the ASK prompt, and user BLOCK rules extend `CommandRuleDefaults` (TUI `/rules`). `ExecutionSandbox` confines code the model writes (`run_code`) in an OS sandbox on macOS (`sandbox-exec`) and Linux (`bwrap`): writes only in the project and a private temp dir, protected `.refio/`, `.git/hooks`, `AGENTS.md`, no credential reads, network unless no-egress; `run_terminal_command` and background processes run on the host unless `execution_isolation.scope=all_commands` (then in the same sandbox, network per no-egress, home build caches read-only, `execution_isolation.excluded_commands` run on the host; over ACP such a command runs locally instead of in the IDE terminal); MCP servers always run on the host.

---

## Documentation

- [docs/onboarding.md](docs/onboarding.md) - Onboarding guide for new team members
- [docs/files.md](docs/files.md) - Per-package file reference (760 main Kotlin files with 1-2 sentence descriptions)
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) - Architecture reference for contributors and advanced users, opening with a digest of recent notable changes
- [docs/overview.md](docs/overview.md) - Technical architecture overview with the main flows hop by hop (~1760 lines); both architecture documents are kept current (user)
- [docs/stack.md](docs/stack.md) - This project's rules for Kotlin, Exposed/SQLite and tests: where new files go, errors, keys, test conventions; read before writing or testing code
- [docs/config.md](docs/config.md) - Configuration reference
- [docs/planning/prd.md](docs/planning/prd.md) - Product Requirements Document
- [docs/planning/prd-session.md](docs/planning/prd-session.md) - Session PRD
- [docs/planning/mvp.md](docs/planning/mvp.md) - MVP scope
- [docs/planning/tech-stack.md](docs/planning/tech-stack.md) - Tech stack decisions
- [docs/planning/ui-plan.md](docs/planning/ui-plan.md) - UI plan
- [docs/planning/tools-usage.md](docs/planning/tools-usage.md) - Tools usage guide

---

## Package & File Reference

See [docs/files.md](docs/files.md) for the full per-package file reference.

---

## Design Patterns Used

### Structural Patterns
- **Adapter** - LLM provider adapters (each implements `BaseLLMAdapter`); MCP tool wrapper (`MCPToolWrapper`); standalone context providers wrapping IDE-specific logic.
- **Facade** - `LLMClient` provides unified interface over 8+ adapters; `RagRepository` as facade over specialized repos; `SessionManager` as facade over lifecycle/state/execution services.
- **Registry** - `ToolRegistry` (ConcurrentHashMap), `ContextProviderRegistry`, `ModelRegistry`, `SubagentRegistry`, `LogSinkRegistry`, `ModelDefinitions`.
- **Composite** - `ProjectContextDTO` aggregates all context sections; `TuiState` merges 20+ StateFlows into one snapshot.

### Creational Patterns
- **Factory Method** - `ToolFactory` creates tools with DI; `TurnLoopConfig.Companion` factory methods for PLAN/AGENT presets; `BubbleComponentFactory` creates all UI elements; `MCPServerPresets` with build lambdas.
- **Builder** - `ContextReference` builder methods (file, folder, selection); request body construction in LLM adapters; GridBagConstraints incremental building.
- **Singleton** - `DatabaseFactory`, `MCPManager`, `GsonInstance`, `FileLockManager`, `LogSinkRegistry`.

### Behavioral Patterns
- **Strategy** - `ChunkingStrategy` (Semantic vs Default); `CommandRule` actions (ALLOW / BLOCK / ASK); `EmbeddingProvider` (OpenAI vs Ollama); `TaskVerifier` (Noop vs LLM); `SubagentToolFilter` (whitelist vs blacklist).
- **Observer** - `WorkflowEventListener` callbacks for UI; `AgentEventBus` SharedFlow subscriptions; StateFlow-based reactivity throughout (SessionManager 20 flows, TuiViewModel 20 flows).
- **State Machine** - `AgentTurnLoop` iteration states; `EmbeddingCircuitBreaker` (CLOSED/OPEN/HALF_OPEN); `SubagentInvocation` lifecycle (RUNNING→SUCCESS/FAILED/CANCELLED).
- **Template Method** - `BaseLLMAdapter` with `executeStandard`/`executeStreaming`; `ExtensionLanguageAnalyzer` with parsing utilities; `BaseBubbleRenderer` for bubble composition.
- **Chain of Responsibility** - `JsonExtractor` tries multiple extraction strategies sequentially; `HierarchicalConfigLoader` merges config from multiple sources in priority order.
- **Command** - `TuiAction` sealed class variants mapped from keybindings; `SlashCommand` definitions with prompt templates.
- **Mediator** - `MessageTurnRunner` routes a message to ChatService (CHAT) or the long-task router / AgentTurnLoop (PLAN/AGENT) for all four front ends; `SessionManager` mediates between UI and core services.

### Resilience Patterns
- **Circuit Breaker** - `EmbeddingCircuitBreaker` with CLOSED/OPEN/HALF_OPEN states and configurable cooldown.
- **Retry with Exponential Backoff** - `LLMRetryHandler` for API calls (1s→2s→4s); `OllamaAdapter` for model loading delays.
- **Rate Limiting** - `OllamaRequestGate` (semaphore-based, 1 concurrent per endpoint); `GenericOpenAIAdapter` (mutex-based cooldown for Z.AI); `ProviderRequestGate` (per-provider concurrency cap, `providers.max_concurrent`, Ollama excluded).
- **Snapshot/Memento** - `SnapshotService` for file versioning and rollback with compression and SHA-256.

### Concurrency Patterns
- **Parallel Execution** - `TurnToolExecutor` batches READ_ONLY tool calls (fan-out capped by `maxParallelReadTools`); `MultiAgentRunner` with `supervisorScope`; `ModelRegistry` parallel provider fetching.
- **Single-Flight** - `ModelRegistry` mutex prevents concurrent duplicate API calls.
- **File Locking** - `FileLockManager` with per-path `Mutex` for atomic file operations.
- **Flow-based Reactivity** - StateFlow/SharedFlow throughout: SessionStateManager, TuiViewModel, AgentEventBus, RagProgressService.

### Security Patterns
- **Sandbox** - `PathSandbox` restricts all file ops to project root with symlink detection.
- **Whitelist/Denylist** - `CommandRule` (regex-based ALLOW/BLOCK/ASK; destructive commands incl. Windows/PowerShell deletes are BLOCK), `SupportedModels` (tested models only).
- **Secret Redaction** - `SecureLogger` regex-based redaction in all logs; `detectSensitiveLogging` Gradle task.
- **Defense-in-Depth** - `PathSandbox` (path normalization + symlink parent chain + real path resolution); tool permissions (mode-based + per-tool + security override).

### Data Access Patterns
- **Repository** - 15+ repository classes with query builders; scope-based filtering; batch optimization.
- **Event Sourcing** - `AgentEventSqlRepository` with Gson serialization and event replay.
- **Cache-Aside** - `PromptCache` (5-min Caffeine TTL); `ModelRegistry` (5-min cache); `SubagentRegistry` (60s TTL); `ProjectAnalyzerService` (10-min TTL); `EmbeddingsService` (30-min SHA-256 cache).
- **Hierarchical Lookup** - `ConfigRepository` precedence (TASK > PROJECT > APP); `SubagentRegistry` scope override (Project > User > Built-in).

### UI Patterns (Swing)
- **Multi-Layout Composition** - Outer: `GridBagLayout` (responsive width); Vertical: `BoxLayout.Y_AXIS` (stacking); Horizontal: `FlowLayout` (controls/headers); Content: `BorderLayout` (markdown/code panels).
- **MVVM (TUI)** - `TuiViewModel` (20 StateFlows → merged `TuiState`), `TuiRenderer` (compositor), `TuiInputHandler` (input dispatch).
- **Message Bubble Router** - `ChatMessageBubbleRouter` dispatches to role-specific renderers; each renderer composes via `BaseBubbleRenderer` and `BubbleComponentFactory`.

## Traps

- A message is run by `MessageTurnRunner` for all four front ends; a front end only shows it. Slash commands (`/until`, `/goal`, ...) do not reach ACP: the text goes to the model as a prompt, so ACP runs rounds only on a task whose end condition was set elsewhere.
- `<project>/.refio/config.yaml` passes through `ProjectConfigGate` in both of its readers (`HierarchicalConfigLoader.loadMergedConfig`, `ConfigDefaultsInitializer.materializeProjectConfig`): provider addresses, API keys, `tools.env_passthrough`, `general.no_egress_enabled: false` and `advanced.read_only_mode: false` are always dropped, hooks, `verify.command` and `mcp:` unless the project is trusted. A new key that decides where data or keys go, runs a command or switches a protection off must be added to the gate's lists (and `PROJECT_FILTER_VERSION` raised). Trust comes from the provider attached to the loader (`ProjectTrustService.attach`) before a project router is created; a new place that builds a project router must attach it, or it runs as untrusted.
- Processes the model starts get their environment through `ChildEnvironment` (secret-named variables removed); a new tool that starts processes must use it too. `CodeIntelligenceTool` does not yet.
- A tool that writes files calls `PathSandbox.requireWritable` before the write (`FileTool.withLockedFile` does it), or it can plant a program in `.git/config`. Parameters Refio adds to a call are listed in `ToolInternalParams.ALL`; a new one must be there, or the model can set it itself.
- An approval prompt shows the call through `ApprovalText`; do not shorten or clean that text elsewhere, or the user approves something they did not see.
- `general.execution_isolation`, `execution_isolation.extra_writable_roots`, `execution_isolation.scope` and `execution_isolation.excluded_commands` have no YAML accessor (Settings or `--config`); the sandbox backend is probed once per process (`ExecutionSandboxes.detect()`), so a newly installed bwrap needs a restart.
- `apiVersion` / `languageVersion` are pinned to 1.9 while the compiler is 2.3.20: a language feature newer than 1.9 compiles nowhere in the project.
