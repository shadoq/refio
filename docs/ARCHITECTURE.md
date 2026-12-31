# Architecture Reference

## Entry points

The native IntelliJ plugin embeds `:core`. The `:cli` module provides three more ways to send a message. All four call `MessageTurnRunner` in their own process. See the [call sequence](overview.md#14-key-data-flows) and [source map](files.md).

| Entry point | Input and output | Where to follow a request |
|---|---|---|
| IntelliJ tool window | Editor context, chat, approval dialogs and edit review | `SessionManager`, `MessageDispatcher` and the Swing views |
| Interactive terminal | Keyboard input, slash commands, panels and approvals | `TuiInputHandler`, `TuiViewModel` and `TuiRenderer` |
| Headless CLI | Prompt or prompt file, stderr progress and optional JSON report | `main.kt` and `HeadlessTurnListener` |
| Agent Client Protocol (ACP v1) | Client session requests and updates over stdin/stdout | `cli/acp/` and `StandaloneAcpBackend` |

```text
MessageTurnRunner
  CHAT        -> ChatRouter -> ChatService
  PLAN/AGENT  -> LongTaskRouter.runTurnOrLoop()
    single    -> AgentRouter -> AgentTurnLoop -> TurnExecutor
    long task -> LongTaskRunner -> repeated AGENT turns
```

The IntelliJ plugin can register the CLI in JetBrains AI Assistant. That client starts a separate `--acp` process. The client supplies the project path and controls approvals. ACP supports session replay, images and client terminals. Slash commands are interpreted by the interactive interfaces, so ACP clients send them as ordinary prompt text.

## Local turn evidence and timing

`LocalExecution` tracks a turn's edit revision, bounded read fingerprints and check status. A later write invalidates the previous check. Recovery can include these facts without asking a model to summarize them. `WorkingMemoryService` also extracts test counts and check results from tool output.

`TurnToolExecutor` measures elapsed time using a monotonic clock. For a slow call, search the log for `[TOOL_PROFILE]`. Compare queue and dispatch delays with execution, resumption and database writes. Values are milliseconds since the previous recorded phase. An interrupted call can charge unfinished work to the next recorded phase.

## IDE review and queued jobs

The IDE subscribes to file changes by active task, only while `general.review_changes` is on (off by default). The review panel sits in the transcript under the last answer and appears when the turn ends. Both editing paths converge after tool execution. Review requires matching before and after hashes and the exact snapshot linked to the subtask. The editor checks disk and document contents before changing a range in a write command. Rejecting invalidates the previous check result. The activity view records at most 64 tool operations per active top-level turn. The pause request takes effect between iterations.

The optional Java debugger action reads the current suspended frame on the debugger manager thread. It shows a local comparison of numeric and boolean variables. The plugin does not send these observations to a provider. Fix and Explain actions insert an editable draft in the current prompt.

Background jobs run in a separate CLI worker. The queue lives in the Refio home under `jobs/v1/<project hash>`. A worker checks out a detached Git worktree for the queued commit and runs the shared message runner with a restricted registry. Project hooks, MCP startup and the in-turn build check are disabled in this mode. After the patch is recorded, trusted projects with OS isolation can run the detected build on a separate temporary copy. The patch can be applied only after a preview and version confirmation. See [the CLI workflow](overview.md#background-jobs).

> For contributors and advanced users. See [README.md](../README.md) for product overview.

> **Recent notable changes** (see [CHANGELOG.md](../CHANGELOG.md) `[Unreleased]`):
> - **Chat render pipeline rewritten (IntelliJ UI)** - the message `StateFlow` is collected directly and throttled with a trailing `delay`, replacing a lossy `MutableSharedFlow(extraBufferCapacity = 1)` + `sample` hop; collectors run on `Dispatchers.IO`; the whole scroll chain is revalidated instead of just `messagesPanel`; `kotlinx-coroutines` is excluded from the plugin's runtime classpath. Together these fixed "bubbles only appear after a resize" and the frozen `advance_code_editing` char counter. See [Chat Render Pipeline](#chat-render-pipeline-intellij).
> - **Live tool-bubble lifecycle** - a tool bubble is live from the moment its call starts (not from its first delta), and `MessageDispatcher.reconcileMessages` deduplicates a call's streaming transient against its persisted twin by `toolCallId`.
> - **`/goal` autonomous workflow** - `/goal <condition>` sets an explicit completion condition on the active task. `NextSpeakerJudgeGuardian` switches from generic "is the turn finished?" to strict goal-aware evaluation that verifies the transcript shows demonstrable evidence the condition is met. AGENT-only. Available in TUI and IntelliJ. Condition persisted on the `tasks` table, survives session restart.
> - **LLM judge `checkNextSpeaker` (Gemini CLI pattern)** - at the terminal of every AGENT turn, `NextSpeakerJudgeGuardian` runs a cheap `ModelOperation.WEAK` call to decide whether the agent really finished or just paused mid-task. "model" verdict → `GuardianDecision.Reenter` with a SYSTEM nudge; "user" / "uncertain" / parse-fail → `Pass`. Capped at 3 re-entries per turn (`MAX_JUDGE_REENTRIES`). Pre-filter skips the LLM call for clarifying questions (`?`) and - in generic mode only - short / explicitly-finished replies.
> - **Content-chanting loop detection** - `TurnGuardrails.ContentChantingDetector` hard-aborts the turn when the assistant message contains the same word phrase repeated 10+ times consecutively. Catches the runaway-generation pathology common with weak local models.
> - **Anthropic prompt-prefix caching** - `TurnPromptBuilder.StructuredPromptBuilder.render()` reports a `stablePrefixLength`; `AnthropicAdapter` splits the system prompt into two blocks and marks the stable prefix with `cache_control: ephemeral`. Subsequent turns billed at the cache-hit rate (~10% of normal input cost, 5-min TTL).
> - **Turn limits** - `TurnLoopConfig` sets a default ceiling of 200 iterations in both PLAN and AGENT.
> - **`TurnGuardrails` simplification** - removed `looksLikeIntentAnnouncement`, `looksLikeToolMarkerOnly`, and the count-based `TurnRepetitionTracker` abort. Format-retry only fires on objectively-broken outputs (empty envelope, native-text-embedded tool call, malformed JSON). Aligns with Codex / Claude Code "trust the model" philosophy.
> - **Universal `<tool_use_enforcement>`** - system-agent.md and system-plan.md now embed an explicit "do not narrate intent without a tool call" block. Replaces the previous `ModelFamilyClassifier`-based dynamic injection.
> - **Multi-agent A2A messaging** - `AgentInboxRegistry` + `AgentMessageInbox` give each agent a queue; `send_message` enqueues, `answer_message` replies; the next turn's prompt builder injects pending inbound messages. Production wiring for the previously-incomplete A2A loop.
> - **Centralized LLM metric tracking** - `LLMClient` accepts `taskRepository` + `subtaskRepository` and auto-increments `tokens_in` / `tokens_out` / `cost_usd` on the matching task and subtask rows after every successful call. The `task` row is the single source of truth; UI reads it directly instead of summing per-message tokens.
> - **`DiffCompressor`** - content-aware diff body elision (small / pure-create / mixed paths). Saves ~8-14K input tokens on the agent iteration that follows a write tool.
> - **Native function calling on OpenAI-compatible adapters** (OpenRouter, Z.AI, Generic OpenAI, LM Studio) plus persistent fallback list (`models.native_tools_fallbacks`) - fallback survives process restart. New test suites (`AnthropicAdapterToolsTest`, `OllamaAdapterToolsTest`, `OpenAIAdapterToolsTest`, `NativeToolsResolverTest`) lock the per-provider wire format.
> - **`maxContextWindow` cached as a `StateFlow`** in `SessionManager` - Status bar / Context panel / Settings no longer hit SQLite from the EDT.
> - "Slash commands" were renamed to "Prompts" (code: `SlashCommand` → `SlashPrompt`, DB enum `SLASH_COMMAND` → `SLASH_PROMPT` with V3 migration). The `/name` invocation syntax is unchanged; UI tab is now **Settings → Prompts**.
> - Terminal command security uses a single `CommandRule` regex engine (`ALLOW` / `BLOCK` / `ASK`); the legacy `CommandWhitelist` / `CommandDenylist` classes have been removed.
> - Models settings tab no longer triggers remote provider fetches on open - only the **Refresh** button does. Local providers (Ollama, LM Studio) use a 3 s `listModels` timeout.

---

## Project Overview

Refio is a local-first Kotlin assistant for IntelliJ IDEA and the terminal. CHAT answers without tools. PLAN can use read-only tools. AGENT can use write tools subject to permissions and approvals. A nested subagent runs with a profile on the same loop.

### Design Philosophy

Unlike tools that send entire codebases to LLMs, Refio uses **selective context injection** through RAG (Retrieval-Augmented Generation) and comprehensive code analysis. This approach:

- Reduces API cost by sending less context per call
- Provides faster responses
- Works with smaller context windows (local models)
- Maintains privacy (no-egress mode available)

---

## Key Features

| Feature | Description                                                                          |
|---------|--------------------------------------------------------------------------------------|
| **Three UI Modes + Subagent Profile** | Chat, Plan, Agent + Subagent profile on unified turn loop                     |
| **Enhanced AgentTurnLoop** | AgentTurnLoop execution + subagent profile support, caching, parallel tools |
| **14 Context Providers** | @file, @folder, @codebase, @grep, @url, @docs, @commit, and more                     |
| **RAG Indexing** | Opt-in project indexing with language-specific analyzers                          |
| **37 Built-in Tools** | 25 read-only + 12 write; PLAN exposes the read-only subset, AGENT the full set   |
| **9 LLM Adapters** | Ollama, OpenAI, Anthropic, Gemini, OpenRouter, LM Studio, Infergenic, Custom OpenAI, Z.AI        |
| **Native Function Calling** | Provider-native tool API (Ollama, OpenAI, Anthropic, Gemini, OpenRouter, Z.AI, LM Studio, Generic OpenAI, Infergenic) with JSON-in-text fallback |
| **`/goal` Autonomous Workflow** | Explicit completion condition + LLM judge (Gemini CLI `checkNextSpeaker` pattern) verifies goal is *demonstrably* met before turn closes |
| **Anthropic Prompt Caching** | `cache_control: ephemeral` on stable system-prompt prefix; subsequent turns ~10% of input cost |
| **Multi-Agent A2A Messaging** | Per-agent inboxes; `send_message` / `answer_message` tools |
| **Loop-Detection Safety** | Content-chanting detection, tool-error-rate circuit breaker, output-hash repetition tracker, format-retry on objective triggers only |
| **MCP Protocol** | Full Model Context Protocol with 17 built-in presets                                 |
| **21 Built-in Subagents** | Specialized agents for code review, security, architecture, docs, business analysis, and coordination |
| **Performance Optimizations** | Token estimation, retry logic, working memory integration                            |
| **No-Egress Mode** | `NetworkPolicy` checks model and embedding requests, web tools and MCP HTTP. Infergenic must resolve to loopback. Ollama and LM Studio can also use permitted local network addresses. |
| **Native UI** | IntelliJ Swing components, no webview                                                |

---

## How Refio Works

### Architecture Overview

```
+-------------------------------------------------------------------------+
|  UI Layer (IntelliJ Swing)                                              |
|  RefioToolWindowFactory -> ChatView -> PromptInputPanel                 |
+-------------------------------------------------------------------------+
|  Service Layer (Project-Scoped)                                         |
|  SessionManager (plugin facade) -> CoreSessionService (core/session/)   |
|  +-- SessionStateManager (17 StateFlows for reactive UI)                |
|  +-- SessionLifecycleService (session create/switch/load)               |
|  +-- MessageDispatcher (message reload + transient/DB reconcile)        |
|  +-- SubtaskTracker (subtask lifecycle management)                      |
+-------------------------------------------------------------------------+
|  Execution Layer - MessageTurnRunner                                    |
|  +-- CHAT mode -> ChatRouter -> ChatService                             |
|  +-- PLAN/AGENT mode -> AgentTurnLoop -> TurnExecutor (tool loop)       |
+-------------------------------------------------------------------------+
|  Core Layer (In-Process API)                                            |
|  CoreApiRouter (composition root, zero business logic)                  |
|  +-- 14 Domain Routers (Chat, Task, Subtask, Agent, Config, Prompts,    |
|  +--   Tool, RAG, ApiLogs, MultiAgent, ProjectContext, Subagent,        |
|  +--   Snapshot, LongTask); wiring split into core/api/modules/         |
|  +-- ContextService (~1230 LOC) + helpers in services/context/          |
+-------------------------------------------------------------------------+
|  Infrastructure Layer                                                   |
|  +-- LLMClient (unified) -> 9 provider adapters                         |
|  +-- ToolRegistry -> 37 built-in tools (+ MCP tools) with security      |
|  +-- MCPManager -> MCP server lifecycle (STDIO/HTTP)                    |
|  +-- EmbeddingsService -> 4 embedding backends                          |
|  +-- DatabaseFactory -> SQLite (WAL) + Exposed ORM                      |
+-------------------------------------------------------------------------+
```

### Message Flow

```
User Input
    |
SessionManager.sendMessage()
    |
CoreSessionService.sendMessage()
    |
MessageTurnRunner.run()
    |
+-------------------------------------------------------------------------+
| CHAT mode                         | PLAN/AGENT mode                     |
|                                   |                                     |
| ChatRouter.chat()                 | LongTaskRouter -> AgentRouter       |
|     |                             |     |                               |
| ChatService.chat()                | AgentTurnLoop -> TurnExecutor       |
|     |                             | 1. Save user message                |
| LLMClient.complete()              | 2. Build prompt + tool descriptions |
|     |                             | 3. Call LLM                         |
| Response                          | 4. If tool calls:                   |
|                                   |    - Create subtasks                |
|                                   |    - Execute tools                  |
|                                   |    - Summarize results              |
|                                   |    - Continue loop                  |
|                                   | 5. Completion guardians, then save  |
|                                   |    final response                   |
+-------------------------------------------------------------------------+
    |
MessageDispatcher.loadMessages()
    |
UI Update via StateFlow
```

### Chat Render Pipeline (IntelliJ)

Everything the user sees in the chat comes from a single `StateFlow<List<Message>>`
(`SessionStateManager.messages`). `ChatView` collects it directly:

```
SessionStateManager.messages : StateFlow<List<Message>>   (conflated by definition)
    |
    | collected on Dispatchers.IO by ChatView
    v
scheduleMessagesUpdate(messages) -> updateMessages(...)   [render immediately]
    |
delay(uiUpdateThrottleMs = 300)                            [then throttle the burst]
    |
revalidateMessagesArea()  -> revalidate the enclosing JBScrollPane, not messagesPanel
```

Four properties this design depends on:

| Property | Why it matters |
|---|---|
| **Collect the `StateFlow` directly** | A `StateFlow` is inherently conflated: a slow collector skips intermediate values but is always resumed with the latest one, so the final frame always renders. The previous pipeline re-emitted into a `MutableSharedFlow(extraBufferCapacity = 1)` with `tryEmit`, which returns `false` and silently DROPS a value when the single slot is taken. When the dropped emission was the last of a burst no `sample` tick followed and the final state was never drawn - bubbles stayed invisible until an unrelated event (a resize, which calls `updateMessages` directly) rebuilt them. |
| **Throttle, never debounce** | The pipeline draws the first update immediately, then waits `uiUpdateThrottleMs`. A `debounce` waits for the upstream to fall quiet, and a streaming tool never falls quiet, so the live char counter would stay frozen for the whole generation. |
| **`Dispatchers.IO`, not `Default`** | A long tool stream keeps the bounded `Default` pool busy; the UI collectors were starved and observed no emissions. The collector bodies only marshal work to the EDT, so the elastic pool is correct. |
| **Revalidate the scroll chain** | `messagesPanel` sits inside a `JViewport`, which is a Swing validate root: `messagesPanel.revalidate()` stops there and the enclosing `JBScrollPane` never re-runs `ScrollPaneLayout`, so new or grown bubbles stay clipped until an unrelated resize. |

Packaging note: `kotlinx-coroutines-core` is excluded from the plugin's **runtime**
classpath (`intellij-plugin/build.gradle.kts`) because the IntelliJ Platform already
provides it. A second bundled copy triggers a `ServiceLoader` clash
(`CoroutineExceptionHandlerImpl` "not a subtype") that breaks coroutine dispatch, and
every symptom above reappears. Compilation still resolves coroutines from the platform;
the standalone CLI keeps bundling its own.

### Live Tool-Bubble Lifecycle

A running tool call exists twice under two different ids: in memory as
`temp-<toolCallId>` (created by `CoreMessageToolCallListener`, carries the streamed
content) and, once the assistant row is persisted, as `<messageId>:tc<index>` (built with
empty content). `MessageDispatcher.reconcileMessages` keeps exactly one:

```
in-memory transient (temp-<toolCallId>)      DB row (<messageId>:tc<index>)
        |  isStreaming || status == EXECUTING          |
        +----------- live? ----yes----> transient wins, DB twin held back
                             |
                             no ------> transient dropped, DB row takes over
```

Rules that make this work, each covered by a regression test:

- The bubble is marked `isStreaming` / `isToolStreaming` **at creation**, not at its first
  delta. In the window between the two it would otherwise be dropped by a mid-turn reload,
  and every later delta would then map over a list that no longer holds that id - producing
  an equal list, so the `StateFlow` (which emits on inequality) goes silent for the entire
  generation. This was the frozen-char-counter bug.
- Deduplication is keyed strictly on `toolCallId`, never `agentName`: an agent can be
  invoked repeatedly, and holding DB rows back by name would hide its earlier turns.
- `onUpdateTempMessage` skips a delta whose accumulated length has not grown. Safe because
  the text only ever grows by appending, so an unchanged length means unchanged content.

---

## Execution Modes

### Chat Mode

Direct LLM conversation with full project context. No tool execution.

- Uses ChatRouter -> ChatService (the former WorkflowOrchestrator / intent dispatch was removed)
- Streaming responses
- Context includes: project analysis, conversation history, RAG fragments, @mentions

### Plan Mode

Read-only analysis with tool usage for codebase exploration.

- Uses AgentTurnLoop with READ_ONLY tools only
- Model self-directs tool usage (read_file, grep_search, file_search, etc.)
- Each tool call creates a tracked subtask
- Ideal for: code review, architecture analysis, bug investigation

### Agent Mode

Full read/write access with automatic execution.

- Uses AgentTurnLoop with ALL tools
- Model can: create files, edit code, run multi-file edits
- Subtask lifecycle: PENDING -> RUNNING -> SUCCESS/FAILED
- File snapshots before write operations (rollback support)
- Safety: loop detection, error rate monitoring, max iterations

### Subagent Run Profile

Specialized execution profile on the same `AgentTurnLoop`.

- Triggered explicitly by `@subagent-name <prompt>` at the start of a message in PLAN/AGENT (`SubagentRouter.toSubagentTurnRequest`, used by the IDE and the TUI); `!` runs a shell command (`UserShellCommand`)
- Uses profile overrides: custom system prompt, tool filters, model/provider overrides
- Supports nested delegation via `invoke_subagent` tool
- `invoke_subagent` permission is managed in Tools Settings (display name: `subagent`)
- Smart default: `subagent` is enabled in PLAN and AGENT
- Includes recursion/depth safeguards (`maxSubagentDepth = 3`)

### Performance Optimizations

AgentTurnLoop includes production-grade enhancements:

| Optimization | Benefit |
|--------------|---------|
| **Auto-Compaction** | Prevents context overflow by summarizing old messages at 80-85% capacity |
| **Prompt Caching** | Caches static prompts for 5min, reducing construction overhead |
| **Parallel Tools** | Executes READ_ONLY tools concurrently (~2-3x faster for multi-tool calls) |
| **Retry Logic** | Exponential backoff for rate limits/timeouts (1s -> 2s -> 4s) |
| **Token Estimation** | Pre-flight counting prevents unexpected API errors |
| **Working Memory** | Auto-extracts knowledge from tool results for context continuity |
| **Diff body elision** | `DiffCompressor` collapses pure-create diffs in tool results to head + tail + recovery hint; saves ~8-14K input tokens on the iteration after a write tool |
| **Centralized stats** | `LLMClient` writes `tokens_in` / `tokens_out` / `cost_usd` directly to `task` and `subtask` rows on every successful call; UI reads the row instead of summing per-message tokens |
| **Cached context window** | `SessionManager.maxContextWindow` `StateFlow` keeps the limit on hand; Status bar and Settings repaint without an EDT-blocking SQLite read |

**Configuration:** Mode/profile settings in `TurnLoopConfig` (PLAN: 200 iterations, AGENT: 200 iterations, a subagent profile may override via `maxIterationsOverride`; SUBAGENT depth limit: 3). The iteration cap is a backstop; the real ceilings are the abort guards below plus `CostLimitGuard` (per-session `agent.max_cost_usd` / `--max-cost`) and `TurnBudgetGuard` (per-turn wall clock, `agent.max_turn_minutes`).

**Post-turn verification:** after a file-writing AGENT turn, `TurnVerifier` runs the project's build/test command (`verify.command` or autodetected) and feeds failures back to the model as a bounded repair loop. Abandoned turns end with `TaskStatus.INCOMPLETE` rather than `SUCCESS`.

### Turn Completion Guardian System

After the LLM produces a tool-call-free reply (i.e. the turn is *about* to finish), a `GuardianRegistry` runs all registered `TurnCompletionGuardian`s sequentially. The first `GuardianDecision.Reenter` short-circuits the rest and pushes the loop back with a SYSTEM nudge. Registry has a hard `maxReentries` cap (class default 2; `AgentTurnLoopFactory` wires it to `MAX_JUDGE_REENTRIES` = 3) so a misbehaving guardian cannot create an infinite loop. A guardian can also return `GuardianDecision.Incomplete`, which ends the turn as `INCOMPLETE`.

| Guardian | What it checks | When it fires |
|---|---|---|
| `NextSpeakerJudgeGuardian` | "Is the agent really done?" - LLM judge using `ModelOperation.WEAK`. Two modes: generic ("is this a finished answer?") and goal-aware ("has the user's `/goal` condition been demonstrably met?"). | PLAN and AGENT; CHAT self-skips. Goal-aware mode is AGENT only |

Per-guardian pre-filter (`looksClearlyDone`) skips the LLM call for unambiguous cases: trailing `?` always; in generic mode also short text and explicit completion markers. Defensive: any parse failure or exception returns `Pass` - a broken guardian never blocks a turn.

Cap mechanics (3 layers):
- `looksClearlyDone()` pre-filter → 0 LLM calls for hot paths
- Guardian self-skip when `priorReentries >= MAX_JUDGE_REENTRIES (3)`
- `GuardianRegistry(maxReentries = 3)` hard cap before guardian even runs

### Loop-Detection Guards (`TurnGuardrails`)

Independent abort signals operating BELOW the guardian layer (inside the iteration, not at turn-end):

| Guard | Pathology | Trigger |
|---|---|---|
| `ToolErrorTracker` | Tool calls failing repeatedly | Error rate > 70% over the last 10 calls (at least 5 recorded) AND the most recent call failed, so a recovered agent is not killed |
| `TurnRepetitionTracker` | Same tool produces byte-identical output, or a write that changes nothing | Identical output hash 4× in a row on same `(tool, target)` key; 3 consecutive no-op writes on the same target abort as `INCOMPLETE` |
| `ConsecutiveBlockedToolTracker` | Model keeps calling tools outside its profile (e.g. a subagent whitelist) | 2 blocked calls in a row, regardless of arguments |
| `ConsecutiveDeniedToolTracker` | Model keeps asking for commands the approval policy refused | 3 denied calls in a row (kept out of the error rate on purpose) |
| `ContentChantingDetector` | Model echoes itself in a runaway loop | Same word phrase (length 1-10) repeated ≥10× consecutively. Pure-symbol runs (box-drawing, table borders, separators) are exempt - an ASCII diagram is structure, not a loop |
| `ConsecutiveTextRepetitionTracker` | Model re-emits near-identical prose across iterations without acting | Near-identical text (exact, or ≥0.85 Dice similarity for ≥4 tokens) 2× in a row with no tool call |

Earlier prose-pattern detectors (`looksLikeIntentAnnouncement`, `looksLikeToolMarkerOnly`) were removed: the system prompt already enforces "don't narrate without a tool call", and regex detection on top produced false positives on legitimate trailing prose. Format-retry now fires only on objectively-broken outputs (empty envelope, native-text-embedded tool call, malformed JSON).

### `/goal` - Completion Condition Flow

```
User: /goal all tests in src/test pass
       |
       v
TaskRouter.setGoal(taskId, condition)
       |
       v
TaskRepository.setCompletionCondition(taskId, condition)
       |
       v
tasks.completion_condition column (DB, survives restart)

[ next AGENT turn ]
       |
       v
AgentTurnLoop iter N: model produces text reply, no tool calls
       |
       v
GuardianContext(..., completionCondition = taskRepository.getCompletionCondition(taskId))
       |
       v
NextSpeakerJudgeGuardian.check(context)
       |
       +-- if condition != null → GOAL_AWARE_JUDGE_PROMPT (strict, evidence-based)
       |   "Has THIS condition been demonstrably met from the transcript?"
       |
       +-- if condition == null → JUDGE_SYSTEM_PROMPT (generic terminal detection)
       |
       v
Verdict:
  USER       → Pass, turn finishes naturally
  MODEL      → Reenter(nudge with goal text), loop iterates
  UNCERTAIN  → Pass (defensive)
```

API surface:
- `TaskRouter.setGoal(taskId, condition: String?)` - `null` clears; throws `IllegalArgumentException` if condition > 4000 chars (Claude Code parity)
- `TaskRouter.getGoal(taskId): String?`
- `TaskRouter.clearGoal(taskId): Boolean`

UX:
- **TUI**: `/goal <text>` set, `/goal` status, `/goal clear|stop|off|reset|none|cancel` clear
- **IntelliJ**: same syntax in prompt input; balloon notification group "Refio / Goal"; intercepted before `isOperationRunning` so users can set it mid-execution

---

## Context System

### Built-in Context Providers

| Provider | Type | Description |
|----------|------|-------------|
| `@file` | SUBMENU | File picker with search |
| `@folder` | SUBMENU | Directory structure browser |
| `@current` | NORMAL | Currently active editor file |
| `@recent` | SUBMENU | Recently edited files (15-file history) |
| `@open_files` | NORMAL | All open editor tabs |
| `@clipboard` | NORMAL | System clipboard content |
| `@terminal` | NORMAL | Recent terminal output (max 200 lines) |
| `@problems` | NORMAL | Compilation errors/warnings |
| `@diff` | NORMAL | Git uncommitted changes |
| `@codebase` | QUERY | Semantic search via RAG embeddings |
| `@grep` | QUERY | Regex search across project |
| `@url` | QUERY | Fetch web content (100KB max) |
| `@commit` | QUERY | Git commit details by hash |
| `@docs` | SUBMENU | Documentation search with semantic ranking |

### Provider Types

- **NORMAL**: No user input required (clipboard, current, terminal, problems, diff)
- **QUERY**: Requires search term (@codebase:auth, @grep:TODO, @url:https://...)
- **SUBMENU**: Interactive selection (@file, @folder, @recent, @docs)

### Context Building Flow

```
User Input + @mentions
    |
ContextService.buildProjectContext()
    +-- 1. Load cached project analysis (architecture, dependencies)
    +-- 2. Extract conversation history (with summarization)
    +-- 3. Build subtask summaries (completed steps)
    +-- 4. Load RAG fragments (code + docs)
    +-- 5. Load MCP resources
    +-- 6. Resolve @mentions via ContextProviderRegistry
    +-- 7. Combine into ProjectContextDTO
    |
Token budgeting (ContextBudget.forContextSize: 85% of the model window minus the static system prompt, split into per-section limits)
    |
Final prompt sent to LLM
```

`ToolOutputFormatting` owns the plain tool preview for conversation history, its token estimate, fallback prompts, batch steps and command diagnostics in recent work. It reads `tool_summary.preview_chars` (default 4096) from the resolved configuration. Long diagnostic output keeps verbatim excerpts around failures together with the beginning and end. The preview is independent of the cached system prompt and tool definitions. File reads, diffs and delegated reports keep their specialized context budgets.

---

## RAG System

Search and indexing have separate switches. `rag.enabled` defaults to true. Both `rag.indexOnStartup` and `rag.autoIndexOnContextBuild` default to false. The [RAG settings](config.md#rag-configuration) control when Refio builds the project index. `EmbeddingProviderFactory` accepts `ollama`, `infergenic`, `openai` and `openai_compatible`. The examples below show two of these backends.

### Indexing Pipeline

```
Project Files
    |
RagIndexingService.indexProject() [manual or triggered by configured indexing options]
    +-- Scan files (40+ extensions: .kt, .java, .py, .ts, .js, etc.)
    +-- Compute SHA-256 checksum (incremental detection)
    +-- Classify: NEW / MODIFIED / UNCHANGED
    |
FileAnalyzerService.analyze()
    +-- Language detection
    +-- AST-like parsing (regex-based)
    +-- Extract: classes, functions, imports, annotations
    |
ChunkingStrategy.createChunks()
    +-- SemanticChunkingStrategy (structure-aware)
    |   +-- Full-file chunks
    |   +-- Class-level chunks
    |   +-- Function-level chunks
    +-- DefaultChunkingStrategy (line-based fallback)
    |
EmbeddingsService.generateBatch()
    +-- Ollama: nomic-embed-text (768 dims)
    +-- OpenAI: text-embedding-3-small (1536 dims)
    |
SQLite Storage (per project: ~/.refio/data/rag/<folder>-<hash>.sqlite)
    +-- IndexFilesTable (metadata + checksum)
    +-- IndexChunksTable (content + positions)
    +-- EmbeddingsTable (vector BLOB, little-endian float32)
```

### Search Pipeline

```
Query: "authentication logic"
    |
EmbeddingProvider.generateEmbedding(query)
    |
RagRepository.getEmbeddingsBatch(projectRoot, ...)   [pages of 500, never load-all]
    |
Cosine Similarity Calculation
    cos(q, e) = (q . e) / (||q|| x ||e||)
    |
Filter: similarity >= threshold (default 0.65, RagSearchConfig)
    |
Sort by similarity, bounded candidate pool, dedup, take topK (default 5)
    |
Optional: Hybrid search (70% semantic + 30% BM25, keyword boost fallback)
    |
RagSearchResult[]
```

### Language Analyzers

| Language | Analyzer | Extracts |
|----------|----------|----------|
| Kotlin | KotlinLanguageAnalyzer | Classes, objects, functions, data classes, coroutines |
| Java | JavaLanguageAnalyzer | Classes, interfaces, methods, annotations (Spring) |
| Python | PythonLanguageAnalyzer | Classes, functions, decorators, type hints |
| TypeScript | TypeScriptLanguageAnalyzer | Classes, interfaces, functions, React components |
| HTML | HtmlLanguageAnalyzer | Structure, scripts, styles |
| Go, Rust, C++, CSS | GoLanguageAnalyzer, RustLanguageAnalyzer, CppLanguageAnalyzer, CssLanguageAnalyzer | Language-specific declarations (in `core/services/analysis/`) |

---

## Tools

### READ_ONLY Tools (16)

| Tool | Parameters | Description |
|------|------------|-------------|
| `read_file` | path | Read file content (2MB max) |
| `read_directory` | path, recursive, max_depth | List directory tree |
| `file_search` | pattern, path, offset, limit | Glob pattern search |
| `grep_search` | pattern, path, case_sensitive | Regex content search |
| `view_diff` | file1, file2 OR content2 | Line-by-line comparison |
| `invoke_subagent` | subagent_name, goal, context_refs? | Run nested child loop via subagent profile |
| `delegate_to_strong_model` | task, context?, allow_tools?, response_format? | Delegate complex task to a stronger model (single-shot or tool-enabled sub-agent). Only registered when `models.defaults.strong` is configured. |
| `web_search` | query, max_results? | Search the web (Brave/SerpAPI/DuckDuckGo) |
| `fetch_webpage` | url, prompt, max_content_chars? | Fetch URL, convert to Markdown, process with LLM |
| `code_intelligence` | action, symbol?, path?, language? | Find usages/definitions, list symbols |
| `check_code` | paths, browser?, compiler? | Syntax errors (tree-sitter), HTML pages run in a headless Chrome/Edge (uncaught exceptions, `console.error`, failed loads), the project's compiler or build (AGENT only); each step reports errors, clean or not checked |
| `find_usages` | symbol_name, max_results? | List every usage of a symbol via `StructuralRefactorer` (PSI in the IDE, word-boundary text search in CLI/headless) |
| `monitor_process` | process_id, max_lines? | Read output from background process |
| `ask_user` | question, options? | Ask the user a question and wait for response |
| `sleep` | duration_ms | Pause execution (max 30s) |
| `think` | thought | Explicit reasoning slot |

### WRITE Tools (11)

| Tool | Parameters | Description | Cost |
|------|------------|-------------|------|
| `create_new_file` | path, content | Create file with parent dirs | Free |
| `code_editing` | path, old_string, new_string, replace_all | Search-and-replace | Free |
| `multi_edit` | edits[] | Atomic multi-file edit | Free |
| `rename_symbol` | file, line?, old_name, new_name | Project-wide symbol rename in one call (`PsiStructuralRefactorer` in the IDE, `TextStructuralRefactorer` elsewhere) | Free |
| `multi_line_editor` | path, edit_description | LLM identifies line ranges | ~$0.02 |
| `advance_code_editing` | path, edit_description | Full file regeneration | ~$0.06 |
| `run_terminal_command` | command | Shell execution (ASK in AGENT, CommandRule-protected) | Free |
| `http_request` | url, method, headers, body, save_to_file | HTTP requests (GET/POST/PUT/DELETE), 5 MB limit, 60s timeout | Free |
| `run_code` | language, code | Execute Python/JavaScript/Kotlin Script, 120s timeout | Free |
| `run_process_background` | command | Start command in background, return process_id | Free |
| `llm_call` | prompt, data?, file_path?, model? | Raw single-turn LLM call | ~$0.01 |

### SYSTEM & DELEGATION Tools (10)

`ToolFactory` creates 14 read-only and 11 write tools. `SystemToolsRegistrar` adds up to seven read-only tools, including the two delegation tools listed above. `CoreApiRouterBootstrap` adds `session_search`, `rag_search`, `skill`, `batch` and the write tool `project_memory`. This gives a maximum of 37 built-ins. Model configuration, permissions, feature switches and the execution profile determine the list in a request. MCP servers can add `mcp_<server>_*` tools.

| Tool | Parameters | Description |
|------|------------|-------------|
| `session_search` | query, limit? | Find messages containing all query words in earlier sessions of this project. Excludes tool output and the current session. |
| `rag_search` | query, top_k?, threshold?, content_type? | Semantic search over the indexed project (vector RAG) |
| `tasks` | action (plan / update / list), … | Read / update the agent's plan steps |
| `memory` | action (write / read / list / get_subtask_output), key?, value?, … | Working-memory / subtask-output store and recall |
| `manage_subagent` | action (create / update / delete / list), name?, scope?, … | Create, update, delete or list subagent definitions |
| `send_message` | message, type (question / info / blocker), to? (default `parent`) | Send a message to the parent or a peer agent (A2A) |
| `answer_message` | requestId, response | Reply to a specific pending inbound request (A2A) |
| `project_memory` | action (read / add / remove), text?, scope? (project / user) | Durable notes in `.refio/memory.md` or the user's `memory.md`, shown in every later session's prompt; off with `memory.enabled` |
| `skill` | name | Load a skill (`SKILL.md`) with its directory and files |
| `batch` | steps[] ({tool, args}), continue_on_error? | Up to 10 tool calls in one call, `${N}` = result of step N; each step goes through the normal permission and approval path; `tools.batch_enabled` |

### Tool Availability by Mode

| Mode | READ_ONLY | WRITE |
|------|-----------|-------|
| CHAT | - | - |
| PLAN | Yes | - |
| AGENT | Yes | Yes |

---

`SUBAGENT` is a run profile on top of PLAN/AGENT with additional tool filtering.

### Code Editing

`multi_line_editor` and `advance_code_editing` don't edit files inline - they make a **separate LLM call to generate the new file content**, then Refio computes the diff and writes the file.

- **Model slot.** Both edit tools resolve their generation model from the `coding` slot (`ModelOperation.CODING` → `default_model.agent`) - the same slot the AGENT turn loop uses. When unset it inherits the default (`chat`) model.
- **Whole-file, not diff.** The model returns the *complete* file inside a fenced code block; Refio derives the unified diff from before/after purely for display. There is no diff to "apply", so there is no diff-application failure mode.
- **Extraction-repair loop.** A weak model sometimes replies with prose or an unterminated block (no usable code block). Instead of failing the turn, `advance_code_editing` re-prompts with a corrective hint, bounded to 2 attempts, then fails loud - never a silent or partial write (the file is written only after a clean extraction).

## Subagents

Specialized AI assistants invoked with the `@agent-name` prefix and executed on the same `AgentTurnLoop` (`runProfile=SUBAGENT`).

You can also delegate from the parent agent using the `invoke_subagent` tool (nested child loop).
This tool is shown as `subagent` in Tools Settings, but maps internally to `invoke_subagent`.
Its description is generated dynamically from currently enabled subagents (name, description, allowed tools/inherit).

### Built-in Agents (21)

| Category | Agents |
|----------|--------|
| **Quality & Security** | `code-reviewer`, `security-engineer`, `architect-reviewer` |
| **Core Development** | `frontend-developer`, `fullstack-developer`, `refactoring-specialist`, `api-designer`, `ui-designer` |
| **Documentation** | `documentation-engineer`, `api-documenter`, `technical-writer` |
| **Infrastructure** | `sre-engineer` |
| **Business & Product** | `business-analyst`, `product-manager`, `project-manager`, `legal-advisor`, `ux-researcher`, `risk-manager` |
| **Orchestration** | `multi-agent-coordinator`, `workflow-orchestrator` |
| **Research** | `research-analyst` |

Use `!security-engineer` for security reviews; there is no alias in code for the older names `!security-reviewer` / `!security-auditor`.

### Multi-Agent Orchestration

`MultiAgentRunner` (`core/agents/`) runs several agents in parallel, each as an isolated `AgentTurnLoop` with its own task row, and respects declared dependencies (agent B waits for agent A). The agent set comes from a YAML task file parsed by `MultiAgentTaskParser` (CLI: `--multi-agent <file>`; router: `MultiAgentRouter`). Progress is published as `AgentEvent`s on `AgentEventBus` and persisted by `AgentEventSqlRepository` for the agents graph view.

### Multi-Agent A2A Messaging

When multiple agents run on the same task (e.g. `multi-agent-coordinator` orchestrating peers), they communicate via per-agent message inboxes:

| Component | Role |
|---|---|
| `AgentInboxRegistry` | Session-scoped lookup of an `AgentMessageInbox` per `(sessionId, agentName)` pair |
| `AgentMessageInbox` | Per-agent queue of pending `AgentEvent.DataRequest`s captured from `AgentEventBus`; a request leaves the queue once a matching `DataResponse` appears on the bus |
| `SendMessageTool` | Agent calls `send_message(message, type, to)` - publishes a request to the parent (default) or a named agent |
| `AnswerMessageTool` | Agent calls `answer_message(requestId, response)` - replies to a specific pending request (more deterministic than broadcasting) |
| Prompt builder | On each turn, injects pending inbound messages into the agent's context so the LLM sees them |

Integration tests: `MultiAgentA2ATest`, `AgentMessageInboxTest`, `ChatMessageRepositoryIsolationTest` (verifies per-agent message scoping when multiple agents share a task).

### Custom Agents

Create custom agents in:
- **User-level**: `~/.refio/agents/my-agent.md`
- **Project-level**: `.refio/agents/my-agent.md`

```markdown
---
name: my-agent
description: Custom agent for specific task
tools: read_file, grep_search
model: default
priority: 5
enabled: true
---

You are a specialized assistant for...
[system prompt content]
```

### Model Aliases

| Alias | Maps To |
|-------|---------|
| `inherit` | Parent conversation model |
| `default` | ConfigService DEFAULT model |
| `plan` | ConfigService PLAN model |
| `coding` | ConfigService CODING model |
| `weak` | ConfigService WEAK model |

Any other value is treated as a literal model string (`provider/model`, or a bare model name); for a bare name the provider is inferred from the prefix (`gpt-`/`o1`/`o3` -> openai, `claude-` -> anthropic, `gemini-` -> gemini, otherwise ollama).

---

## MCP Protocol

Full Model Context Protocol implementation with STDIO and HTTP/SSE transports.

### 17 Built-in Presets

| Category | Servers |
|----------|---------|
| **VCS** | GitHub, GitLab |
| **Databases** | PostgreSQL, SQLite, Database (HTTP Streamable) |
| **Search** | Brave Search, Exa |
| **Docs** | Context7 |
| **DevOps** | Sentry, AWS |
| **Storage** | Google Drive, Filesystem |
| **Development** | Puppeteer, Sequential Thinking, Custom API |
| **Collaboration** | Slack |
| **Memory** | Memory |

### Configuration

```yaml
# .refio/config.yaml
mcp:
  servers:
    - id: "github"
      type: "STDIO"
      command: "npx"
      args: ["-y", "@modelcontextprotocol/server-github"]
      accessMode: "READ"
      enabled: true
      env:
        - name: "GITHUB_TOKEN"
          value: "${GITHUB_TOKEN}"
          isSecret: true
```

---

## LLM Providers

| Provider | Models | Features |
|----------|--------|----------|
| **Ollama** | Local models (qwen3.5, llama, etc.) | Free, JSON mode, local privacy |
| **Infergenic** | Local daemon | Responses API, live thinking preview, fallback for older daemons |
| **OpenAI** | GPT-4o, GPT-4o-mini, o1, o3, GPT-5 | Responses API, reasoning models |
| **Anthropic** | Claude 3.5/3.7, Opus 4.1 | Thinking mode, top-level system |
| **Gemini** | 2.5 Flash/Pro | system_instruction, thinkingConfig |
| **OpenRouter** | All providers | Unified gateway, dynamic pricing |
| **LM Studio** | Local models | OpenAI-compatible, free |
| **Custom OpenAI** | Any OpenAI-compatible API | Configurable base URL, API key |
| **Z.AI** | Z.AI models | Rate-limited, OpenAI-compatible |

### Cost reporting

`Pricing.kt` resolves estimates from `ModelDefinitions`. For OpenRouter the live model listing takes precedence. When a provider returns a cost for a request, Refio uses the reported value. `LLMClient` updates the task and subtask totals, so interfaces can display the same figures.

---

## Tech Stack

- **Language/Platform**: Kotlin 2.3.20 compiler (apiVersion/languageVersion pinned to 1.9), JVM target 17 for `:core` / `:cli`, plugin compiled against JDK 21; IntelliJ Platform 2026.1 (IC), builds 242-263.*
- **UI**: Native IntelliJ Swing components (no webview)
- **Core** - `CoreApiRouter` constructs dependencies and exposes 14 in-process domain routers.
- **LLM/HTTP**: Ktor Client 2.3.7 with 9 provider adapters
- **Database**: SQLite (WAL) via Exposed 0.46.0 + sqlite-jdbc 3.44.1.0
- **Serialization**: Gson 2.10.1, kotlinx-serialization-json 1.6.2, KAML 0.55.0
- **Markdown**: commonmark 0.21.0
- **Logging**: kotlin-logging + logback 1.4.14
- **Build**: IntelliJ Platform Gradle Plugin 2.14.0

---

## Getting Started (Development)

### Prerequisites

1. **JDK 21** (the plugin compiles against it; `:core` / `:cli` target 17) and **IntelliJ IDEA** (the sandbox runs 2026.1 IC; supported builds 242-263.*)
2. **Ollama** from [https://ollama.com/](https://ollama.com/)
3. Example local models:
   ```bash
   ollama pull nomic-embed-text:latest  # Optional embeddings
   ollama pull qwen3.5:9b        # Coding
   ```

### Build & Run

```bash
# Clone repository
git clone https://github.com/shadoq/refio.git && cd refio

# Run in sandbox IDE
./gradlew :intellij-plugin:runIde          # Linux/macOS
.\gradlew.bat runIde      # Windows

# Or build plugin ZIP
./gradlew :intellij-plugin:buildPlugin     # Output: intellij-plugin/build/distributions/refio-<version>.zip
```

### Prompt TPL Variables

`PromptInputPanel` supports inline TPL placeholders in prompt text and slash-command templates.

Available placeholders:

- `{{MODEL_ID}}` - selected model in filesystem-safe `provider_model` format
- `{{MODEL_RAW}}` - selected model in raw `provider/model` format
- `{{PROVIDER}}` - selected provider id (filesystem-safe)
- `{{MODE}}` - current mode (`CHAT`, `PLAN`, `AGENT`)
- `{{EXECUTION_MODE}}` - current execution mode (`AUTO`, `INTERACTIVE`)
- `{{TIMESTAMP}}` - current local timestamp (`yyyyMMdd_HHmmss`)
- `{{DATE}}` - current local date (`yyyy-MM-dd`)
- `{{TIME}}` - current local time (`HHmmss`)
- `{{PROJECT_NAME}}` - IntelliJ project name (filesystem-safe)
- `{{SESSION_ID}}` - active session id (filesystem-safe)

---

## Configuration

### File Locations

| File | Location | Purpose |
|------|----------|---------|
| User config | `~/.refio/config.yaml` | Personal settings, API keys |
| Project config | `<project>/.refio/config.yaml` | Project-specific prompts, MCP servers |
| Database | `~/.refio/data/database.sqlite` | Session data, messages, config, logs (shared across projects) |
| RAG index | `~/.refio/data/rag/<folder>-<hash>.sqlite` | One file per project: indexed files, chunks, embeddings, documentation sources |
| Ignore patterns | `<project>/.aiignore` | RAG indexing exclusions |

### Database

`DatabaseFactory` opens the shared SQLite file in WAL mode via Exposed. Tables live in `core/db/`: `tasks` (incl. `completion_condition` for `/goal`), subtasks, chat messages, config, prompts, MCP servers, API logs, project analysis reports, snapshots + snapshot groups, multi-agent tables (`agent_sessions`, `agent_instances`, `agent_events`) and `task_state` (a task's plan, long-task state and the process that runs it). The RAG tables (`index_files`, `index_chunks`, `embeddings`, `indexing_progress`, `documentation_sources`) live in each project's own file under `~/.refio/data/rag/` (`RagDatabases`); `RagStoreMigration` moves rows an older version kept in the shared database, and `SqliteCompaction` runs VACUUM at start when a file is mostly free pages. Schema changes go through `MigrationRunner` with versioned migrations in `core/db/migrations/` (currently V2-V12) recorded in `schema_migrations`. Connections are reused: `SqliteConnectionPool` keeps up to four open per database and runs the per-connection PRAGMAs once.

### Quick Start Config

```yaml
# ~/.refio/config.yaml
general:
  formatMarkdown: true
  streamingEnabled: true

providers:
  ollama:
    endpoint: "http://localhost:11434"
  anthropic:
    apiKey: "sk-ant-..."

models:
  defaults:
    chat: "ollama/qwen3.5:9b"
    coding: "ollama/qwen3.5:9b"
    embedding: "ollama/nomic-embed-text"
    strong: "anthropic/claude-3-5-sonnet-20241022"  # optional, enables delegate_to_strong_model tool

  visibility:
    "ollama/qwen3.5:9b": true
    "anthropic/claude-3-5-sonnet-20241022": true
```

See [`docs/config.md`](config.md) for full configuration reference.

---

## Security

### Defense Layers

| Layer | Protection |
|-------|------------|
| **PathSandbox** | All file ops restricted to project root (`core/tools/PathSandbox.kt`); symlinks rejected by default, real path re-checked, `revalidateBeforeIO` closes the check-then-use window |
| **FileLimits** | Size limits (2MB), excluded directories (28), extensions (47) |
| **CommandRule System** | Regex-based rules with `ALLOW` / `BLOCK` / `ASK` actions; unified replacement for the removed `CommandWhitelist` / `CommandDenylist`. Defaults in `CommandRuleDefaults`, limits in `CommandLimits`. |
| **ToolPermissions** | 3-level access control: ON/ASK/OFF per mode (PLAN=read-only, AGENT=read-write) |
| **No-Egress Mode** | `NetworkPolicy` rejects cloud requests and fails closed on configuration errors. See [network and process boundaries](../PRIVACY.md#no-egress-mode) for local endpoints and host commands. |
| **UrlPolicy** | SSRF guard for outbound tool URLs: rejects loopback / private / link-local targets and validates every resolved DNS record |
| **ExecutionSandbox** | `run_code` can use sandbox-exec on macOS or bubblewrap on Linux. Terminal and background commands run on the host by default. `execution_isolation.scope=all_commands` extends isolation to eligible commands. Local MCP servers stay on the host. |
| **Secret Redaction** | API keys masked in all logs (`SecureLogger`) |

### Process and approval boundaries

| Issue | Description | Mitigation |
|-------|-------------|------------|
| Host processes | `PathSandbox` covers file tools. A host process has the permissions of its user. | Review project trust, command rules and [execution isolation](config.md) before allowing commands. |
| Command Rule Coverage | Some workflows may require adding project-specific safe commands | Choose "always allow" in the approval prompt to stop being asked about commands starting with the same words in this project (listed in Tools Settings, `/rules` in the TUI); add your own BLOCK rules in Tools Settings → Your blocked commands |

---

## Repository Structure

```
core/src/main/kotlin/pl/jclab/refio/
+-- core/                     # IDE-independent core logic
|   +-- api/                  # CoreApiRouter (composition root) + 14 domain routers
|   +-- api/routers/          # Domain routers (Chat, Task, Agent, Config, RAG, Snapshot, etc.; SubagentRouter lives in subagents/)
|   +-- api/modules/          # Wiring split out of CoreApiRouter (bootstrap, AgentTurnLoopFactory, SystemToolsRegistrar, ...)
|   +-- agents/               # Multi-agent runner, AgentEventBus, A2A inboxes
|   +-- context/              # Standalone context providers + MCP
|   +-- db/                   # Database layer (Exposed ORM) + migrations/
|   +-- llm/                  # LLM integration (9 adapters)
|   +-- security/             # NetworkPolicy, UrlPolicy, ExecutionSandbox, SecureLogger
|   +-- session/              # CoreSessionService, SessionStateManager, MessageDispatcher, SubtaskTracker, ...
|   +-- services/             # Core services (~50 top-level files)
|   +-- services/analysis/    # File analysis, language analyzers, EmbeddingsService
|   +-- services/context/     # ContextService helpers (budget, compression, working memory, ...)
|   +-- services/turn/        # AgentTurnLoop sub-components (~47 files + prompt section providers)
|   +-- subagents/            # Subagent system
|   +-- tools/                # Tool system (37 built-in tools), PathSandbox, check/ (check_code steps), tools/security/ (CommandRule, FileLimits)
|   +-- prompts/              # Prompt templates
+-- api/                      # Shared API models (DTOs)

intellij-plugin/src/main/kotlin/pl/jclab/refio/
+-- core/context/providers/   # IntelliJ-dependent context providers (@current, @problems, @terminal, ...)
+-- services/                 # Plugin services (project-scoped)
|   +-- session/              # SessionManager (facade over core/session), status bar, UI adapter
|   +-- core/                 # CoreConnectionManager, PsiStructuralRefactorer
|   +-- rag/                  # Background indexing
+-- ui/                       # IntelliJ UI components
|   +-- components/           # Chat, toolbar, autocomplete
|   +-- settings/             # 12+ settings panels
+-- actions/                  # IDE actions
+-- startup/                  # Plugin startup hooks

cli/src/main/kotlin/pl/jclab/refio/cli/
+-- main.kt                   # CLI argument parsing and dispatch
+-- jobs/                     # Background queue, worker and patch review
+-- tui/                      # TUI application
|   +-- state/                # TuiViewModel (coordinator) + 5 sub-ViewModels
|   +-- input/                # Input handling (raw TTY / line mode), slash actions
|   +-- rendering/            # Screen rendering (frames, layout modes, buffers)
|   +-- views/                # Panel views (Chat, Steps, Context, RAG, Logs, etc.)
|   +-- screens/              # Full screens (History, Settings, Help, Rewind, Changes)
|   +-- components/           # Status bar, sidebar, approval frame, command popup, ...
|   +-- theme/                # Colour themes, colour depth, glyphs
+-- acp/                      # Agent Client Protocol mode (--acp)
```

---

## Available Scripts

```bash
# Development
./gradlew :intellij-plugin:runIde              # Run in sandbox IDE
./gradlew :intellij-plugin:buildPlugin         # Build ZIP distribution

# Quality (no detekt / ktlint is configured)
./gradlew :intellij-plugin:check                   # Includes detectSensitiveLogging
./gradlew :core:jacocoTestCoverageVerification     # Coverage gate, part of :core:check

# Testing
./gradlew test                # Run all tests

# CLI
./gradlew :cli:installDist    # Build CLI -> cli/build/install/cli/bin/cli
```

---

## License

MIT License. See `LICENSE`.

## Agent execution policy

The top-level AGENT loop selects LocalExecution once per turn, defaulting to medium across all models and providers. Tool visibility is advisory. Both schema paths start with permitted tools and map delegated edits to the actual tool before approval. The system prompt template and tool definitions remain shared. Tool selection is stable until an explicit expansion request. TurnVerifier compares recognized failing tests and compiler errors with a complete pre-write baseline. Timeouts and incomplete output retain uncertain attribution.
