# Onboarding: Refio

> **Last Updated:** 2026-12-31
> **Build version:** `refioVersion` in [gradle.properties](../gradle.properties)
> **Status:** Active Development

This guide helps new contributors get up and running. For technical reference, see [overview.md](overview.md) and [ARCHITECTURE.md](ARCHITECTURE.md).

---

## Welcome

**Refio** is a local-first AI coding assistant for IntelliJ IDEA and the terminal (CLI/TUI). Written in Kotlin, built on a modular Gradle architecture, supporting 9 LLM providers (including local models via Ollama/LM Studio), 37 built-in tools, 21 built-in subagents, and a full RAG system. Refio is MIT-licensed, with no telemetry and no vendor lock-in.

**Core philosophy:** Minimize LLM context through selective context injection (RAG + code analysis), reducing API cost and staying compatible with the smaller context windows of local models.

---

## Project Structure

Refio is a Kotlin/JVM project with three Gradle modules, each with its own source tree:

```
refio/
+-- core/                    # IDE-independent core (538 Kotlin files main)
|   +-- src/main/kotlin/pl/jclab/refio/core/
+-- cli/                     # Standalone CLI/TUI (88 Kotlin files main)
|   +-- src/main/kotlin/pl/jclab/refio/cli/
+-- intellij-plugin/         # IntelliJ IDEA plugin (141 Kotlin files main)
|   +-- src/main/kotlin/pl/jclab/refio/
+-- tools/e2e/               # Headless e2e harness (scenarios in test_data/e2e/)
+-- tools/install/           # install.sh / install.ps1 for the standalone CLI archive
+-- docs/                    # Documentation
+-- .github/                 # CI/CD workflows (test, nightly, release)
```

**Total:** 767 main Kotlin files and 478 test source files across the three modules.

### Architectural Layers

```
UI (IntelliJ Swing / TUI Mordant+JLine3)
  -> Service Layer (SessionManager, MessageDispatcher)
    -> Domain Routers (14 routers: Task, Chat, Agent, Subtask, Config, Prompts, Tool, RAG, ApiLogs, MultiAgent, ProjectContext, Subagent, Snapshot, LongTask)
    -> CoreApiRouter (composition root - creates dependencies, exposes routers, zero business logic)
      -> MessageTurnRunner (ChatService for CHAT | LongTaskRouter for PLAN/AGENT)
        -> LLMClient (9 adapters) + ToolRegistry (37 built-in tools) + ContextService (14 providers)
          -> Infrastructure (SQLite via Exposed ORM, Ktor HTTP, Caffeine cache)
```

---

## Main Modules

### `:core` - Core (IDE-independent)

- **Role:** All business logic, LLM clients, tools, RAG, agents, database. No IntelliJ SDK dependency.
- **Kotlin:** 2.3.20 compiler (apiVersion/languageVersion pinned to 1.9), JDK 17

| Package | Description |
|---------|-------------|
| `api/routers/` | Domain routers (Task, Chat, Agent, Config, RAG, Tool, Snapshot, LongTask, etc.; the Subagent router lives in `subagents/`) |
| `llm/adapters/` | LLM adapters: Ollama, OpenAI, Anthropic, Gemini, OpenRouter, LM Studio, Infergenic, Custom OpenAI, Z.AI |
| `tools/implementations/` | Tools: read_file, grep_search, code_editing, multi_edit, check_code, http_request, run_code, invoke_subagent, rag_search, session_search, tasks, memory, project_memory, skill, batch, send_message, etc. |
| `tools/security/` | CommandRule (regex ALLOW/BLOCK/ASK), CommandRuleDefaults, FileLimits, ShellCommandAnalyzer; `PathSandbox` lives in `tools/`, `NetworkPolicy` / `UrlPolicy` / `SecureLogger` in `security/` |
| `services/` | AgentTurnLoop, ContextService, RagIndexingService, ConfigService, ToolPermissionsService, etc. |
| `services/turn/` | AgentTurnLoop sub-components: TurnLLMCaller, TurnPromptBuilder, TurnToolExecutor, ToolApprovalService, guardians, ToolCallExtractor, etc. |
| `services/context/` | ContextBudget, WorkingMemoryService, ProjectInstructionsLoader, ToolResultCompression, **DiffCompressor** (content-aware diff body elision) |
| `subagents/` | Parser, router, profiles, tool filtering; definitions in `resources/subagents/*.md` (21 agents) |
| `agents/` | Multi-agent orchestration (EventBus, Runner, cycle detection) |
| `db/` | SQLite via Exposed ORM: tables, repositories, migrations |
| `config/` | ConfigKeys (120+ keys), ConfigYaml, HierarchicalConfigLoader, RunConfigOverrides (`--config` overrides), RefioHome |

- **Resources:** 14 system prompts (`resources/prompts/`), 21 subagent definitions (`resources/subagents/`)
- **Tests:** 372 test files (JUnit 5, MockK, Turbine)

### `:cli` - Terminal, headless and ACP

- **Role:** The CLI starts the interactive TUI by default. It also handles scripted turns, ACP sessions, background jobs and evaluation reports. See [entry points](ARCHITECTURE.md#entry-points).
- **Kotlin:** 2.3.20 compiler (apiVersion/languageVersion pinned to 1.9), JDK 17
- **Dependencies:** Clikt 5.0.2 (CLI args), Mordant 3.0.1 (ANSI rendering), JLine 3.26.3 (raw input)

| Component | Description |
|-----------|-------------|
| `TuiApp.kt` | Entry point - `launchTuiApp()` |
| `TuiViewModel` | Coordinator (~2090 LOC, MVVM), delegates to 5 sub-ViewModels (Chat, Session, Observability, Changes, Rewind) |
| `TuiRenderer` | Full-screen compositor, split-pane layout, ANSI cursor positioning |
| `TuiRenderBuffer` | ANSI-aware line buffer, merge side-by-side |
| `TuiInputHandler` | Dual-mode input: raw TTY (F-keys, Ctrl+combo) / line mode (IDE terminal) |
| `TuiSettingsScreen` | 11 settings sub-tabs (General, Providers, Models, Prompts, Context / RAG, MCP, Docs, Tools, Subagents, Advanced, Theme) |
| `main.kt` | Clikt entry point (`RefioCommand`): TUI by default, headless with `--headless`, ACP agent with `--acp`, e2e pass-rate gate with `--gate` |
| `jobs/` | Queue and worker for AGENT requests, isolated Git worktrees, patch verification and review |
| `acp/` | Agent Client Protocol (v1) agent over stdin/stdout for JetBrains AI Assistant and Zed |
| `HeadlessTurnListener` | Concise headless progress on stderr; full trace in `~/.refio/refio-cli.log` |

- **Layout:** F1 Help, F2 Steps, F3 Context, F4 Changes, F5 Logs, F6 Debug, F7 API, F8 Files, F9 Settings, F10 RAG; split-pane (55%/45%), responsive
- **Tests:** 82 test files

### `:intellij-plugin` - IntelliJ IDEA Plugin

- **Role:** Native plugin with Swing UI, settings panels, IDE integration (terminals, editor, clipboard, problems).
- **Kotlin:** 2.3.20 compiler (api/lang pinned to 1.9), compiled against JDK 21, IntelliJ Platform Gradle Plugin 2.14.0
- **Target:** IntelliJ 2026.1 (IC), builds 242-263.*

| Component | Files | Description |
|-----------|-------|-------------|
| `ui/` | 95 | Swing components: chat bubbles, autocomplete, toolbar, settings panels |
| `services/` | 16 | SessionManager (6 components), CoreConnectionManager, RAG, notification |
| `actions/` | 14 | IDE actions (including Tools > Register Refio in AI Assistant) |
| `core/context/providers/` | 12 | IDE-dependent context providers (@current, @open_files, @terminal, @problems) |

- **Tests:** 24 files (limited due to IntelliJ Platform API dependency)

---

## System Overview

For the full technical reference (execution modes, tools, providers, security, subagents, context, RAG, MCP, database schema) see:

- **[overview.md](overview.md)** - comprehensive technical reference
- **[ARCHITECTURE.md](ARCHITECTURE.md)** - architecture diagrams, component details, design decisions
- **[config.md](config.md)** - full configuration reference

Quick summary of what the engine supports:

| Area | Count |
|------|-------|
| Execution modes | 3 (Chat, Plan, Agent). Subagents use a nested profile. |
| Tools | Up to 37 (PLAN: read-only subset, AGENT: full set) |
| LLM providers | 9 (Ollama, LM Studio, Infergenic, OpenAI, Anthropic, Gemini, OpenRouter, Custom OpenAI, Z.AI) |
| Context providers | 14 (@file, @codebase, @grep, @diff, @url, …) |
| Built-in subagents | 21 |
| MCP presets | 17 |
| Security layers | 7 |

---

## Key Contributors

| Contributor | Role |
|-------------|------|
| **Jaroslaw Czub** (jarek / jaroslaw.czub) | Primary author and maintainer, 100% of commits |

---

## Development Context

For a first change, trace a request from the [interface](ARCHITECTURE.md#entry-points) to `MessageTurnRunner`. For IntelliJ review, follow `ReviewSession` and the editor actions. For terminal jobs, follow `JobCommand` into `JobWorker`. For Infergenic streaming, start at `InfergenicAdapter` and `ResponsesProtocol`.

### Recent Areas (v0.0.2.2 - Unreleased, 2026-11/12)

1. **Long tasks and attempts** - one message runs in rounds until a command passes (`/until`, `--until`) or a goal is met (`/goal`, `--goal`), with `.refio/progress.md` and `--resume`; `attempts.count` / `--attempts` / `/attempts` runs a message as several attempts (git worktrees or one after another) and keeps the best. Code in `LongTaskRouter`, `core/services/longtask/` and `core/services/attempts/`.
2. **Sessions** - `--resume`, `--continue`, `--fork` (and `/fork`), `--new`; `/undo`, `/rewind` and `/changes` (F4) take files and conversation back to an earlier turn.
3. **Refio in other IDEs** - `refio --acp` is an Agent Client Protocol agent for JetBrains AI Assistant and Zed (`cli/acp/`).
4. **Extensibility** - skills (`<name>/SKILL.md`, `skill` tool, `/<skill-name>`), hooks that can block (7 events), memory across sessions (`.refio/memory.md`, `project_memory` tool), images in prompts.
5. **Code checking** - `check_code` tool: tree-sitter syntax check, HTML pages run in a headless browser, and the project's compiler or build in AGENT mode.
6. **Shell and storage** - `!<command>` / `!!<command>` run a shell command from the prompt; each project's RAG index lives in its own file `~/.refio/data/rag/<folder>-<hash>.sqlite`; `logs.retention_days` prunes old logs.

### Active Areas (as of v0.0.1.12, 2026-06-28)

1. **Native function calling** - provider-native tool API for Ollama, OpenAI, Anthropic, Gemini, plus all OpenAI-compatible providers (OpenRouter, Z.AI, Generic OpenAI, LM Studio) via `OpenAICompatibleHelpers.buildOpenAIToolsArray` / `parseOpenAIToolCalls`. JSON-in-text fallback for the rest. Controlled by `tools.native_tools: auto|always|never`. **Persistent fallback list** in `models.native_tools_fallbacks` survives process restart.
2. **Centralized stats tracking** - `LLMClient` is now the single writer of `task.tokens_in/out/cost_usd` and (when `subtaskId` is provided) `subtask.tokens_in/out/cost_usd`. Per-call-site bookkeeping (~20 sites) was removed; new `complete()` callers just pass `taskId` / `subtaskId` and metrics increment automatically. `SessionStatsCalculator` reads the `task` row directly; `api_logs` is no longer a stats source.
3. **Tool-result compression** - `DiffCompressor` elides bodies of large diffs in tool results (small / pure-create / mixed paths). The wrap-up agent turn no longer pays for the file the agent just generated. Subtask id is plumbed through so the recovery hint embeds the literal id.
4. **Multi-agent infrastructure** - `AgentEventBus`, `MultiAgentRunner`, parallel orchestration wired; peer-to-peer A2A messaging now goes through per-agent inboxes (`AgentInboxRegistry` + `AgentMessageInbox`): `send_message` enqueues, `answer_message` replies, the next turn's prompt builder injects pending inbound messages. Integration-tested but still maturing.
5. **Ongoing refactor** - CoreApiRouter and ConfigService being slimmed down; session layer migration to `:core` in progress.
6. **CommandRule security system** - regex-based ALLOW/BLOCK/ASK is the only terminal-command policy engine; the legacy `CommandWhitelist` / `CommandDenylist` classes have been removed.
7. **Reference model for testing:** `ollama/qwen3.5:9b`
8. **Turn-loop reliability (v0.0.1.11)** - `INCOMPLETE` task status for turns that stop without delivering, read-spree consolidation nudge, no-op-write streak abort, `ConsecutiveTextRepetitionTracker`, and loop detectors that exempt ASCII diagrams/separators.
9. **Chat UI render pipeline (IntelliJ)** - the message `StateFlow` is collected directly by `ChatView` on `Dispatchers.IO` and throttled with a trailing `delay`, replacing a lossy `MutableSharedFlow` + `sample` hop; tool bubbles are live from the moment their call starts and are deduplicated against their persisted twin by `toolCallId`; the scroll chain (not just `messagesPanel`) is revalidated. Fixed "bubbles only render after a resize" and the frozen `advance_code_editing` char counter. See [ARCHITECTURE.md](ARCHITECTURE.md#chat-render-pipeline-intellij).
10. **MCP & model resolution (v0.0.1.11)** - global-server tools exposed to the agent as `mcp_<server>_*`; `ModelWindow` as the single context-window resolver; RAG duplicate/overlapping-chunk dedup and batched index writes.

### Key Architectural Patterns

- **Thin Router Pattern** - CoreApiRouter is a composition root, zero business logic; all logic lives in domain services
- **MVVM** - TUI with TuiViewModel (20 StateFlows → merged TuiState)
- **Strategy** - ChunkingStrategy, EmbeddingProvider, CommandRule validation modes
- **Circuit Breaker** - EmbeddingCircuitBreaker (CLOSED/OPEN/HALF_OPEN)
- **Parallel Execution** - READ_ONLY tools run concurrently (~2-3x faster)
- **Hierarchical Config** - precedence: run-scope `--config` overrides > task scope > project scope (`.refio/config.yaml`) > app scope (Settings UI + `~/.refio/config.yaml`) > built-in defaults; see [config.md](config.md)

---

## High-Complexity Areas

Files that are large, structurally central, or require special care:

| Area | File | Notes |
|------|------|-------|
| **AgentTurnLoop** | `core/services/AgentTurnLoop.kt` (~490 LOC) + `core/services/turn/TurnExecutor.kt` (~680 LOC) and the other ~47 files in `core/services/turn/` | Main execution loop: `AgentTurnLoop` is the entry point, `TurnExecutor` runs the loop and `TurnIterationRunner` (~1500 LOC) one iteration (compaction, retry, parallel tools, working memory, guardians, native vs JSON tool path); `TurnToolExecutor` (~2130 LOC) runs the tool calls |
| **CoreApiRouter** | `core/api/CoreApiRouter.kt` (~360 LOC) | Composition root - creates ~35 services, must remain thin (zero logic) |
| **ContextService** | `core/services/ContextService.kt` | Delegates to 6 sub-services, token budgeting, pruning |
| **TuiViewModel** | `cli/tui/state/TuiViewModel.kt` (~2090 LOC) | Coordinator of the TUI state, 5 sub-ViewModels |
| **TuiRenderer** | `cli/tui/rendering/TuiRenderer.kt` | ANSI rendering, split-pane, cursor management, flicker-free |
| **ChatView** | `intellij-plugin/ui/components/chat/ChatView.kt` | Swing bubble rendering + the message render pipeline (StateFlow collection, throttling, panel cache, streaming counter patching). Subtle failure modes: a dropped emission or a stalled collector shows up as "the UI only updates when I resize" |

---

## Pitfalls for New Developers

1. **`:core` cannot depend on IntelliJ SDK** - all core code must work without the IDE. IDE-dependent context providers live in `intellij-plugin/core/context/providers/`.
2. **Kotlin compiler vs source level** - all three modules use the Kotlin 2.3.20 compiler with `apiVersion`/`languageVersion` pinned to 1.9 for source compatibility. `:core` / `:cli` target JDK 17; `:intellij-plugin` is compiled against JDK 21 (IntelliJ 2026.1). Keep the 1.9 source level in mind when using newer stdlib APIs.
3. **Thin Router Pattern** - never add business logic to CoreApiRouter or domain routers. Routers = delegation only.
4. **Terminal command policy is `CommandRule`** - regex-based ALLOW/BLOCK/ASK. The legacy `CommandWhitelist` / `CommandDenylist` classes have been removed; do not reintroduce them.
5. **ToolPermissions are 3-level** - ON/ASK/OFF, not a boolean. `run_terminal_command` is ASK in AGENT by default, not ON.
6. **Database location** - moved from `refio_poc.db` (project root) to `~/.refio/data/database.sqlite` (shared across projects).
7. **Native tools path vs JSON path** - the turn loop (`TurnExecutor`) takes the native path when `LLMResponse.nativeToolCalls != null`, skipping `ToolCallParser` entirely. Adapters return an empty list (not null) when native tools were sent but the model made no call, so "no call" checks must use `isNullOrEmpty()`. Both paths must stay consistent.
8. **`LLMClient` writes metrics, callers don't** - every successful `LLMClient.complete(...)` increments `task.tokens_in/out/cost_usd` (and `subtask.*` when `subtaskId` is non-null). New call-sites must NOT call `taskRepository.incrementMetrics(...)` themselves - that path was removed precisely because manual bookkeeping was the source of double-count and stale-stats bugs. Pass `taskId` / `subtaskId` and let the client handle it.
9. **EDT must not read SQLite** - `SessionManager.maxContextWindow` is a `StateFlow` cached off-EDT specifically because `lifecycleService.getMaxContextWindow()` hits the DB. Settings panels, Status bar, Context panel: read `.value`. After mutating `MAX_CONTEXT_SIZE`, call `refreshMaxContextWindow()` to push a new value through the flow.
10. **Never bundle `kotlinx-coroutines` with the plugin** - the IntelliJ Platform provides it, and a second copy on the runtime classpath causes a `ServiceLoader` clash that silently stalls `StateFlow` collectors (chat stops updating until you resize the panel). `intellij-plugin/build.gradle.kts` excludes it from every `*untimeClasspath`; do not remove that block, and do not widen it to all configurations (that breaks the Kotlin compiler classpath). `:cli` is unaffected and keeps its own copy.
11. **The chat render path must not be "optimized" into a debounce** - `ChatView` collects the message `StateFlow` directly and throttles with a trailing `delay` (`uiUpdateThrottleMs`). A `debounce` waits for the upstream to fall quiet, which never happens while a tool streams, so the live char counter freezes for the whole generation. Re-emitting into a `MutableSharedFlow(extraBufferCapacity = 1)` is also wrong: `tryEmit` silently drops values when the slot is full.
12. **Swing validate roots** - a `JViewport` is a validate root, so `messagesPanel.revalidate()` never reaches the enclosing `JBScrollPane`. Use `revalidateMessagesArea()` when the bubble list changes structurally, otherwise the new content stays clipped until an unrelated resize.
13. **A tool bubble must be live from creation** - `CoreMessageToolCallListener.onCreateTempMessage` sets `isStreaming` / `isToolStreaming` immediately, and `MessageDispatcher.reconcileMessages` treats an `EXECUTING` tool call as live. If a running bubble is ever absent from the list, later deltas map over a missing id, the list comes back equal and the `StateFlow` stops emitting entirely. Regression tests: `CoreMessageToolCallListenerTest`, `MessageDispatcherReconcileTest`.
14. **`updateSession(persistSettings = false)` for token-only refreshes** - the default `persistSettings = true` triggers `saveCurrentSessionState()` which emits ~5 `ConfigRepository` writes. Use `false` from auto-name, post-turn token refresh, and any path that only changes denormalized stats - not from settings save.

---

## Questions for Maintainers

1. Which LLM models besides `qwen3.5:9b` are regularly tested? Is there a model compatibility matrix?
2. What is the plan for hardening A2A messaging (per-agent inboxes are wired and integration-tested, but production-grade orchestration coverage is still incomplete)?
4. What are the testing priorities - increasing plugin coverage (currently 24 files) or expanding core tests?
5. Is support for other IDEs planned beyond IntelliJ IDEA? (Partly answered: `refio --acp` runs Refio as an ACP agent in JetBrains AI Assistant and Zed.)

---

## Next Steps

1. **Set up your environment** - JDK 21, Ollama, pull models (see below).
2. **Run the sandbox IDE** - `./gradlew :intellij-plugin:runIde` - explore the plugin in a sandbox IntelliJ.
3. **Run the CLI** - `./gradlew :cli:installDist && ./cli/build/install/cli/bin/cli --project .`
4. **Read [overview.md](overview.md)** - full technical reference with all data flows.
5. **Run tests** - `./gradlew test` - make sure everything passes before making changes.

---

## Developer Environment Setup

### Requirements

| Component | Version | Notes |
|-----------|---------|-------|
| **JDK** | 17 (core, CLI), 21 (plugin) | Auto-provisioned by Gradle (Foojay resolver) |
| **IntelliJ IDEA** | 2024.2+ | For plugin development |
| **Ollama** | Latest | For local models and embeddings |
| **Git** | Latest | Version control |

### Installation and Running

```bash
# 1. Clone the repository
git clone https://github.com/shadoq/refio.git && cd refio

# 2. Install Ollama (https://ollama.com/)
ollama pull nomic-embed-text    # Optional local embeddings
ollama pull qwen3.5:9b          # Reference coding model

# 3. Run sandbox IDE (plugin development)
./gradlew :intellij-plugin:runIde

# 4. Build plugin ZIP
./gradlew :intellij-plugin:buildPlugin
# Output: intellij-plugin/build/distributions/refio-*.zip

# 5. Build CLI
./gradlew :cli:installDist
# Output: cli/build/install/cli/bin/cli

# 6. Run CLI
./cli/build/install/cli/bin/cli --project /path/to/project

# Optional: self-contained CLI archive with its own Java runtime (Gradle on JDK 21+)
./gradlew :cli:refioArchive
# Output: cli/build/refio-dist/refio-<ver>-<os>-<arch>.tar.gz|.zip + .sha256

# 7. Run tests
./gradlew test                  # All modules
./gradlew :core:test            # Core only
./gradlew :core:test --tests "pl.jclab.refio.core.tools.ReadFileToolTest"

# 8. Code quality
./gradlew :intellij-plugin:check  # Includes detectSensitiveLogging
./gradlew :core:jacocoTestCoverageVerification  # Coverage gate (50% minimum instructions)
```

### Headless CLI and e2e harness

The CLI can run one turn without the TUI, through the same `AgentTurnLoop` as the plugin. Point `--project` at a throwaway directory: the agent writes files there.

```bash
./cli/build/install/cli/bin/cli -p /tmp/sandbox --headless --mode AGENT \
  --model ollama/qwen3.5:9b --prompt-file task.md \
  --output json --output-file run.json --max-cost 0.50 --no-egress
```

- `--prompt` / `--prompt-file` / `--multi-agent <yaml>` - one of them is required in headless mode
- `--output json` + `--output-file` - write `run.json` (status, tokens, cost, tool calls); `--debug-level minimal|standard|full|judge` sets its detail
- `--config key=value` (repeatable) / `--config-file` - run-scope config overrides (also work in the TUI); `--print-config` prints the resolved config and exits without an LLM call
- `--max-cost <usd>` - hard per-session cost ceiling; `--auto-approve "<regex>"` - approve only matching tool calls, reject the rest; `--no-egress` - restrict provider and web requests (see [process limits](../PRIVACY.md#no-egress-mode))
- `--refio-home <dir>` - separate database and user config instead of `~/.refio`; `--mcp-server <json>`, `--mcp-probe`, `--context-ref @file:...` for MCP and context in one run
- `-v` streams live LLM tokens to stderr; progress always goes to stderr and the full trace to `~/.refio/refio-cli.log`; exit code is 0 only for status `SUCCESS`

`tools/e2e/e2e-run.sh` (and `e2e-run.ps1`) runs the scenarios from `test_data/e2e/*.json` through the headless CLI and asserts on the result (run status, expected content in the edited file, build exit code, no silent context overflow). Use `--list` to see scenarios, `--self-test` to check the assertion engine without an LLM call, `--model` to compare models, and `E2E_OUT_DIR=<dir>` to keep each `run.json` plus a `results.jsonl` verdict record. Runs use a 64k Ollama context window by default (`--ollama-ctx`). `cli --gate <out-dir>` turns such a directory into a pass-rate verdict (exit 0 green / 1 red).

### Minimal Config

```yaml
# ~/.refio/config.yaml
providers:
  ollama:
    endpoint: "http://localhost:11434"

models:
  defaults:
    chat: "ollama/qwen3.5:9b"
    coding: "ollama/qwen3.5:9b"
    embedding: "ollama/nomic-embed-text"
```

### Local overrides

Set provider addresses and credentials in user settings. For a temporary Ollama endpoint, use `--config providers.ollama.ollama_endpoint=http://127.0.0.1:11434`. To inspect the merged settings without calling a model, add `--print-config`. Set `REFIO_BROWSER` to the browser executable if `check_code` cannot find Chrome, Edge or Chromium. See the [configuration reference](config.md) for all settings.

---

## Documentation Map

| Document | Purpose |
|----------|---------|
| [README.md](../README.md) | Product overview, quick start, honest status |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Architecture diagrams, component details, design decisions |
| [overview.md](overview.md) | Full technical reference - tools, providers, security, flows |
| [config.md](config.md) | Complete configuration reference |
| [files.md](files.md) | Per-package file map (767 main Kotlin files) |
| [CHANGELOG.md](../CHANGELOG.md) | Version history |
| [PRIVACY.md](../PRIVACY.md) | Privacy policy, no-egress mode |
| [QUICKSTART.md](../QUICKSTART.md) | User quick start guide |
| [CLAUDE.md](../CLAUDE.md) | Instructions for Claude Code AI assistant |
| [planning/prd.md](planning/prd.md) | Product Requirements Document |
| [planning/mvp.md](planning/mvp.md) | MVP scope |
