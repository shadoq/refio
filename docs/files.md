# Package & File Reference

767 main Kotlin source files across `:core` (538), `:intellij-plugin` (141) and `:cli` (88), counted under `src/main/kotlin` on 2026-12-31.

## `core/api/` - Core API Contracts

- **Router.kt** - Base router interface defining `initialize()` and `shutdown()` contract for all domain routers.
- **UIAdapter.kt** - Platform-agnostic UI interface for notifications, status, questions, progress without IntelliJ dependency.
- **StreamTypes.kt** - Unified streaming callback architecture: `StreamCallback` typedef and `StreamChunk` data class for UI updates during LLM generation.
- **ChatModels.kt** - Chat request/response models with `ChatRequest`, `ChatResponse`, `ChatCosts`, `LLMParams` for conversations with optional context references.
- **PlanModels.kt** - Plan response models including `PlanResponse`, `PlanSpecStepResponse`, plan statistics, and execution summary.
- **StreamingModels.kt** - Streaming agent/plan models with `ToolCallSpec` and `PlanDecisionInfo` for tool selection transparency.
- **PromptsModels.kt** - DTOs for prompt CRUD: `PromptDto`, save/update requests for rules, commands, and system prompts.
- **ModelOperation.kt** - Enum for model selection slots (DEFAULT, PLAN, CODING, WEAK, EMBEDDING); maps `TaskMode` to operation.
- **CoreApiRouter.kt** - Composition root (~360 LOC): creates the shared dependencies via the `modules/` helpers and exposes the domain routers; no business logic.
- **ApiModels.kt** - Request/response DTOs for `CoreApiRouter` and the domain routers (tasks, subtasks, config, tools, logs, etc.).
- **PlanningModels.kt** - Planning request/response DTOs (`PlanningRequest` with input, context refs, model/provider override).
- **RagModels.kt** - RAG DTOs (`RagIndexedFileDto`, `RagStatisticsDto`) shared by `RagRouter` and the UIs.

## `core/api/modules/` - Composition Root Modules

- **PersistenceModule.kt** - Constructs every repository in one place so the composition root stays free of boilerplate.
- **SupportServicesModule.kt** - Services between persistence and routers: hook runtime, working-memory caches, agent-plan registry, conversation summarizer, user-interaction signaller, pending-message queue.
- **AnalysisStack.kt** - Bundles embeddings, RAG chunking, file analyzer, rich project analysis, project analyzer, context service and snapshot service; all null for an app-level router without a project root.
- **ChatPlanningModule.kt** - Holds `ChatService` for CHAT mode (PLAN/AGENT run through `AgentTurnLoop`).
- **AgentExecutionModule.kt** - Builds the shared `ToolExecutor` used by `AgentTurnLoop`; null when the router has no tool registry.
- **AgentTurnLoopFactory.kt** - Wires `AgentTurnLoop` with all its `turn/` sub-components; returns null when the tool registry or executor is missing.
- **DomainRouters.kt** - Lazy holder that assembles the domain routers and workflow plumbing exposed by `CoreApiRouter`.
- **EmbeddingProviderFactory.kt** - Resolves `provider/model` strings into a concrete `EmbeddingProvider`, gated by `NetworkPolicy`.
- **AttemptsCoordinator.kt** - Turns a message into `attempts.count` child tasks, in the project or through a router of their own on a worktree, and stores the summary in the user's task.
- **ProjectRouterFactory.kt** - Builds a project-scoped `CoreApiRouter` from the app-scoped parent, sharing LLM client, config and prompts but with its own `ToolRegistry`.
- **CoreApiRouterBootstrap.kt** - One-shot bootstrap side effects: system tool registration, Ollama concurrency setup, database init, prompt defaults and RAG tool wiring.
- **SystemToolsRegistrar.kt** - Registers system tools (`invoke_subagent`, `delegate_to_strong_model` when a strong model is set, `tasks`, `memory`, `manage_subagent`, `send_message`, `answer_message`) into a `ToolRegistry`.

## `core/api/routers/` - Domain Routers

- **TaskRouter.kt** - CRUD for tasks, status updates, queries; maps Task entity to `TaskResponse` DTO.
- **ChatRouter.kt** - Chat conversations with streaming support (stream callbacks); handles summarization, session titles, message history.
- **AgentRouter.kt** - Agent execution: runs and continues PLAN/AGENT turns via `AgentTurnLoop` (`runTurn` / `continueTurn`) and generates execution summaries.
- **ToolRouter.kt** - Tool registry and permissions management; provides tool catalog and per-mode (plan/agent) availability.
- **PromptsRouter.kt** - System prompts, rules, slash commands CRUD with variable substitution and reset to defaults.
- **ConfigRouter.kt** - Model configuration and visibility; lists models, manages visibility, provider testing.
- **RagRouter.kt** - RAG operations: project indexing, semantic chunking, documentation indexing, similarity search.
- **ApiLogsRouter.kt** - API log management: recent logs, filtering by provider/model/source, statistics.
- **SubtaskRouter.kt** - Subtask CRUD, approval status updates, ordering; maps `Subtask` → `SubtaskResponse`.
- **MultiAgentRouter.kt** - Multi-agent session lifecycle: launch (YAML parse → DB session → parallel agent execution), query, list sessions.
- **ProjectContextRouter.kt** - Project context for UI visualization: builds context, generates runtime/auxiliary prompt previews, maps to response DTOs (~870 LOC).
- **LongTaskRouter.kt** - Long tasks (`/until`, `/goal` with `/long on`, `--until` / `--goal`) and `/attempts`: stores the task's condition and limits, runs a message as one turn or as rounds through `LongTaskRunner` under a process lease, resumes a stopped loop with its next round, and publishes `LongTaskProgress` for the status lines.
- **SnapshotRouter.kt** - File snapshot operations (get, read file content, plan/run restore, delete by task) for rollback of AGENT-mode edits; throws when no project root (no `SnapshotService`).

## `core/config/` - Configuration System

- **ConfigKeys.kt** - Centralized typed configuration registry (70+ `ConfigKey` definitions) covering general settings, limits, models, RAG, providers, UI, tools, security, agent flow. Each key has parser, default, serializer, and optional YAML accessor.
- **ConfigYaml.kt** - Data classes for YAML deserialization with hierarchical config (user + project); includes sanitization for malformed YAML.
- **HierarchicalConfigLoader.kt** - Merges config from multiple sources: built-in defaults > `~/.refio/config.yaml` > `.refio/config.yaml`. 30-second cache.
- **ConfigYamlModel.kt** - Serializable per-section YAML data classes (`GeneralConfig` and the other sections) that make up `ConfigYaml`.
- **ConfigYamlIO.kt** - Load, save and encode/decode operations for `ConfigYaml` (Kaml, non-strict mode).
- **ConfigYamlMerger.kt** - Section-aware merge of user and project config: scalars override, visibility maps concatenate, a project hook list replaces the user's list for the same event, MCP servers dedupe by id.
- **ConfigYamlEmitter.kt** - Pure pretty-printers: commented YAML export for the Settings UI and the fully documented example config.
- **YamlSanitizer.kt** - Fallback fixes applied when the strict YAML parse fails (unescaped backslashes in double-quoted strings, broken legacy list items).
- **RunConfigOverrides.kt** - Parses CLI `--config key=value` and `--config-file` into a validated run-scope override map; fails loud on unknown keys or invalid values.
- **ConfigPrintView.kt** - Renders the resolved config for CLI `--print-config` (override > DB > YAML > default) with secrets redacted and overrides marked.
- **RefioHome.kt** - Resolves the per-user directory (normally `~/.refio`); a one-shot override lets headless runs point at a throwaway directory.
- **ProjectConfigGate.kt** - Filter on the project config file used by both of its readers: drops provider addresses and API keys, `verify.command`, `tools.envPassthrough` and `noEgressEnabled: false`, classifying each by risk (sends data or keys, runs commands, loosens protection).

## `core/db/` - Database Layer

### Tables
- **TasksTable.kt** - Core task tracking with modes (CHAT/PLAN/AGENT), status, execution modes, approval workflow, token/cost aggregation.
- **SubtasksTable.kt** - Steps within task execution plans with approval workflow, LLM metrics, snapshot rollback; FK to TasksTable.
- **ChatMessagesTable.kt** - Conversation history with tool call support, thinking (reasoning), metadata, summarization.
- **SnapshotsTable.kt** - File content snapshots with zlib compression for rollback; stores hash, compressed content, compression ratio; each row belongs to a snapshot group (`group_id`); `absent` marks a file that did not exist before the write, so restoring it deletes the file.
- **SnapshotGroupsTable.kt** - Group of file snapshots taken together before one write operation (one group per tool execution); referenced from `SubtasksTable.snapshotIdBeforeWrite`; `user_message_id` ties the group to the user message whose turn wrote the files (NULL for older groups and for the backups a restore takes).
- **MessageMetrics.kt** - Per-message/step execution metrics (model, provider, tokens, cost, latency, ...) stored as JSON in `ChatMessagesTable.metadata`.
- **ApiLogsTable.kt** - Complete LLM API call history with secret redaction; stores provider, model, endpoint, request/response, tokens, costs.
- **PromptsTable.kt** - System prompts, rules, slash commands with enable/disable toggle; comprehensive prompt type enum.
- **ConfigTable.kt** - Unified configuration with scope-based precedence (APP/PROJECT/TASK); composite primary key.
- **MCPServersTable.kt** - MCP server configs stored as JSON payloads with enable/disable toggle and per-project scoping.
- **RagTables.kt** - RAG system: `IndexFilesTable`, `IndexChunksTable`, `EmbeddingsTable` (vector BLOB), `IndexingProgressTable`, `DocumentationSourcesTable`; stored in each project's own RAG file (see `RagDatabases.kt`), not in the shared database.
- **ProjectAnalysisReportsTable.kt** - Cached project analysis reports with fingerprint checksums for invalidation.
- **AgentTables.kt** - Multi-agent: `AgentSessionsTable`, `AgentInstancesTable`, `AgentEventsTable` (event sourcing with JSON payloads).
- **TaskStateTable.kt** - `task_state`: what a task needs to survive a restart beyond its messages, one row per task: the main agent's plan, the long task's condition, limits and rounds so far, and the pid and start time of the process running it.

### `core/db/migrations/` - Migration System
- **SchemaMigrationsTable.kt** - Tracks executed migration versions.
- **Migration.kt** - Abstract migration interface with version number (strategy pattern).
- **MigrationRunner.kt** - Executes pending migrations in order (orchestrator pattern).
- **SqliteIntrospection.kt** - Raw JDBC helpers `tableExists` / `columnExists` used by migrations to stay idempotent.
- **V2DropAgentEventsSessionFk.kt** - Rebuilds `agent_events` without the foreign key on `session_id` (single-agent runs use the task id as session id).
- **V3RenameSlashCommandToSlashPrompt.kt** - Remaps stored prompt type `SLASH_COMMAND` to `SLASH_PROMPT`.
- **V4SnapshotGroups.kt** - Introduces `snapshot_groups` and rewires snapshot/subtask foreign keys to it, migrating existing snapshots into groups.
- **V5RenameThinkingEnabledToReasoningEffort.kt** - Migrates boolean `general.thinking_enabled` to enum `general.reasoning_effort` (true -> MEDIUM, false -> OFF).
- **V6AddCachedTokensToTasks.kt** - Adds the `cached_tokens` column to `tasks` (cache-read input tokens per task); idempotent.
- **V7SubtaskAgentInstance.kt** - Adds `subtasks.agent_instance_id` (which agent run produced the step, so each run's prompt is built from its own steps) and fills it for older steps from their tool result message; skips when the column exists.
- **V8ConfigAndMcpUniqueness.kt** - Partial unique indexes on `config` and `mcp_servers` rows whose keys include nullable columns, because SQLite treats every NULL as distinct and concurrent writers could insert duplicate APP-scope or global rows.
- **V10SharedToolOutput.kt** - Adds `subtasks.summary_is_result` and clears the copies of a tool's output in `chat_messages.raw_output` and `subtasks.summary`; repositories read `subtasks.result` in their place.
- **V9SnapshotUndoColumns.kt** - Adds `snapshot_groups.user_message_id` and `snapshots.absent` (default false) for undo turn by turn; skips columns already present.
- **V12ApiLogsIndexes.kt** - Migration 12: indexes `api_logs` on `created_at` and on `subtask_id`.
- **V11SessionSearchIndex.kt** - Migration 11: the FTS5 table chat_messages_fts over USER and ASSISTANT messages, kept in step by three triggers; ensureIndex() also runs after table creation for fresh databases, and nothing is created without FTS5.

### `core/db/` - DatabaseFactory
- **RagDatabases.kt** - One SQLite file per project for its RAG index (`<data>/rag/<folder>-<hash>.sqlite`), opened on first use; keeps the shared database the default one for Exposed.
- **RagStoreMigration.kt** - Moves RAG rows an older version kept in the shared database into each project's file, then drops the old tables; safe to repeat.
- **SqliteConnectionPool.kt** - DataSource that keeps a few open connections per SQLite database, sets each up once and returns them clean; never blocks a borrower.
- **SqliteCompaction.kt** - Runs VACUUM at start when a database file is mostly free pages.
- **DatabaseFactory.kt** - Initializes SQLite with WAL mode, pragma settings, connection reuse (`SqliteConnectionPool`), transaction retry logic; creates all tables (singleton factory with eager init).

### `core/db/repositories/` - Repositories
- **TaskRepository.kt** - Full CRUD for tasks with filtering, status updates, metric increments, cursor pagination; `forkTask` copies a task's messages and subtasks into a new task under new ids, keeping their links consistent.
- **SubtaskRepository.kt** - Subtask lifecycle: atomic shift-and-insert for plan reordering, approval workflow, metrics.
- **ChatMessageRepository.kt** - Conversation history: append-only with selective deletion from pivot point for truncation.
- **SnapshotRepository.kt** - Compressed snapshot storage/retrieval with decompression; content-free listing of a task's snapshots; deletes the snapshots of tasks that wrote no file since a given time.
- **SnapshotGroupRepository.kt** - Creates and looks up snapshot groups (the snapshots captured before a single tool execution); lists a task's groups and deletes groups with their snapshots. A group whose snapshots were deleted stays, as the trace that a rewind past it is incomplete.
- **ApiLogRepository.kt** - API call logging with global statistics, filtering, secret redaction on insert.
- **PromptsRepository.kt** - Prompt management: system prompts, rules, commands with type-based queries and enable/disable.
- **ConfigRepository.kt** - Scope-aware configuration with precedence lookup (TASK > PROJECT > APP); handles DB-not-ready gracefully.
- **MCPServerRepository.kt** - MCP config management with JSON serialization and per-project/global scoping.
- **ProjectAnalysisReportRepository.kt** - Upsert for cached reports with checksum-based invalidation.
- **DocumentationRepository.kt** - RAG doc source management with lifecycle (PENDING > INDEXED > FAILED), URL normalization, batch ops.
- **RagRepositories.kt** - Three specialized repos: `IndexFileRepository`, `IndexChunkRepository`, `EmbeddingRepository`, plus `IndexingProgressRepository`.
- **RagRepository.kt** - Unified RAG facade over specialized repos with batch optimization (`getFilesBatch`, `getChunkLocations`, `getChunkContents`).
- **AgentSessionRepository.kt** - Multi-agent session creation and status tracking with project isolation.
- **AgentInstanceRepository.kt** - Individual agent management within sessions with status/result updates and cost tracking.
- **AgentEventSqlRepository.kt** - Event sourcing implementation with Gson serialization and polymorphic deserialization; supports replay.
- **TaskStateRepository.kt** - Reads and writes a task's `task_state` row (plan JSON, long-task settings and run state) and the process lease on it, so a restarted process can tell its own tasks from the ones another process still runs.

## `core/errors/` - Error Handling

- **RefioError.kt** - Sealed class error hierarchy: `LLMTimeout`, `LLMAuthentication`, `LLMRateLimit`, `LLMError`, `ProviderNotConfigured`.
- **LLMErrorMapper.kt** - Maps HTTP status codes and throwables to `RefioError` types; detects auth (401/403), rate limits (429), timeouts.
- **TransientErrorClassifier.kt** - Single decision on whether an LLM failure is transient (bounded retry: 5xx, 529 overloaded, etc.) or terminal; shared by `LLMRetryHandler` and tools that call the LLM directly.
- **NativeToolTemplateError.kt** - Recognises the provider-side failure where the server (e.g. Ollama's chat template, HTTP 500) could not parse the model's tool call.

## `core/debug/` - Run Diagnostics (`run.json`)

- **SessionDebugSnapshot.kt** - Stable, versioned public data contract of one session, emitted as `run.json` for the benchmark/e2e pipeline.
- **SessionDebugExporter.kt** - Builds a `SessionDebugSnapshot` from core repositories by task id and serializes it; backs CLI `--output json`.
- **OllamaPromptStats.kt** - Reads from a stored Ollama response how many input tokens came from the server's cache and how long the prompt took to read; feeds `run.json`.
- **SessionDebugOptions.kt** - `DebugLevel` (MINIMAL/STANDARD/FULL/JUDGE) and the options controlling what the exporter includes.
- **StabilizationGate.kt** - Aggregates per-run e2e verdict records (`results.jsonl`) into pass-rate and failure-mode statistics.
- **ContextOverflowTracker.kt** - Records whether a task's prompt ever exceeded the model's context window (silent truncation counts as a failed run).
- **TurnContextTracker.kt** - Sums over a run what the context builder had to leave out to fit the window (dropped messages, budget, used tokens).
- **TurnFailureMarkerTracker.kt** - Records the first guardrail that aborted a task's turn so failing runs can be classified by cause.
- **TurnFileWriteTracker.kt** - Per-path write records for a turn, including whether the file ended up actually changed.
- **TurnGuardrailStatsTracker.kt** - How much steering a turn needed: nudges, guardian re-entries, worst repetition streak, tool error rate, no-op writes.
- **TurnIterationTracker.kt** - Loop iterations taken versus the allowed ceiling.
- **TurnNativeToolsTracker.kt** - Whether a turn dropped the provider's native tool-calling channel mid-way, and why.
- **TurnStopReason.kt** - Countable reason why the turn loop stopped, exported as `run.json.metrics.stopReason`.
- **TurnVerificationTracker.kt** - Outcome of the deterministic post-turn build/test verification step (ran, result, exit code, attribution).

## `core/llm/` - LLM Abstraction Layer

- **Base.kt** - Core data structures and abstract `BaseLLMAdapter` base class for all LLM adapters; message types, response types, universal parameter normalization.
- **LLMClient.kt** - Unified entry point for all LLM requests; routes to appropriate adapter by provider name (facade pattern); handles token estimation, streaming, error handling. **Also the central writer of LLM stats** - accepts `taskRepository` + `subtaskRepository` and auto-increments `tokens_in` / `tokens_out` / `cost_usd` on the `task` and (when `subtaskId` is supplied) `subtask` rows after every successful call.
- **NativeToolsFallbackTracker.kt** - Persistent set of model ids that failed native function-calling. `bind(configService)` hydrates from `models.native_tools_fallbacks` on startup; every `markFallback()` mirrors back to disk. Provides `unmark(modelId)` and `clear()` for user-driven retry.
- **NativeToolsResolver.kt** - Central decision logic for native vs JSON-in-text tool path. `NativeToolsMode` enum (`AUTO` / `ALWAYS` / `NEVER`); precedence: fallback cache → NEVER → ALWAYS → `ModelDefinition.supportsFunctionCalling`.
- **ToolSchemaSanitizer.kt** - Provider-aware JSON Schema normalization: OpenAI strict-mode compatibility, Anthropic composition-keyword stripping, Gemini single-type coercion + nullable fields.
- **ModelRegistry.kt** - Dynamic model discovery with parallel provider fetching, 5-minute cache, mutex-protected single-flight requests.
- **ModelDefinitions.kt** - Central entry point for all supported models (one field per provider, getDefinition, getProviderDefinitions, syntheticDefinitionFor) plus the ApiEndpointType and ApiFormat enums; the model data itself (pricing, context limits, capabilities, parameter mappings) is in models/.
- **SupportedModels.kt** - Whitelist of supported models per provider; filters dynamically discovered models against tested/approved sets.
- **Pricing.kt** - Cost calculation: queries `ModelDefinitions` for pricing, computes cost = (tokens / 1M) * price.
- **TokenEstimator.kt** - Token counting heuristic (4 chars = 1 token); validates requests against model context limits with fallback chain.
- **JsonExtractor.kt** - Universal JSON extraction from LLM responses (plain JSON, markdown blocks, wrapped content); chain of responsibility with multiple fallback strategies.
- **HttpClientConfig.kt** - HTTP client timeout/retry/rate config; loads from `ConfigService` with fallback defaults.
- **NoEgressViolationException.kt** - Exception thrown when no-egress mode blocks cloud LLM usage; only local providers (Ollama, LM Studio) allowed.
- **ModelWindow.kt** - The single resolver of a model's context window size in tokens; all other code asks it instead of keeping its own table.
- **ProviderToolSupport.kt** - Process-lifetime cache of what the serving provider reports about a model's function-calling support, so unknown local models are not silently treated as tool-less.
- **ReasoningEffort.kt** - User-selectable reasoning strength (OFF/LOW/MEDIUM/HIGH/XHIGH/MAX) and the rule that turns it into a level name the model accepts; replaces the boolean thinking toggle.
- **StreamFinishReason.kt** - Finish-reason values Refio produces itself (e.g. stream ended without its protocol terminator), chosen not to collide with provider values.
- **LLMMessageMapper.kt** - Maps stored tool-result chat messages into `LLMMessage`s with a stable tool header (prefers subtask id over tool call id).

## `core/llm/decision/` - Decision Models

- **DecisionClient.kt** - Client for decision models: models that do not write text but answer typed yes/no questions about a supplied state with a probability per answer.
- **DecisionClientFactory.kt** - Hands out one cached `DecisionClient` per provider and endpoint (each owns an HTTP engine); a changed Ollama endpoint gets a new client.
- **OllamaDecisionClient.kt** - Ollama decision models through `POST /v1/systemone` (they answer `/api/chat` with HTTP 400); shares `OllamaRequestGate` with chat requests so a judge call waits for the main model.
- **OpenAIDecisionClient.kt** - OpenAI Decisions API (`POST /v1/decisions`); a yes/no question is a `predicate`, only input tokens are billed; gated by `NetworkPolicy`.

## `core/llm/models/` - Model Definition Data

- **OpenAIModels.kt** - OpenAI model definitions (the OPENAI_MODELS map).
- **AnthropicModels.kt** - Anthropic model definitions (the ANTHROPIC_MODELS map).
- **GeminiModels.kt** - Google Gemini model definitions (the GEMINI_MODELS map and its context cap).
- **ZaiModels.kt** - Z.AI model definitions (the ZAI_MODELS map).
- **OllamaModels.kt** - Ollama model definitions (the OLLAMA_MODELS map, about 4600 lines, the largest data file).
- **OpenRouterModels.kt** - OpenRouter curated family definitions (the OPENROUTER_MODELS map and the openrouterDef helper).

## `core/llm/streaming/` - Streaming Guardrails

- **StreamGuardrail.kt** - Request-scoped guard that inspects each streamed delta and decides to continue or abort.
- **StreamGuardrails.kt** - Composition of guardrails checked in order on every delta; the first abort wins.
- **RepetitionDetector.kt** - Aborts a stream stuck repeating the same block of text.
- **OutputSizeLimiter.kt** - Hard ceiling on streamed output size against runaway generations.
- **WallClockDeadline.kt** - Independent wall-clock deadline for a streaming response, separate from the HTTP timeout.
- **StreamAbortedException.kt** - `CancellationException` thrown when a guardrail aborts a stream; carries the partial content accumulated so far.

## `core/llm/adapters/` - LLM Provider Adapters

- **AnthropicAdapter.kt** - Claude API: system messages as top-level param (not in messages array), thinking/extended thinking mode, `tool_use` content blocks, SSE streaming.
- **OpenAIAdapter.kt** - GPT models: Chat Completions and Responses API formats; special handling for reasoning models (o1, o3) that don't support streaming/system roles/temperature.
- **OllamaAdapter.kt** - Local Ollama: JSON mode, thinking mode, retry logic for model loading delays (`done_reason="load"`), GPU memory management via `keep_alive`, NDJSON streaming.
- **GeminiAdapter.kt** - Google Gemini: converts to "contents/parts" structure, `system_instruction` param, SSE streaming, function call extraction from parts.
- **OpenRouterAdapter.kt** - Unified API for 100+ models; OpenAI-compatible format; thinking mode for Claude models via OpenRouter.
- **GenericOpenAIAdapter.kt** - Generic OpenAI-compatible adapter for `custom_openai` endpoints and the base of `ZAIAdapter`; supplies per-provider config keys, enforces `api_key` when required, and (for Z.AI) serializes requests through a mutex with retry after HTTP 429.
- **LLMKtorClientFactory.kt** - Shared Ktor `HttpClient` factory for OpenAI-compatible adapters: Gson content negotiation, sanitized logging, streaming-friendly timeouts with an idle (socket) ceiling independent of the total timeout.
- **ZAIUrls.kt** - Known Z.AI base URLs; normalizes legacy endpoints to the current default.
- **OpenAICompatibleAdapter.kt** - Shared OpenAI-compatible base used by OpenRouter / Z.AI / Generic OpenAI / LM Studio. Now wires the native `tools` array via `OpenAICompatibleHelpers.buildOpenAIToolsArray` and parses `tool_calls` responses (streaming + non-streaming) into `nativeToolCalls`.
- **OpenAICompatibleHelpers.kt** - Shared helpers for OpenAI-compatible adapters: `buildOpenAIToolsArray(tools)` (canonical `[{type:function,function:{name,description,parameters}}]` shape, sanitized via `ToolSchemaSanitizer.forOpenAI`), `parseOpenAIToolCalls(rawToolCalls)` (extracts `tool_calls` field into provider-agnostic `NativeToolCall` entries), `addCommonKwargs`, `resolveMaxTokens`.
- **LMStudioAdapter.kt** - LM Studio local server: OpenAI-compatible wrapper; configurable base URL, optional API key; logs unsupported thinking mode.
- **ZAIAdapter.kt** - Thin subclass of `GenericOpenAIAdapter` for the Z.AI provider; inherits rate-limit serialization and streaming.
- **ToolCallContentNormalizer.kt** - Normalizes tool call formats from all providers into unified canonical JSON; includes `OpenAiStreamingToolCallAccumulator` for streaming.
- **ResponsesProtocol.kt** - The Responses protocol for a server that stores nothing: `ResponsesRequest` (history, tools, tool choice and `text.format` as Responses items), `ResponsesDecoder` (one JSON answer or its typed events, checked against each other; text, thinking and tool calls kept apart) and the server-sent events reader. Used by `InfergenicAdapter`; `OpenAIAdapter` has its own.
- **InfergenicAdapter.kt** - Adapter for the local Infergenic daemon: text generation through `/v1/responses` (or `/v1/chat/completions` for a daemon without it and in the `chat_completions` mode) with only the fields the daemon accepts and the context size the user set (`context_tokens`), models, the daemon's own window and tool support from its native /api/v1 routes, error codes mapped to Refio errors, daemon address discovery (setting, INFERGENIC_ADDR, daemon.addr, 127.0.0.1:8737).

## `core/context/` - Context Provider System

- **BaseContextProvider.kt** - Abstract base class for all context providers with optional submenu support (template method pattern).
- **ContextProviderRegistry.kt** - Singleton registry managing all context providers; lazy-initializes via pluggable factory for platform independence (IDE vs CLI).
- **ContextRefSpec.kt** - Parses the CLI `--context-ref` form (`@file:...`, `@folder:...`, `@rules`, provider ids with a query) into a `ContextReference`, mirroring chat-input syntax.

### `core/context/providers/` - IDE-specific Providers

- **CurrentFileContextProvider.kt** - Returns active editor file from IntelliJ `FileEditorManager` with sandbox validation.
- **OpenFilesContextProvider.kt** - Returns the open editor tabs whose path passes `PathSandbox`, each with its full content, after an "Open files count: N" header item.
- **RecentFilesContextProvider.kt** - Returns 15 most recently edited files from `EditorHistoryManager`; submenu support.
- **FileContextProvider.kt** - File picker with search via `FilenameIndex`; sandbox validation.
- **FolderContextProvider.kt** - Directory tree structure with file sizes; 3-level depth, folder search.
- **ClipboardContextProvider.kt** - Reads system clipboard content via Java AWT (lives in `:core`, the rest of this list lives in `:intellij-plugin`).
- **UrlContextProvider.kt** - Fetches web content via Ktor HttpClient; 100KB limit (lives in `:core`).
- **CodebaseContextProvider.kt** - Semantic codebase search via RAG/embeddings; strategy pattern for embedding providers.
- **DocsContextProvider.kt** - Searches indexed documentation via RAG; conditional inline vs RAG based on content size.
- **GrepSearchContextProvider.kt** - Regex/text search via IntelliJ `PsiSearchHelper`; 50 match limit, respects `.aiignore`.
- **GitDiffContextProvider.kt** - Uncommitted changes from IntelliJ `ChangeListManager`; limited to 20 files.
- **GitCommitContextProvider.kt** - Git commit details via ProcessBuilder CLI; supports hash, branch, tag, keyword search.
- **ProblemsContextProvider.kt** - Compilation errors/warnings from `WolfTheProblemSolver`; limited to 20 files.
- **TerminalContextProvider.kt** - Extracts last 200 lines of terminal history using reflection to access JediTermWidget internals.

### `core/context/providers/standalone/` - CLI-compatible Providers

- **StandaloneCodebaseContextProvider.kt** - RAG codebase search without IntelliJ; uses `workspacePath` directly.
- **StandaloneDocsContextProvider.kt** - Documentation search without IntelliJ; simplified RAG initialization.
- **StandaloneFileContextProvider.kt** - File discovery via `Files.walk()` instead of `FilenameIndex`; regex filtering, binary detection.
- **StandaloneFolderContextProvider.kt** - Directory traversal via `Files.walk()`; 5-level depth, hardcoded ignore list.
- **StandaloneGitCommitContextProvider.kt** - Git commit lookup via ProcessBuilder without IDE dependencies.
- **StandaloneGitDiffContextProvider.kt** - Git staged/unstaged/untracked status via CLI; structured diff summary.
- **StandaloneGrepSearchContextProvider.kt** - Regex search via Java `Pattern`; falls back to literal on compile error; binary detection.

### `core/context/mcp/` - Model Context Protocol

- **MCPProtocol.kt** - JSON-RPC 2.0 request/response data classes and MCP method constants (initialize, resources/list, tools/list, tools/call).
- **MCPModels.kt** - Config data classes: `MCPServerConfig`, auth (bearer/OAuth), transport (stdio/HTTP), workflow config.
- **MCPServerPresets.kt** - 17 built-in MCP server presets by category (Documentation, VCS, Database, Search, Filesystem, Communication, Cloud, Memory, DevOps, Development).
- **MCPManager.kt** - Singleton managing MCP server connections per project; loads configs from DB, registers tools and context providers dynamically.
- **MCPConnection.kt** - Connection lifecycle and communication: connect, initialize, refresh resources/tools, call tools; async with request/response tracking.
- **MCPHttpTransport.kt** - Ktor-based HTTP/SSE transport; bearer auth, custom headers, OAuth, env var resolution.
- **MCPStdioTransport.kt** - ProcessBuilder-based stdio transport; process spawning, env setup, non-blocking I/O with separate reader/stderr jobs.
- **MCPContextProvider.kt** - Dynamic context provider wrapping MCP servers; supports resource-based and tool-based exposure with workflow execution.
- **MCPToolWrapper.kt** - Adapts MCP tool definitions as internal `Tool` objects for `ToolRegistry`.
- **MCPToolWorkflowExecutor.kt** - Multi-step workflow execution with input/output mapping and JSON path extraction for variable propagation.
- **MCPTestRunner.kt** - Tests MCP server connections by sending initialize request; transport-agnostic with env/header redaction.
- **MCPToolExposure.kt** - Pure decision whether a connected MCP server contributes agent-callable `mcp_<id>_*` tools (tools enabled, TOOLS exposure mode, advertised capability) and, if not, why.
- **MCPSseFraming.kt** - Line-by-line Server-Sent Events reader used by the HTTP transport (multi-line data, comments, event types).
- **MCPServerConfigFile.kt** - Reads an `MCPServerConfig` from a JSON file for servers declared per run (CLI) instead of stored in the DB; fails loud on invalid files.

## `core/tools/` - Tool System

### Base Architecture
- **base/Tool.kt** - Core `Tool` interface with name, description, `ToolMode` (READ_ONLY/WRITE), `ToolCategory` (DATA_PRODUCING/FILE_MODIFYING/FILE_PRODUCING/EXECUTION/SYSTEM); `ToolResult` data class for standardized responses; `isAvailable` lets a config switch hide a registered tool from the model.
- **base/ToolFactory.kt** - Factory creating and registering tools with dependency injection; separates read-only from write tools.
- **base/ToolRegistry.kt** - Thread-safe `ConcurrentHashMap` registry; lookup by name, filtering by mode, permission-based availability.
- **base/FileTool.kt** - Abstract base for sandboxed file-editing tools: `path` validation, sandbox resolution, and file lock plus re-validation before I/O.
- **base/ToolInternalParams.kt** - Names of internal metadata parameters (`_task_id`, `_mode`, `_iteration`, ...) injected into tool arguments by `TurnToolExecutor`.
- **DiffUtils.kt** - Single source of unified-diff generation, hashing and `ChangeSummary` construction for the write tools.
- **ExactReplacement.kt** - The old-string/new-string replacement of `code_editing`, shared with the diff shown before approval, so both change the same place or refuse alike.
- **LineEndings.kt** - Reconciles LF model strings with CRLF files so exact-match edits (`code_editing`, `multi_edit`) do not miss on Windows checkouts.

### Security
- **CommandRunner.kt** - Seam for running a `run_terminal_command` command somewhere other than a local process (an ACP client's terminal); a runner may decline and leave the command to the local process.
- **PathSandbox.kt** - Restricts all file ops to project root; resolves symlinks via `toRealPath()` for escape attack prevention; defense-in-depth with multiple checkpoints.
- **security/FileLimits.kt** - File operation constraints: 2MB max size, 1000 dir listing limit, 15 search depth, 100 search results, 500 grep results; lists of excluded directories and extensions.
- **security/CommandRule.kt** - Regex-based command validation with `RuleAction` enum (ALLOW/BLOCK/ASK); `CommandRuleMatcher` evaluates rules in priority order (BLOCK > ALLOW > ASK); lazy regex compilation with graceful error handling; default action is ASK.
- **security/RepositoryGitConfig.kt** - Checks repository Git configuration for settings that could run a program during an approved command.
- **security/CommandRuleDefaults.kt** - Default command rules: ~25 BLOCK rules (POSIX and Windows/PowerShell destructive deletes, mkfs, dd, git reset --hard / force push / force clean, package publishing, credential exposure, database destruction, fork bombs), ALLOW rules from a short curated program list plus primitive utilities, ASK rules for risky tools and a catch-all ASK for unknown commands.
- **security/CommandLineParts.kt** - The commands a plain chain (`&&`, `||`, `;`, `|`) joins, so approved prefixes and ALLOW rules vouch for each one; takes off `2>&1`, `/dev/null` and wrappers such as `timeout`; null for a line it cannot read for certain.
- **security/ShellCommandAnalyzer.kt** - Splits a raw command line into every unit a shell would run (chained segments, command substitutions, wrapper payloads like `sh -c` or `xargs`) so anchored BLOCK rules are tested against each of them.
- **security/CommandLimits.kt** - Execution limits for terminal/background commands (default timeout 120s, 200KB output) with `DEFAULT` and `STRICT` presets; also `HeadTailOutputBuffer`, which keeps the first 40% and the last 60% of command output over the limit.
- **FileLockManager.kt** - Coroutine-safe mutual exclusion via `ConcurrentHashMap<String, Mutex>` keyed by normalized paths; `withFileLock(path) { block }`.
- **FileOperations.kt** - Safe file ops with sandbox and snapshot support; SHA-256 hashing for snapshots; `normalizePath()` utility.
- **security/CommandPrefixPolicy.kt** - Command prefixes (lists of words) that let a terminal command run without asking: deriving one from a command, matching, the banned programs and the one-word allowlist, the stored JSON.
- **security/UserCommandBlockRules.kt** - The user's own BLOCK rules for terminal commands: pattern check, stored JSON.

### `core/tools/implementations/` - Read-Only Tools
- **ReadFileTool.kt** - Reads file contents with security validation, 2MB size limit, path normalization; returns size/line count metadata.
- **ReadDirectoryTool.kt** - Lists directory contents with optional recursive traversal (max depth 3); formatted output with type/size/path.
- **FileSearchTool.kt** - Finds files by glob pattern (converted to regex); depth limit 10, result limit 100, offset/limit pagination.
- **PrunedWalk.kt** - Directory walk shared by the search tools that never lists an excluded directory.
- **GrepSearchTool.kt** - Regex text search across files with case sensitivity, glob filtering, 2MB exclusion; formatted as `file:lineNumber: content`.
- **ViewDiffTool.kt** - Compares two files or file vs content using line-by-line diff; unified diff format with add/remove/unchanged counts.
- **WebSearchTool.kt** - Web search via Brave Search, SerpAPI, or DuckDuckGo Instant Answers; configurable provider/API key via `tools.web_search.*` config; returns titles, URLs, snippets.
- **FetchWebpageTool.kt** - Fetches URL, converts HTML to Markdown via Jsoup (strips nav/ads/scripts), processes with weak LLM model using user prompt; 50K char content limit.
- **CodeIntelligenceTool.kt** - IDE-independent code intelligence: `find_usages` (grep), `find_definition` (ctags/grep), `list_symbols` (ctags); works in CLI without IntelliJ PSI.
- **CheckCodeTool.kt** - `check_code`: checks files in three steps (syntax, browser run of HTML pages, project compiler) and reports each as errors, clean or not checked; never calls a file clean that no step checked. Steps live in `core/tools/check/`.
- **MonitorProcessTool.kt** - Reads stdout from a background process by `process_id` (`action="read"`, default) or kills it (`action="stop"`); returns lines and running status; auto-removes processes whose whole tree has finished.
- **AskUserTool.kt** - Asks user a question with optional predefined choices; suspends agent loop via `UserQuestionService`; 10-minute timeout.
- **SleepTool.kt** - Pauses agent execution for up to 30 seconds; uses coroutine `delay()`.
- **FindUsagesTool.kt** - `find_usages`: lists every location where a symbol is used; engine injected (IDE find-usages in the plugin, text search otherwise).
- **RagSearchTool.kt** - `rag_search`: on-demand semantic search over the project's RAG index, as an alternative to automatic RAG injection.
- **ThinkTool.kt** - `think`: no-op reasoning slot where the model writes down its reasoning between tool calls.

### Code Checking (`core/tools/check/`)

- **CheckModels.kt** - `CheckStatus` (ERRORS, CLEAN, NOT_CHECKED), `CodeProblem`, `CheckStepResult`.
- **SyntaxChecker.kt** - In-process syntax check with tree-sitter for JS, TS, CSS, HTML (with inline scripts and styles in page line numbers), Java, C, C++, Rust, Go, Python; no Kotlin grammar (too many false errors).
- **BrowserPageChecker.kt** - Runs an HTML page in the installed Chrome, Edge or Chromium over the DevTools protocol, served from a made-up origin by request interception; presses keys, clicks, and reports uncaught exceptions, `console.error` and failed loads. `BrowserLocator` finds the browser (`REFIO_BROWSER` first).
- **ToolchainChecker.kt** - Picks and runs the compiler or build for the files (Gradle, Maven, Cargo, go vet, tsc, gcc/g++, javac, kotlinc, rustc, node --check, py_compile) through the agent's shell; verdict from the exit code.

### `core/tools/implementations/` - Write Tools
- **CreateNewFileTool.kt** - Creates files with content validation, size limits, file lock; hard-fails if the file already exists; auto-creates parent dirs.
- **RenameSymbolTool.kt** - `rename_symbol`: renames a symbol across the project in one call via an injected `StructuralRefactorer` (IDE refactoring in the plugin, text fallback elsewhere).
- **LlmCallTool.kt** - `llm_call`: raw single-turn LLM call (no tools, history or project context) for classification/transformation; can read a file into the prompt and save the response to a file.
- **CodeEditingTool.kt** - Search-and-replace editing; validates old_string exists and is unique (unless `replace_all=true`); generates unified diff.
- **MultiEditTool.kt** - Atomic multi-file search-and-replace; validates all edits before applying any; per-edit error messages.
- **MultiLineEditorTool.kt** - LLM-assisted editor for 3-10 code locations (~$0.02 cost); parses JSON edits with `EditChange`, validates bounds/overlaps, applies in reverse order; LCS diff generation; streaming support.
- **AdvanceCodeEditingTool.kt** - Full file regeneration via LLM (~$0.06 cost); extracts code from markdown fences; LCS diff; temperature 0.2; streaming support.
- **RunTerminalCommandTool.kt** - Shell execution with CommandRule-based validation (ALLOW/BLOCK/ASK); legacy whitelist fallback; 120s timeout, 200KB output limit; async I/O to prevent deadlocks; cross-platform shell selection; hands the command to an injected `CommandRunner` when one takes it.
- **HttpRequestTool.kt** - HTTP requests (GET/POST/PUT/DELETE) with optional `save_to_file` for large responses; 5MB response limit, 60s timeout; auto-detects format (CSV, JSON, text) for saved files; header filtering for relevant response headers.
- **RunCodeTool.kt** - Inline code execution for Python, JavaScript, and Kotlin Script; 120s timeout; sandbox via temporary files; captures stdout/stderr; OFF by default (requires explicit enabling).
- **RunProcessBackgroundTool.kt** - Starts shell command in background via `ProcessManager`; returns `process_id` immediately; CommandRule security validation; for long-running builds/dev servers.

### `core/tools/implementations/` - Subagent Integration
- **InvokeSubagentTool.kt** - Enables agent-to-subagent delegation; validates availability, detects recursion; builds `TurnRequest` with overrides for system prompt, tools, depth.
- **DelegateToStrongModelTool.kt** - `delegate_to_strong_model`: hands a hard sub-problem to the configured strong model, single-shot or as a bounded tool loop.
- **ManageSubagentTool.kt** - `manage_subagent`: creates, updates and deletes subagent definitions at runtime (temporary in memory or saved to `.refio/agents/`).
- **SendMessageTool.kt** - `send_message`: sends a message to the parent orchestrator or another agent; a question suspends the turn until a response arrives.
- **AnswerMessageTool.kt** - `answer_message`: replies to a pending request addressed to this agent, validated against its inbox so responses cannot be forged.

### `core/tools/implementations/` - System Tools
- **TasksTool.kt** - `tasks`: creates and updates the agent's numbered execution plan (plan / update step status / list).
- **MemoryTool.kt** - `memory`: shared working memory (write, read, list facts) and retrieval of a previous tool call's full raw output by subtask id.
- **ProjectMemoryTool.kt** - `project_memory` (WRITE, AGENT only): reads, appends to and removes lines from the project or user memory file that later sessions see in their prompt.
- **BatchTool.kt** - `batch` (read-only, `tools.batch_enabled`): name, description, schema, step parsing and `${N}` substitution for a list of up to 10 tool calls; the steps themselves are run by `TurnToolExecutor`, each through the normal approval and permission path.
- **SkillTool.kt** - `skill` (read-only): loads a skill by name and returns its instructions, its directory and the files next to `SKILL.md`; an unknown name lists the available ones.
- **SessionSearchTool.kt** - Read-only session_search tool: searches earlier sessions of the calling session's project, leaving the calling session out.

### Structural Refactoring (`core/tools/refactor/`)
- **StructuralRefactorer.kt** - Engine interface for rename and find-usages plus `RenameResult`; implemented by the text fallback here and by PSI in the plugin.
- **TextStructuralRefactorer.kt** - Text-based fallback: identifier-boundary-aware search/replace across project files through the same lock and sandbox path as the editing tools.

## `core/services/` - Core Services

- **ProcessManager.kt** - Manages long-running background processes; `start(command, workingDir)` returns `ManagedProcess` with `processId`; `readOutput()` non-blocking line reader; `stop()`/`close()` destroy the whole process tree (self-backgrounded children included); cross-platform shell wrapping (cmd.exe/sh).
- **ProcessTreeTracker.kt** - Retains handles of a process's descendants while it runs, so a child that backgrounds itself and reparents away can still be killed; shared by `ProcessManager` and `RunTerminalCommandTool`.
- **AgentTurnLoop.kt** - Thin facade (~490 lines) for the self-directing PLAN/AGENT tool loop; keeps the `runTurn` / `continueTurn` / `turnState` / `lastPromptSnapshot` surface byte-stable and delegates the loop body to `turn/TurnExecutor.kt`.
- **TurnLoopConfig.kt** - Configuration for AgentTurnLoop with factory methods for PLAN and AGENT presets (200 iterations each); includes parallel read-only tools, snapshots, retry config, working memory and budget guards.
- **ChatService.kt** - Chat interactions with auto-optimization (conversation summarization on token threshold); builds project context via ContextService.
- **AgentPlanService.kt** - In-memory registry of agent execution plans per task and agent (steps with PENDING/IN_PROGRESS/COMPLETED/FAILED/SKIPPED); backs the `tasks` tool and the plan prompt section.
- **ContextService.kt** - Central context orchestrator (~1170 LOC): delegates to sub-services for MCP resources, context reference resolution, project summarization, conversation building, task extraction and project instructions; budget-aware compression.
- **ConversationSummaryService.kt** - LLM-based conversation summaries; tracks summary metadata (count, indices, timestamps) to avoid re-summarizing.
- **ConfigService.kt** - Configuration facade (~340 LOC): defaults < user YAML (APP) < project YAML (PROJECT) < stored settings (TASK > PROJECT > APP) < run-scope CLI overrides; delegates lookup, bootstrap, YAML import/export and model selection to the helpers below; callers use `getTyped(ConfigKeys.XXX)`.
- **ConfigResolver.kt** - Pure lookup/write layer: hierarchy resolution (TASK > PROJECT > APP > YAML > default), run-scope overrides, cache and invalidation.
- **ConfigCache.kt** - Small TTL cache (60s default) for resolved config values used by `ConfigService`.
- **ConfigDefaultsInitializer.kt** - One-shot startup contract: seed built-in defaults, merge user YAML for missing keys, forced reload from YAML, materialize the project config file into PROJECT scope.
- **ConfigYamlApplier.kt** - Writes a parsed `ConfigYaml` into the APP-scoped store, in overwrite (explicit reload) or load-if-missing (startup) mode.
- **ConfigYamlBuilder.kt** - Builds a `ConfigYaml` snapshot from current DB values for YAML export.
- **ConfigValidator.kt** - Runs every `ConfigKey` validator against the resolved value at startup and after reload; fails loud with `InvalidConfigException`.
- **ConfigKeys.kt** - UI helper that splits full config keys (e.g. `limits.api_call_timeout`) into section and key for settings panels (the typed key registry lives in `core/config/ConfigKeys.kt`).
- **ContextBudgetResolver.kt** - Translates raw config values (per-section overrides, compact-prompt detection, provider context sizes) into a `ContextBudget` snapshot.
- **ModelPresets.kt** - `ModelPreset` (built-in model presets plus `models.presets` from config.yaml; a preset fills the model slots only) and `ModelVisibilityDefaults` (whether a model with no saved choice is offered in the pickers); shared by the IDE and TUI settings.
- **ModelSelectionService.kt** - Model-slot resolution (default, strong, weak, embedding, per mode), slot writers, dropdown visibility and `provider/model` / `inherit` parsing helpers.
- **PromptsService.kt** - Prompt templates with `{{variable}}` substitution for CHAT/PLAN/AGENT modes; manages user-defined rules and commands.
- **ToolExecutor.kt** - Sequential tool execution with validation, error handling, streaming for code generation tools; snapshot creation.
- **ToolPermissionsService.kt** - 3-level tool permissions (ON/ASK/OFF) per mode (PLAN=read-only, AGENT=read-write) with smart defaults; `run_terminal_command`=ASK in AGENT, `run_code`=OFF by default; task-level overrides via ConfigRouter; `filterAvailableTools()` includes ASK tools.
- **ToolResultSummarizer.kt** - Skips short results, groups file listings, uses the shared diagnostic preview for command output and optionally summarizes other long results with the weak model.
- **ToolResultData.kt** - DTO for tool result with summarization info (content, isSummarized, rawOutput, metadata, filesChanged, the steps of a `batch` call).
- **SnapshotService.kt** - File versioning and rollback with compression, SHA-256 hashing, snapshot grouping by subtask; records a file that does not exist yet as absent (restore deletes it); tags groups with the turn's user message; keeps N most recent and drops the groups pruning empties.
- **SessionUndoService.kt** - Undo turn by turn: the timeline of a task's user turns with the files each changed (created / edited), the plan and the restore of the files to before a turn (current state backed up first), and removing the restore points and steps of rewound turns. Writes by terminal commands are not covered.
- **TaskVerifier.kt** - Optional LLM-based task completion verification; strategy pattern with `NoopTaskVerifier` and `LlmTaskVerifier`.
- **TokenEstimator.kt** - `PromptTokenEstimator`: estimates prompt token count (3.5 chars/token base, the shared ratio for all estimators) with code/JSON overhead and provider-specific multipliers; used on the compaction path.
- **TokenRatioCalibrator.kt** - Closed-loop per-model chars/token calibration (EMA) from real input-token counts reported by the adapters.
- **PromptCache.kt** - Caffeine cache for static prompt components (5-minute TTL matching Anthropic cache lifetime); invalidation on config changes.
- **ProjectAnalyzerService.kt** - Analyzes project structure/technologies with in-memory caching (10-min TTL); invalidates on file modification; mutex-protected.
- **ProjectArchitectureDetector.kt** - Detects architectural patterns, entry points and top-level modules from the project file tree.
- **ProjectDependencyParsers.kt** - Parsers for manifest files (requirements.txt, package.json, Gradle/Maven, CMakeLists.txt, vcpkg.json) used by project analysis.
- **ProjectDomainScorer.kt** - Scores the file tree against known domains (programming, documentation, creative, research, business, educational) and picks the primary one.
- **ProjectLanguageAnalyzers.kt** - Per-language source analyzers (Kotlin, Java, Python, JavaScript, TypeScript, HTML, CSS) plus doc-comment and signature extraction for project analysis.
- **RagIndexingService.kt** - RAG indexing: scans project files, detects changes via checksums, creates semantic chunks; multi-language support.
- **ChunkingStrategy.kt** - `ChunkingStrategy` interface with `DefaultChunkingStrategy` (line-based) and `SemanticChunkingStrategy`; mode chosen from config.
- **RagDispatchers.kt** - Dedicated bounded thread pool for background RAG indexing/embedding so it never starves the interactive IO pool.
- **RagSearchService.kt** - Semantic search with cosine similarity, BM25 scoring, content type filtering, hybrid search, top-K ranking.
- **RagEmbeddingService.kt** - Generates/stores embeddings with batch processing, error recovery; multiple providers (OpenAI, Ollama); vector serialization.
- **EmbeddingProvider.kt** - Interface and implementations (`OpenAIEmbeddingProvider`, `OllamaEmbeddingProvider`, `OpenAICompatibleEmbeddingProvider` for a self-hosted `/embeddings` endpoint) for vector embeddings; batch processing, circuit breaker integration, `NetworkPolicy` egress gate.
- **EmbeddingCircuitBreaker.kt** - Circuit breaker (CLOSED/OPEN/HALF_OPEN) for embedding providers; prevents UI freezing from repeated failures.
- **LLMRetryHandler.kt** - Exponential backoff retry for LLM API calls; does NOT retry cancellations, auth errors, or invalid requests.
- **OllamaRequestGate.kt** - Semaphore-based rate limiting for Ollama (default 1 concurrent request per endpoint).
- **ProviderRequestGate.kt** - Per-provider semaphore capping simultaneous outbound LLM requests (e.g. parallel subagents on OpenRouter); composes with the 429 retry.
- **DocumentFetcher.kt** - HTML fetcher with optional JS rendering via HtmlUnit; configurable timeouts; a page that cannot be read comes back with the reason.
- **DocumentationIndexingService.kt** - Web crawling and local file indexing; depth-limited, same-domain following, robots.txt respect, Flow-based progress. A source whose start page or folder cannot be read ends as FAILED and keeps its old index.
- **PendingUserMessageQueue.kt** - Handles mid-execution user input (messages sent while agent is running); saves to ChatMessageRepository with `"mid_execution_input"` metadata; `enqueue()` is non-blocking, `consumePending()` called between AgentTurnLoop iterations; enables user feedback/correction without explicit approve/reject dialog.
- **WorkingMemoryIntegration.kt** - Builds relevance-filtered working-memory sections for prompts from `WorkingMemoryService`.
- **SessionStatsCalculator.kt** - Aggregate session stats (duration, generation time, tokens, cost) from the message list, preferring session-row totals.
- **DocumentReadService.kt** - Reads PDF text via PDFBox, inline for small documents or by page range for large ones.
- **ImagePreparationService.kt** - Validates and downsizes images (PNG/JPEG/GIF/WebP, 5MB, 2048px) into base64 for multimodal requests.
- **CommandRulesService.kt** - One project's approved command prefixes, the user's BLOCK rules and the proposals from history; the gate the approval queue reads.
- **CommandRuleSuggester.kt** - Proposes command prefixes from the terminal commands a person approved in a project (3 in 90 days, masked examples).
- **SessionSearchService.kt** - Finds messages of earlier sessions of a project by words (FTS5 ranked by bm25 then date, a LIKE scan without the index), at most 10 hits with snippets, and formats them for the tool and the TUI.

### `core/services/` subpackages
- **attempts/AttemptsCommand.kt** - Parses `/attempts` (count, `off`, `worktree` / `sequential`, `parallel N`) the same way for the TUI and the IDE.
- **attempts/AttemptIsolation.kt** - Contract that keeps the attempts of one message apart (prepare, collect, apply, cleanup) and the change one attempt made.
- **attempts/GitWorktreeIsolation.kt** - Runs each attempt in its own git worktree started from `HEAD` plus the user's uncommitted and untracked files; applies the chosen diff with `git apply`.
- **attempts/SequentialCopyIsolation.kt** - Runs attempts one after another in the project, copying the files aside first and putting them back after each attempt.
- **attempts/AttemptJudging.kt** - The two model calls of attempts: a different route per attempt, and a comparator that reads all diffs side by side and picks one.
- **attempts/AttemptsRunner.kt** - Runs one message as N attempts, falls back to the next isolation when one cannot be set up, applies the chosen attempt and writes the summary.
- **memory/ProjectMemoryStore.kt** - The two memory files (`<project>/.refio/memory.md`, `memory.md` in the Refio home): read from disk every time, appended to and pruned under a per-file lock; `describe()` feeds `/memory`.
- **longtask/LongTaskSpec.kt** - A task that runs turn after turn until a condition holds (`until` command exits 0, or the judge finds the goal met), with its round and time limits; also the run state (`LongTaskState`, `RoundRecord`).
- **longtask/LongTaskRunner.kt** - Runs the rounds of a long task: one turn, then the check, then the stop rules (condition met, limits, rounds without progress); `TurnRunner` and `LongTaskListener` are its seams to the router and the status lines.
- **longtask/LongTaskCommand.kt** - Parses `/until` and `/long` (on, off, status, rounds N, hours H) the same way for the TUI and the IDE.
- **longtask/LongTaskPrompts.kt** - The messages that start each round: the original request, the open plan steps and what the last check failed on.
- **longtask/RoundCheck.kt** - End-of-round check: runs the `until` command in the project (exit code, error lines, output tail) or reads the judge's goal verdict.
- **longtask/RoundProgress.kt** - Whether a round moved the task forward (a file written, more plan steps done, fewer error lines), which decides when a stuck loop gives up.
- **longtask/DefaultRoundFacts.kt** - `RoundFacts` read from the task's tool steps and plan: `filesWritten` counts successful write steps since a time, `planSteps` returns the plan; `afterRound` prunes old snapshots.
- **longtask/LongTaskStateCodec.kt** - Maps a `LongTaskState` to the run columns of the task's `task_state` row and back.
- **longtask/LongTaskStatusLine.kt** - One-line state of a running long task (round, time used, condition, last check) shown under the prompt in the TUI and the IDE.
- **longtask/ProgressFileWriter.kt** - Rewrites `.refio/progress.md` in the project after every round (goal, rounds so far, open plan steps), replacing the file in one move.
- **longtask/RoundLedger.kt** - What a long task remembers between rounds: the `Tried:` / `Ruled out:` note of each round and the failure that keeps coming back.
- **maintenance/TaskReconciler.kt** - At start, repairs tasks a stopped process left running (closed IDE, Ctrl+C, crash): task INCOMPLETE, long-task loop INTERRUPTED, running steps CANCELED, a result for every interrupted tool call; tasks whose owner still runs are left alone.
- **maintenance/TaskLease.kt** - Which process works on which task (pid plus start time, so a reused pid is not taken for the owner); `LeaseStore` is backed by `task_state`.
- **maintenance/LogRetentionService.kt** - Deletes API call logs, agent events and rolled CLI log files older than the retention period, and all file snapshots of a task once its last write is older than that.
- **execution/unified/ExecutionEventListener.kt** - Listener interface for step execution events so UIs can react without coupling to execution logic.
- **execution/unified/ExecutionModels.kt** - Step plan models (`StepPlan`, `ToolPlan`) returned by the prepare phase.
- **hooks/HookService.kt** - Runs the configured hooks of an event (filtered by `modes` and `match`, prepared once per config), builds the stdin JSON and `REFIO_*` environment, turns a run into allow / block / failure and applies `on_failure`; tells the user once per hook and turn that a hook failed; `notify` reaches the turn listener's `onHookNotice`.
- **hooks/HookExecutor.kt** - Runs a hook shell command in the project root with the payload on stdin, shell-quoting `{key}` values, with a cancellable wait; kills the command and its child processes on timeout or cancel; keeps 64 KB per output stream.
- **logging/CoreLogger.kt** - Platform-agnostic logger for core services that logs only to kotlin-logging, never to the plugin UI.
- **monitoring/GlobalMetrics.kt** - Process-wide singleton tracking operations across all sessions (per-agent totals used by the plugin's agent views).
- **monitoring/ModelUsageStats.kt** - Aggregated per-model LLM usage (calls, tokens, cost, latency) fed by the turn loop for the Debug panel.
- **monitoring/ToolUsageStats.kt** - Aggregated per-tool usage and failures fed by the turn loop for the Debug panel.
- **monitoring/SystemMonitor.kt** - CPU and memory usage monitor singleton.
- **orchestration/UserInteraction.kt** - Lets the orchestrator ask the user a question during execution, wait for the answer and resume.
- **rag/BM25Scorer.kt** - Okapi BM25 keyword scoring that complements embedding similarity in hybrid RAG search.
- **rag/RagSearchConfig.kt** - RAG search settings (similarity threshold, top-K, content type, timeout, hybrid search).

## `core/services/turn/` - AgentTurnLoop Sub-Components

- **TurnExecutor.kt** - Thin coordinator of the PLAN/AGENT turn loop (plus the two UI-observed StateFlows); runs each iteration through `TurnIterationRunner` and hands a reply without tool calls to `TurnCompletionPipeline`.
- **TurnIterationRunner.kt** - One iteration of the loop: builds the prompt, calls the model (with native-to-JSON fallbacks), handles refusals and empty replies, extracts and runs tool batches with guardrails and nudges; retries a reply cut at the output cap.
- **TurnCompletionPipeline.kt** - The no-tool-calls branch: mid-turn user messages, repetition guards, format retries, completion guardians, post-turn verification with a bounded repair loop, finalization and saving the answer.
- **TurnLoopState.kt** - Mutable per-turn state shared by the runner and the pipeline (`IterationOutcome`, soft-nudge counters, guardian state).
- **TurnBudgetStatus.kt** - The turn's budget as the model sees it: iterations and minutes used and left, with a warning at half, four fifths and nineteen twentieths of the nearer limit.
- **ChangedFiles.kt** - Files a turn's tools reported changing, in order, including writes by subagents the turn started.
- **CostBudgets.kt** - Links the attempt tasks of one message to the user's task, so all attempts spend from one cost limit.
- **GoalVerdicts.kt** - Last verdict of the end-of-turn judge on a task's `/goal`, kept until a long task reads it after the round.
- **HarnessMessageTypes.kt** - Types of the SYSTEM rows the harness writes to steer the agent; such a row is sent to the model as a user message prefixed with `[harness]`.
- **HandoffNoteWriter.kt** - Best effort: once a turn stops on a limit or a guardrail, asks the model what is done and what is left and stores the answer as a harness row the next turn sees; the question is appended to the turn's last request so a server that caches prompt prefixes reads only the question.
- **DecisionNextSpeakerJudge.kt** - "Is the agent really done?" answered by a decision model with three narrow yes/no questions instead of a chat-model judge.
- **SubagentConcurrencyPolicy.kt** - Whether subagents asked for in one reply may run at once: writing subagents in AGENT mode run one after another, and on Ollama only when the endpoint has more than one slot.
- **TurnPromptBuilder.kt** - Builds system and user prompts for each turn; assembles context, tools, working memory.
- **TurnToolExecutor.kt** - Executes tool calls from LLM responses; parallel execution for read-only tools; runs the steps of a `batch` call one by one through the same path, and returns them in `ToolResultData.batchSteps` so the turn counts their tools and changed files.
- **ToolCallParser.kt** - Parses tool call JSON from LLM responses; handles multiple formats and streaming accumulation.
- **TurnLLMCaller.kt** - Calls LLM with retry and streaming support; handles provider-specific quirks.
- **TurnResponseProcessor.kt** - Processes LLM response into tool calls, text, and thinking segments.
- **TurnGuardrails.kt** - Safety checks: iteration limits, infinite loop detection, token budget enforcement.
- **TurnFinalizer.kt** - Finalizes turn: saves messages, updates metrics, handles completion.
- **TurnJsonUtils.kt** - JSON parsing utilities for tool call arguments.
- **TurnSubagentValidator.kt** - Validates subagent invocation requests.
- **TurnUserMessage.kt** - Coroutine context element carrying the user message a running turn answers, so snapshots of its writes (also by nested subagents) are tagged with it.
- **TurnEventListener.kt** - Event listener interface for turn lifecycle events, including `onHookNotice` for messages from `notify` hooks.
- **TurnPrompt.kt** - The single prompt shape passed from `TurnPromptBuilder` to `TurnLLMCaller` (system prompt with cacheable prefix length, messages).
- **TurnState.kt** - Observable turn phase (`TurnPhase`: idle, building prompt, calling model, executing tools, ...) exposed to the UI via StateFlow.
- **PromptSnapshot.kt** - Record of which context sections entered the prompt, with token counts and drop reasons; feeds the Context Inspector.
- **PromptSectionProvider.kt** - Functional interface for one logical section of the system prompt (returns null to omit it).
- **AgentPlansSectionProvider.kt** - Injects agent execution plans into the prompt; the orchestrator sees all plans, a subagent only its own.
- **providers/IterationInfoPromptProvider.kt** - Prompt section with the current iteration and remaining loop budget warnings.
- **providers/SystemEnvironmentPromptProvider.kt** - `<system_environment>` prompt block: OS, shell, path separator, working directory and which common CLI tools are on PATH.
- **providers/ToolContractPromptProvider.kt** - Tool contract prompt section (none in CHAT; mode- and profile-filtered descriptions in PLAN/AGENT).
- **providers/WorkingMemoryPromptProvider.kt** - Working memory prompt section.
- **providers/MemoryPromptProvider.kt** - `<PROJECT_MEMORY>` prompt block with both memory files, read every turn, each capped at `memory.max_chars` keeping its newest end.
- **providers/SkillsPromptProvider.kt** - `<SKILLS>` prompt block listing skill names and descriptions (capped) and telling the model to load one with the `skill` tool.
- **NativeToolsPrompt.kt** - Replacement text for the `{{tool_descriptions}}` placeholder when tool schemas are sent through the native function-calling API.
- **ToolCallExtractor.kt** - Extracts tool calls from a response across strategies (native, JSON envelope, legacy formats, labeled-line recovery) and records which strategy produced each call.
- **LLMResponseRecovery.kt** - Pure classification of recovery paths for an empty-content response in JSON-in-text mode (e.g. envelope landed in thinking) and the bounded nudge policy.
- **TurnCompletionGuardian.kt** - Before-finish hook that lets a turn finish (`Pass`) or re-enters the loop with a SYSTEM nudge (`Reenter`).
- **HookTurnEndGuardian.kt** - Completion guardian that runs the `before_turn_end` hooks and sends the agent back to work with the hook's reason when one blocks, within the registry's re-entry limit.
- **NextSpeakerJudgeGuardian.kt** - LLM judge guardian ("is the agent really done?") for PLAN/AGENT that catches turns which announce intent without calling a tool or abandon the request.
- **TurnGuardianState.kt** - Explicit, loggable state of guardian re-entries (count, candidate final response, tools used at last re-entry).
- **TurnDeliverable.kt** - Shared predicate whether a turn already produced a deliverable, deciding FAILURE vs SUCCESS at stall/abort points.
- **TurnVerifier.kt** - Deterministic post-turn verification: runs the project build/test command and reports the result.
- **CostLimitGuard.kt** - Pure per-session cost budget check (`--max-cost` / `agent.max_cost_usd`) evaluated at the top of each iteration.
- **TurnBudgetGuard.kt** - Pure per-turn wall-clock budget check (`agent.max_turn_minutes`), the brake that also works for free local models.
- **AutoApprover.kt** - Pure decision for headless `--auto-approve <regex>`: a match of every command from its program name on approves, anything else is denied immediately (fail-closed).
- **FileDeleteDenialHint.kt** - Extra guidance attached to a denied in-project file delete, pointing the model to rewrite the file in place.
- **ApprovalText.kt** - The text of a tool call shown before approval: every argument in full, hidden and direction-changing characters as codes.
- **ProposedChange.kt** - The concrete file change (full contents or unified diff) attached to an approval request so the user can review it before the write.
- **SubagentInstanceId.kt** - Resolves the agent-instance id stored on every chat row of a turn, isolating a subagent's history from the parent thread.
- **ToolBatchSummary.kt** - Short human-readable labels for batches of tool calls, shown in the chat UI instead of verbose results.
- **CommandRuleApproval.kt** - Applies terminal rules to a command line and its individual commands before deciding whether approval is needed.
- **ReviewSession.kt** - Tracks edit review decisions and validates the file version against the recorded changes.
- **ToolProfile.kt** - Records timing for the phases of a tool call.
- **TurnActivity.kt** - Tracks tool activity for the active turn.
- **TurnPause.kt** - Coordinates pausing and resuming between iterations.
- **ToolApprovalService.kt** - Manages user approval flow for tools with `PermissionLevel.ASK`; `ApprovalDecision` sealed class (Approved/Trusted/Rejected/NotPermitted); session trust rules via `ConcurrentHashMap` with regex pattern matching; 5-minute approval timeout; `pendingRequests` StateFlow for UI observation.
- **UserQuestionService.kt** - Suspends agent loop while waiting for user answer; `AskUserRequest` with requestId/taskId/question/options; `Listener` interface for UI; `resolve()`/`cancel()` from UI; `CompletableDeferred` + 10-min timeout; same pattern as `ToolApprovalService`.
- **ToolRejectedException.kt** - Exception thrown when user rejects tool execution; caught in AgentTurnLoop to record rejection, set `TurnResult(rejectedByUser=true)`, and break the loop returning control to user prompt.
- **CancelSource.kt** - `CancelSource` (USER, CLIENT, SHUTDOWN, UNKNOWN) and `TurnCancelledException`, which say who stopped a turn; `CancelSource.of` reads it from an exception or from the global cancellation flag.
- **CommandPrefixGate.kt** - Interface through which ToolApprovalService reads and saves the project's approved command prefixes.
- **TurnEndHook.kt** - Fires the `on_turn_end` hooks exactly once around a started turn, with its stop reason (`EXCEPTION` on an error, `CANCELLED` with who cancelled).
- **WrapperScriptLauncher.kt** - Runs a project wrapper script (`./gradlew`, `./mvnw`) through `sh` when it has no exec bit; used by post-turn verification and the toolchain check.

## `core/services/context/` - Context Building Helpers & Extracted Sub-Services

**Extracted from ContextService (Phase 2 refactor):**
- **ContextFormatter.kt** - Builds the individual prompt context sections (project overview, instructions, dependencies, current task, subtasks, budgeted conversation history, recent work, MCP resources, per-language analysis); ~1050 LOC.
- **ContextPruner.kt** - Context budget resolution and section pruning/truncation.
- **PromptSectionTokenReport.kt** - Parses the XML-tagged sections of a generated prompt into per-section token estimates for the UI breakdown.
- **ToolOutputFormatting.kt** - Resolves the tool preview limit and selects verbatim excerpts for conversation history, fallback prompts, batches and command diagnostics in recent work.
- **McpContextLoader.kt** - MCP resource loading with TTL cache (`ConcurrentHashMap`); tool output formatting.
- **ContextReferenceResolver.kt** - Resolves @mentions to content: provider dispatch, legacy type handlers, deduplication, file analysis summaries.
- **ProjectContextSummarizer.kt** - Compact project summaries: architecture, key components, patterns, navigation map.
- **ConversationContextBuilder.kt** - Conversation history filtering: meaningful messages, summary slicing, tool envelope detection.
- **ConversationImages.kt** - Images attached to user messages: stored as paths in the message metadata, sent as image parts for the newest `images.max_in_history`, as `[image: <path>]` lines otherwise or for a model without vision; saves pasted and ACP images to `.refio/images/`.
- **TaskContextExtractor.kt** - Task/subtask data extraction: executed steps, user requirements, result parsing, file change summaries.

**Infrastructure:**
- **ContextBudget.kt** - Token budget allocation per context section; `forContextSize()` factory with configurable ratios and overrides.
- **ContextSection.kt** - Enum of context sections (PROJECT_OVERVIEW, CURRENT_TASK, RAG_FRAGMENTS, CONVERSATION, RECENT_WORK, etc.).
- **ContextTokenEstimator.kt** - Token estimation heuristic (`text.length / 4`); used for budget enforcement.
- **WorkingMemoryService.kt** - Per-task working memory: key-value facts with importance scoring, LRU eviction, iteration tracking.
- **ProjectInstructionsLoader.kt** - Loads project instructions from `AGENTS.md`, `.refio/agent.md`, `.refio/rules/*.md` with glob-based activation.
- **ToolResultCompression.kt** - Multi-level compression for tool results (FULL/DETAILED/SUMMARY); accepts optional `subtaskId` and forwards it to `DiffCompressor`; HTML-noise stripping for `<style>`/`<script>` blocks; safe head+tail truncation for sub-200-char budgets.
- **DiffCompressor.kt** - Content-aware diff body elision applied inside ` ```diff ` fences. Three paths: small diff passes through; pure-create keeps headers + 15-line head + 8-line tail with `memory(get_subtask_output, subtask_id="…")` recovery hint (literal id when supplied); large mixed preserves every `+`/`-` line and elides context (1 line per hunk run). Idempotent.
- **CompressionLevel.kt** - Enum for compression levels.
- **FileListingCompression.kt** - Deterministic structural compression of directory listings (per-directory counts plus sample names) instead of an LLM summary.
- **SearchResultCompression.kt** - Deterministic compression of search hit lists (grouped by file, a few hits per file, omitted counts stated) instead of an LLM summary.

## `core/services/analysis/` - Code Analysis

- **LanguageAnalyzer.kt** - Interface for language analyzers; abstract `ExtensionLanguageAnalyzer` with parsing utilities; fallback `GenericLanguageAnalyzer`.
- **FileAnalysisModels.kt** - Data classes: `FileAnalysis`, `CodeElements`, `ClassElement`, `FunctionElement`, `FieldElement`, `ImportElement`, `FileContext`.
- **FileAnalyzerService.kt** - Orchestrates per-file analysis dispatching to language analyzers; caching with TTL, file hashing, batch analysis, async RAG indexing.
- **EmbeddingsService.kt** - Vector embedding generation with mutex-based thread safety; SHA-256 key caching (30-min TTL); provider/model config resolution.
- **JavaLanguageAnalyzer.kt** - Regex-based Java parsing: classes, interfaces, enums, methods, imports; infers purposes (Controller, Service, Repository); detects Spring patterns.
- **KotlinLanguageAnalyzer.kt** - Kotlin parsing: data/sealed classes, objects, functions, extension functions, suspend functions; detects coroutine patterns (Flow, launch, async).
- **PythonLanguageAnalyzer.kt** - Indentation-based Python parsing: classes, functions, decorators, docstrings, type hints; detects frameworks (FastAPI, Flask, Django, Pydantic).
- **TypeScriptLanguageAnalyzer.kt** - TypeScript/JavaScript parsing: classes, interfaces, type aliases, arrow functions; detects React components/hooks, JSDoc.
- **CppLanguageAnalyzer.kt** - C++ parsing: classes, structs, enums, namespaces, templates; detects STL, Smart Pointers, Threading, Boost, Qt.
- **CssLanguageAnalyzer.kt** - CSS/SCSS/SASS/LESS parsing: class selectors, IDs, keyframes, media queries, CSS variables; detects Tailwind, Grid, Flexbox.
- **HtmlLanguageAnalyzer.kt** - HTML parsing: titles, canvas, buttons, scripts; delegates JS analysis to `TypeScriptLanguageAnalyzer`.
- **GoLanguageAnalyzer.kt** - Regex-based Go parsing: package, imports, structs, interfaces, functions and methods.
- **RustLanguageAnalyzer.kt** - Regex-based Rust parsing: structs (incl. tuple structs), enums, traits, impls, functions, `use` imports.

### `core/services/analysis/project/` - Project-Level Analysis

- **ProjectAnalysisModels.kt** - Data classes for AST-based project analysis: statistics, code structure, dependency graphs, architectural layers, quality metrics.
- **FrameworkAnalyzer.kt** - Detects frameworks by file paths and build files; JVM (Spring, Ktor, Micronaut), frontend (React, Next.js, Vue), Python (Django, FastAPI), Node.js (Express, NestJS); confidence scoring.
- **RichProjectAnalysisEngine.kt** - Comprehensive project analyzer orchestrating full AST-based analysis with caching, fingerprinting, concurrency (mutexes); builds multi-faceted reports.

## `core/agents/` - Multi-Agent System

- **AgentSpec.kt** - Data classes for agent specifications (`AgentSpec` with name, task, dependencies, mode, model) and execution results (`AgentResult` with metrics).
- **MultiAgentRunner.kt** - Orchestrates parallel agent execution with DFS cycle detection in dependency graph; `supervisorScope` coroutines, `MutableStateFlow` for dependency wait.
- **MultiAgentTaskParser.kt** - Parses YAML multi-agent task definitions into `AgentSpec` objects via Kaml deserialization.
- **events/AgentEvent.kt** - Sealed interface with 14 event subtypes: lifecycle (Started/Completed/Failed), data exchange (Request/Response), approval, progress/stream, and per-turn trace events (TurnStarted/Ended, LLMCallCompleted, ToolCalled, StreamAborted).
- **events/AgentEventBus.kt** - Central event bus via `MutableSharedFlow` (200 replay buffer, DROP_OLDEST); optional persistence via repository; filtered subscriptions.
- **events/AgentMessageInbox.kt** - Per-session, per-agent queue of incoming data requests from the bus; drops a request once a matching response appears.
- **events/AgentInboxRegistry.kt** - Session-scoped lookup of agent inboxes keyed by (sessionId, agentName), shared by launchers, the turn loop and `answer_message`.
- **DependencyReports.kt** - The part of a dependent agent's input that carries its dependencies' status, changed files and report (each report capped at 8 KB, start and end kept).

## `core/subagents/` - Subagent System

- **models/SubagentDefinition.kt** - Data class for complete subagent definition: name, description, system prompt, tool whitelist/blacklist, model aliases, skills, priority, context profile.
- **SubagentParser.kt** - Parses markdown files with YAML frontmatter into `SubagentDefinition`; regex extraction, SnakeYAML parsing, Claude Code tool name mapping.
- **SubagentRegistry.kt** - Discovery, caching (60s TTL), CRUD across three scopes (Built-in, User, Project); higher-priority scopes override; keyword-based search.
- **SubagentToolFilter.kt** - `isToolAllowedUnderProfile`: a subagent's blacklist wins, then its whitelist (system tools always allowed), otherwise everything is allowed; `READ_ONLY_TOOLS` and `SYSTEM_TOOLS` sets. Claude Code tool names are mapped to Refio names when the definition is parsed, not here.
- **SubagentRouter.kt** - API router for subagent ops: listing, invocation, CRUD, `@subagent-name prompt` call parsing and the turn request that runs it.
- **models/SubagentInvocation.kt** - Tracks subagent invocation lifecycle: status (RUNNING/SUCCESS/FAILED/CANCELLED), timing, result; immutable state transitions.
- **BuiltinSubagentOverrides.kt** - Persists per-name enable/disable overrides of built-in subagents as one JSON blob in APP-scoped config.

## `core/skills/` - Skills

- **SkillRegistry.kt** - Finds `<name>/SKILL.md` in `.refio/skills`, `.claude/skills`, `.agents/skills` of the project and `skills` in the Refio home (earlier wins), parses the YAML frontmatter (`name`, required `description`) and skips invalid files with a warning; short TTL cache.

## `core/workflow/` - Workflow Engine

- **WorkflowEventListener.kt** - Streaming/UI-notification callback interface used by the per-platform session bindings and `DefaultWorkflowStreamingListener` (the old intent-based plan/step orchestrator was removed).

## `core/session/` - Platform-Agnostic Session Layer

Shared by the IntelliJ plugin and the CLI TUI (previously plugin-only services).

- **CoreSessionService.kt** - IDE session execution service: streaming bubbles, subagent refresh, auto-naming, cost refresh and tool-call display around `MessageTurnRunner`, which runs the message and keeps the task status.
- **CoreSessionServiceFactory.kt** - Assembles every collaborator of `CoreSessionService` for embedders without IntelliJ wiring (CLI, tests).
- **SessionLifecycleService.kt** - Session lifecycle: creation, loading, switching, mode changes, model selection, execution mode toggling, state persistence. `updateSession(session, persistSettings = true)` - pass `false` from token-only refresh paths to skip 5 redundant `ConfigRepository` writes (~10 fewer DB writes per turn).
- **SessionStateManager.kt** - Reactive state holder: StateFlows for all session state (messages, subtasks, plans, model, toggles); thread-safe mutations.
- **UserShellCommand.kt** - Runs a `!command` the user typed through `run_terminal_command` (no model, no approval, BLOCK rules apply) and keeps the command and its output in the conversation as a user message.
- **MessageDispatcher.kt** - Loads/transforms DB messages into UI-ready `Message` objects; tool call parsing, content normalization, enrichment.
- **ExecutionMonitor.kt** - Execution lifecycle: streaming, step execution, approval messages, real-time UI listener integration.
- **SubtaskTracker.kt** - Subtask lifecycle: loading, approval, skipping, reordering, deletion; auto-execution in INTERACTIVE mode.
- **PromptStateTracker.kt** - Tracks pending context references, user input, context section token info; delegates to `SessionStateManager`.
- **ToolCallContentSanitizer.kt** - Removes tool call protocol blocks; extracts text payloads preserving plan JSON.
- **ToolMessageDisplayResolver.kt** - Resolves tool message display format (with optional raw output for summarized messages).
- **IncrementalToolCallStreamFilter.kt** - Filters tool call streams incrementally with boundary detection.
- **AbstractToolCallLifecycleListener.kt** - Shared bookkeeping for the "temporary message per tool call" pattern (toolCallId to temp message id, create/update/finalize hooks).
- **CoreMessageToolCallListener.kt** - `AbstractToolCallLifecycleListener` backed by `SessionStateManager`, rendering tool-call progress into the canonical `Message` stream.
- **DefaultWorkflowStreamingListener.kt** - `WorkflowEventListener` that materializes streaming output as one `Message` in `SessionStateManager`, throttled to one UI update per 500ms.
- **ExecutionStateController.kt** - Port for step execution lifecycle state (implemented by the plugin's `StepExecutionService`, stubbed in the CLI).
- **VfsRefresher.kt** - Port for refreshing the consumer's file view after core edits files (IntelliJ VFS in the plugin, `NoOp` in the TUI).
- **MessageTurnRunner.kt** - The one way a user's message runs for the IDE, TUI, headless and ACP: CHAT to the chat service, PLAN/AGENT as a turn or long-task rounds with `@name` subagents; sets the task's status (RUNNING, outcome, CANCELED/FAILED on exceptions) and holds `taskStatusAfter`.

## `core/models/` - Domain Models

- **api/ChatModels.kt** - LLM parameters, chat request/response with context references, token costs, tool call support.
- **api/PromptsModels.kt** - Prompt DTOs, save/update requests for rules and commands, response wrappers.
- **api/ToolPermissionsModels.kt** - Tool permission DTOs with per-tool plan/agent mode settings (ASK/ON/OFF).
- **api/PlanningModels.kt** - Planning request/response with subtask details, cost breakdown, model/provider tracking.
- **streaming/StreamingModels.kt** - Multi-level streaming: chat (delta + usage), planning (phases), step planning (tool specs), step execution, summary generation.
- **context/CodeAnalysisDTO.kt** - Per-language code metrics (JavaScript, Python, HTML, CSS, TypeScript, Kotlin, Java).
- **context/ExecutionMetadataDTO.kt** - Execution context: timestamp, workspace path, agent/interactive mode flags.
- **context/MetaDataDTO.kt** - Project metadata: name, description, file count, complexity, main language.
- **context/StructureDTO.kt** - Project structure: total files, type distribution, top-level items, directory depth.
- **context/WorkspaceDTO.kt** - Workspace paths and context: absolute path, task/project IDs, project name.
- **context/SummaryDTO.kt** - Project summary: type, complexity, architecture notes, key capabilities, entry points.
- **context/DependenciesDTO.kt** - Multi-language dependencies plus package managers and config files.
- **context/ExecutedStepDTO.kt** - Historical executed step: subtask ID, file, tool, params, result, summary.
- **context/HelperDTOs.kt** - Supporting DTOs: `CurrentTaskDTO`, `SubtaskDTO`, `ConversationMessageDTO`, `CodeFragmentDTO`, `ResolvedContextDTO`.
- **context/ProjectContextDTO.kt** - Master aggregate DTO: metadata, summary, structure, dependencies, analysis, task, subtasks, conversation, steps, RAG, context, MCP.

## `core/logging/` - Logging

- **DualLogger.kt** - Dual logging to SLF4J and optional `LogSink` (UI panel); automatic sensitive data redaction; API request/response/error logging to database.
- **LogSink.kt** - Platform-agnostic log sink interface (debug/info/warn/error); allows IntelliJ or CLI implementations.
- **LogSinkRegistry.kt** - Global `LogSink` singleton registry; graceful degradation to SLF4J-only when not registered.

## `core/prompts/` - Prompt Engine

- **PromptTemplate.kt** - Template engine for `{{variable}}` substitution with extraction, validation, rendering; throws on missing variables.
- **PromptDefinition.kt** - Prompt definition model (name, SYSTEM/TOOL content type, description, content) loaded from markdown files.
- **PromptParser.kt** - Parses prompt definition `.md` files with YAML frontmatter; throws `PromptParseException` on invalid input.
- **PromptRegistry.kt** - Prompt definitions resolved Project (`.refio/prompts/`) > User (`~/.refio/prompts/`) > built-in resources.
- **ToolDescriptionBuilder.kt** - Builds the tool description text for prompts per mode (read-only set for CHAT/PLAN, full set for AGENT), filtered by permissions and grouped into sections.
- **PromptInputProcessor.kt** - Prompt-input preprocessing shared by the IDE and the TUI: loads the enabled slash prompts, expands `/name` templates, substitutes the 10 `{{VAR}}` variables and extracts inline `@provider[:query]` context references; also names the control commands (`goal`, `until`, `long`, `attempts`, `memory`) that are not templates.
- **ContextMentions.kt** - Rules shared by the two meanings of `@` in a prompt (a context reference such as `@file:a.kt` and a subagent call `@reviewer ...`); a subagent may not take a context reference's word.

## `core/registry/` - File-Based Registries

- **FileBasedRegistry.kt** - Abstract base for registries loaded from markdown files in three layers (built-in resources, `~/.refio/`, project `.refio/`); higher layers override by name.
- **DefinitionScope.kt** - Enum of definition layers: BUILTIN, USER, PROJECT.

## `core/security/` - Security

- **SecureLogger.kt** - Redacts API keys, tokens, passwords using regex patterns (OpenAI/Anthropic/Google); `redactMap`, `redactValue`, `redactAndTruncate`.
- **NetworkPolicy.kt** - Single gate for outbound network access (web tools, embedding providers), so `general.no_egress_enabled` blocks web tools too, not only cloud LLMs.
- **UrlPolicy.kt** - SSRF guard for outbound tool URLs: rejects loopback, private, link-local and any-local addresses (loopback opt-in for e2e fixtures; multicast never).
- **RegexSafetyValidator.kt** - Rejects user/model regex patterns prone to catastrophic backtracking (length cap plus dangerous constructs).
- **ExecutionSandbox.kt** - States what a spawned process is allowed to do (`ExecutionPolicy`, `forModelCode` with protected project entries and denied credential paths) and the backend contract (`prepare` returning a closable `PreparedProcess` with its `Confinement`).
- **HostExecutionSandbox.kt** - Host backend: runs processes without isolation; `ExecutionIsolationMode` AUTO (warn once) / REQUIRED (refuse model code) / OFF; used for the user's toolchain and where no OS sandbox exists.
- **ChildEnvironment.kt** - Removes variables named like secrets (`*_API_KEY`, `*_TOKEN`, `*SECRET*`, `*PASSWORD*`, known provider names) from the environment of processes the model starts, except names in `tools.env_passthrough`.
- **ProjectTrust.kt** - Trust state of a project (`TRUSTED`, `UNTRUSTED`, `UNDECIDED`, `NOT_NEEDED`) with its commands and the ones skipped, and the user's possible answers.
- **ProjectTrustStore.kt** - Reads and writes `~/.refio/trusted-projects.json` (one decision per canonical project path) atomically under a file lock; never overwrites a file it cannot parse.
- **ProjectTrustService.kt** - Decides whether a project's own commands (hooks, `verify.command`, MCP servers, the detected build check) may run, from `--trust`/`--no-trust`, a session answer and the saved decision tied to the commands' fingerprint; attaches the decision to the project's config loader.

## `core/security/sandbox/` - OS sandbox for model-written code and, opt-in, terminal commands

- **ExecutionSandboxes.kt** - Detects the backend of this machine once per process (`sandbox-exec` self-test on macOS, `bwrap` from /usr/bin or /usr/local/bin on Linux, none on Windows) with a reason, and `IsolatingExecutionSandbox`, which confines only model-authored code according to `general.execution_isolation`.
- **SeatbeltExecutionSandbox.kt** - macOS backend: builds a deny-by-default Seatbelt profile from `resources/sandbox/macos-base.sb` plus path rules passed as `-D` parameters, and a private temp dir per run.
- **BubblewrapExecutionSandbox.kt** - Linux backend: builds the `bwrap` command line (read-only root, writable project and temp dir, read-only protected entries, tmpfs over credential folders, own user/PID/network namespaces).
- **CommandIsolationPolicy.kt** - Picks the execution policy of a terminal command or background process: host by default, the OS sandbox with `execution_isolation.scope=all_commands`, the host again for excluded commands (whole-command regex match, never for chained commands).
- **SandboxDenialHint.kt** - Recognises sandbox refusals in a failed run's output and words the `[sandbox]` notes for the model.

## `core/utils/` - Utilities

- **GsonInstance.kt** - Shared Gson singletons (`gson` + `prettyGson`) with HTML escaping disabled.
- **ProjectIdGenerator.kt** - Deterministic SHA-256 project IDs from absolute paths.
- **AiIgnoreMatcher.kt** - `.aiignore` file parser implementing gitignore-style glob/negation/anchoring pattern matching.
- **NameSuggestion.kt** - Suggests the closest known name (case-insensitive Levenshtein) for a misspelled tool or subagent name so the model can self-correct.

## `core/project/` - Project Abstraction

- **ProjectHandle.kt** - Platform-agnostic project interface: id, name, rootPath, platformProject.
- **StandaloneProjectHandle.kt** - `ProjectHandle` for CLI mode; deterministic ID via `ProjectIdGenerator`.

## `api/` - Shared API Models

- **StreamProgressFormat.kt** - Formats live progress of streaming tool output (e.g. "1,234 chars") identically for the plugin and the TUI.
- **models/ExecutionMode.kt** - Enum: INTERACTIVE (step-by-step approval) and AUTO (autonomous execution).
- **models/UserContextMetadata.kt** - Context references and summary alongside user messages with JSON serialization.
- **models/CodeSnippet.kt** - Editor-selected code with filepath, line numbers, language; converts to `ContextReference`.
- **models/Session.kt** - Unified model: `TaskMode`, `TaskStatus` enums; `Session`, `Message` (with metrics/thinking/tool calls), `Subtask`, `ContextReference` (with builder methods), `ContextType`.
- **models/SlashPrompt.kt** - Slash prompt model (reusable `/name` prompt template, stored as `SLASH_PROMPT`) plus ~30 built-in prompts by category (analysis, improvement, testing, security, translation, etc.).
- **models/AgentGrouping.kt** - Pure function deciding which transcript messages start a new subagent group and get an "Agent: name" header.
- **models/MessageRenderHash.kt** - Pure render-cache hashing of a `Message` (full hash and a hash without content, so a growing stream can patch its counter instead of rebuilding).

## `services/` - IntelliJ Plugin Services

- **core/CoreConnectionManager.kt** - App-level service managing embedded Kotlin core connection, per-project routers, database init, config loading.
- **session/SessionManager.kt** - Project-level service orchestrating session operations, message handling and component coordination (lazy loading); execution is delegated to core `CoreSessionService`. Caches `maxContextWindow` as a `StateFlow` (background-refreshed on session/model change) so EDT readers don't hit SQLite; expose `refreshMaxContextWindow()` for hooks after `MAX_CONTEXT_SIZE` save.
- **execution/StepExecutionService.kt** - Project-level execution state and progress tracking for PLAN/AGENT modes.
- **session/IntelliJUIAdapter.kt** - IntelliJ-specific `UIAdapter` bridging core UI operations to IDE services.
- **logging/PluginLogger.kt** - App-level logging: StateFlow of log entries (max 1000) with HTTP/API call logging.
- **logging/PluginLoggerSink.kt** - IntelliJ-specific `LogSink` bridging core logging to `PluginLogger` for UI visibility.
- **notification/NotificationService.kt** - IDE notification balloons (info, warning, error) with RAG unavailability handling.
- **trust/ProjectTrustPrompt.kt** - Asks about project trust in the IDE: the dialog when the tool window opens in an undecided project, a balloon with a link back when its commands stay off.
- **acp/AcpRegistration.kt** - Adds or updates the `Refio` entry in AI Assistant's `~/.jetbrains/acp.json`, keeping other agents and unknown fields, with a `.bak` copy and an atomic write; refuses invalid JSON.
- **rag/RagProgressService.kt** - RAG indexing/embedding progress via StateFlows for reactive UI updates.
- **rag/BackgroundIndexingTask.kt** - Background RAG indexing with progress reporting, cancellation, notifications.
- **session/StatusBarIntegration.kt** - StatusBar reference holder for status updates from services.
- **project/IntelliJProjectHandle.kt** - `ProjectHandle` wrapper for IntelliJ `Project` with concrete IDE accessor.
- **project/IntelliJVfsRefresher.kt** - Plugin implementation of core `VfsRefresher`: refreshes the IntelliJ VFS after core tools edit files.
- **project/SafeVfsAccess.kt** - Guarded VFS refresh (project root or a single path) that skips projects that cannot be refreshed and tolerates the refresh race during IDE shutdown.
- **core/PsiStructuralRefactorer.kt** - IDE-backed `StructuralRefactorer`: rename through IntelliJ refactoring, find-usages through the word index; falls back to the text engine when the symbol cannot be resolved.

Also in the plugin module, under the `core` package path:
- `intellij-plugin/src/main/kotlin/pl/jclab/refio/core/services/ProjectStartupActivity.kt` - Project-open activity that analyzes the project structure in the background and caches the result.

## `actions/` - IDE Actions

- **ReindexRagAction.kt** - Manual RAG reindexing trigger with user confirmation; queues `BackgroundIndexingTask`.
- **AddCodeToCurrentSessionAction.kt** - Ctrl+Shift+J: adds selected code snippet to current session.
- **AddCodeToNewSessionAction.kt** - Ctrl+J: creates new session and adds selected code snippet.
- **ToolWindowAction.kt** - Base class for tool window actions; includes concrete implementations: `NewSessionToolWindowAction`, `ShowHistoryToolWindowAction`, `ShowSettingsToolWindowAction`, `ShowHelpToolWindowAction`.
- **NewSessionAction.kt** - Toolbar action: shows the Refio tool window and creates a new session.
- **ShowHistoryAction.kt** - Toolbar action: shows the Refio tool window with the history panel.
- **ShowSettingsAction.kt** - Toolbar action: shows the Refio tool window with the settings view.
- **ShowHelpAction.kt** - Toolbar action: shows the Refio tool window with help information.
- **BuildIssueSource.kt** - Collects diagnostics when IntelliJ compilation finishes.
- **FixWithRefioAction.kt** - Builds editable Fix and Explain prompts from the selected code or diagnostic.
- **DebugObservationAction.kt** - Reads values from the suspended Java frame for local comparison.
- **TargetVerification.kt** - Captures the selected test for a follow-up run and reports its result.
- **RegisterAcpAgentAction.kt** - Tools menu: asks for the Refio CLI launcher path (remembered) and registers it as an ACP agent in JetBrains AI Assistant.
- **RefioSlashPromptIntentionAction.kt** - Editor intention ("Refio: /name") that runs a slash prompt on the current selection.

## `startup/` - Plugin Startup

- **RagIndexingStartup.kt** - `ProjectActivity` hook: queues automatic RAG indexing on project load if enabled.
- **RefioIntentionStartup.kt** - Registers the slash prompt intention once per IDE session.
- **ProjectCloseListener.kt** - Releases a project's core router and its MCP child processes when the project closes.

## `ui/` - IntelliJ Swing UI

### Main Structure
- **toolwindow/RefioToolWindowFactory.kt** - Factory creating tool window with title bar actions (New Session, History, Settings, Help).
- **toolwindow/RefioMainPanel.kt** - Thin wrapper that shows an "Initializing..." placeholder while `SessionManager` is created off the EDT, then swaps in `RefioContentPanel`.
- **toolwindow/RefioContentPanel.kt** - The actual tool window content: navigation rail with screen cards (CardLayout), now-running bar, prompt input, status bar.
- **RefioScreen.kt** - Enum of screens reachable from the rail (Chat, Execution, Context, RAG, Agents, Logs, Debug, API); some are visible only with Advanced View.
- **rail/RefioRail.kt** - Vertical icon strip with one toggle per `RefioScreen`, replacing the old horizontal tab row.

### Chat Components (`ui/components/chat/`)
- **ChatView.kt** - Main chat view: scrollable message list with `GridBagLayout` for vertical stacking (weightx=1.0, gridwidth=REMAINDER); `CachedMessagePanel` caches rendered bubbles; Flow-based state management.
- **PromptInputPanel.kt** - Input panel with `GridBagLayout`: row 0 for input container (snippets + context + editor), row 1 for controls (mode/model/context buttons + send/stop). Execution mode, thinking, and no-egress toggles are *not* here - they live in **Settings → General**. `GradientBorderPanel` wrapper with custom gradient rendering.
- **CodeBlockPanel.kt** - Code display with `BorderLayout`: header (NORTH) with `FlowLayout` for filename+buttons, `JBScrollPane` (CENTER), footer (SOUTH) for expand/collapse; dynamic height via `updatePanelSize()`.
- **EditableUserBubble.kt** - Read/edit mode toggle with `BorderLayout`; edit mode replaces content via `removeAll()` + `add()` + `revalidate()/repaint()`.
- **MetricsView.kt** - Token/cost/failed step chips with `GridBagLayout`.
- **PlanApprovalDialog.kt** - Multi-step plan approval dialog for PLAN/AGENT modes.
- **ChangesDialog.kt** - File changes preview dialog.
- **SessionTimelineDialog.kt** - Session timeline dialog (turns with the files each changed; files and conversation / files only / conversation only), the Undo and Timeline toolbar actions with their confirmation, and the question whether to restore files when an edited prompt is sent again.
- **ContentSegmentParser.kt** - Parses message content into renderable segments.
- **FilePathDetector.kt** - Extracts file paths from text.
- **FileNavigationService.kt** - Navigates to files mentioned in chat.
- **ChatConversationExportUtil.kt** - Exports conversations to various formats.
- **ContentSegment.kt** - Typed segments of assistant content (Thinking, Code, Json, Markdown) produced by `ContentSegmentParser`.
- **CodeBlock.kt** - Code block extracted from markdown, with language and optional file path (```` ```language:filepath ````).
- **ChatBubbleModels.kt** - Internal data classes for bubble metadata (questions, code changes, execution and conversation summaries).
- **ConversationToolbarFactory.kt** - Builds the conversation toolbar above the transcript.
- **SessionStatsBar.kt** - Compact one-line session stats (duration, generation time, tokens, cost) under the conversation toolbar.
- **GradientBorderPanel.kt** - Panel with an animated gradient border shown while a request is loading; wraps the prompt input.
- **ToolApprovalPanel.kt** - Inline panel for tools needing approval (ASK): tool name, arguments, Approve / Trust / Reject.
- **toolcall/ToolCallRow.kt** - One tool call as a 24px transcript line that expands on click into an IDE diff or raw output, built lazily.
- **toolcall/ToolCallRowView.kt** - Precomputed view model of a collapsed tool-call row (status, name, target, diff size, duration).

### Chat Bubble System (`ui/components/chat/bubble/`) - Swing Layout Details

The bubble system uses a multi-layout composition pattern. **This is historically problematic - layout issues are common here.**

- **BaseBubbleRenderer.kt** - Base class using `GridBagLayout` for outer containers (weightx=1.0, fill=HORIZONTAL) and `BoxLayout.Y_AXIS` for mixed content panels. Critical workarounds: all components need `alignmentX = Component.LEFT_ALIGNMENT` in BoxLayout.Y_AXIS containers; `maximumSize = Dimension(Int.MAX_VALUE, Int.MAX_VALUE)` required for expansion; `Box.createVerticalStrut()` for consistent spacing.
- **AssistantBubbleRenderer.kt** - Routes message types to specialized creators; uses `GridBagLayout` with row counters (`var row = 0; gridy = row++`) for tool bubbles, `BoxLayout.Y_AXIS` for question/approval containers, `FlowLayout.LEFT` for header/button rows.
- **UserBubbleRenderer.kt** - `BoxLayout.Y_AXIS` for outer container and inner message block; uses `isOpaque=false` throughout.
- **ToolBubbleRenderer.kt** - Two parallel methods (regular/code result) both using `GridBagLayout` with identical row-stacking `addRow()` pattern.
- **OtherBubbleRenderer.kt** - Delegates to `createUniversalBubble` (GridBagLayout).
- **ChatMessageBubbleRouter.kt** - Pure routing logic dispatching to appropriate renderer.
- **BubbleComponentFactory.kt** - Core rendering engine: `FlowLayout(LEFT, 8, 4)` for headers, `BoxLayout.Y_AXIS` for content stacking via `FlatMessageBlock`, `BorderLayout` for markdown/thinking panels. Dynamic expand/collapse via `container.revalidate()/repaint()`. Context badge uses `BoxLayout.Y_AXIS` for header + details.
- **FlatMessageBlock.kt** - Custom `JBPanel` with compound border (1px matte + padding 4,8,4,8); no layout manager set (defaults to FlowLayout) - children set their own.
- **MarkdownRenderingService.kt** - Markdown parsing + HTML rendering; `installResponsiveEditorSizing` adds `ComponentListener` for dynamic width recalculation via `setSize(editorWidth, Short.MAX_VALUE.toInt())`.
- **MessageMetadataExtractor.kt** - Pure JSON parsing utility; no layout.

**Bubble rendering pipeline**: ChatView → ChatMessageBubbleRouter → (User|Assistant|Tool|Other)BubbleRenderer → BaseBubbleRenderer.createOuterPanel(GridBagLayout) → BubbleComponentFactory creates headers (FlowLayout), content (BoxLayout.Y_AXIS + FlatMessageBlock), actions (FlowLayout.RIGHT) → addToOuter() composes final bubble.

**Key Swing layout rules for bubbles**:
1. Outer container: always `GridBagLayout` with `weightx=1.0`, `fill=HORIZONTAL`
2. Vertical stacking: `BoxLayout.Y_AXIS` - every child MUST set `alignmentX = LEFT_ALIGNMENT`
3. Expansion: set `maximumSize = Dimension(Int.MAX_VALUE, Int.MAX_VALUE)` on components that should expand
4. Spacing: use `Box.createVerticalStrut()` not borders/insets
5. Dynamic content: `removeAll()` + `add()` + `revalidate()` + `repaint()` pattern
6. Markdown panels: need responsive sizing via `ComponentListener` on parent

### `ui/` - Autocomplete Components
- **components/autocomplete/AutocompletePopup.kt** - Generic autocomplete dropdown popup.
- **components/autocomplete/ContextAutocompleteItem.kt** - Item model for @context suggestions.
- **components/autocomplete/PromptAutocompleteItem.kt** - Item model for /prompt (slash prompt) suggestions.
- **components/autocomplete/ContextValidator.kt** - Validates context reference validity.

### `ui/` - Input Components
- **components/input/InputPanelContainer.kt** - Manages prompt input layout with editor and controls.
- **components/input/CodeSnippetCard.kt** - Visual card for code snippet in input panel.
- **components/input/SnippetsContainer.kt** - Displays added code snippets.

### `ui/` - Other Panels
- **components/context/ContextPanel.kt** - Project context sections updated in real-time during execution.
- **components/context/CollapsibleContextSection.kt** - Collapsible section within context panel.
- **components/history/HistoryPanel.kt** - Previous sessions list for quick access and switching.
- **components/history/SessionRow.kt** - Precomputed flat view model for one row of the session list.
- **components/logs/LogsPanel.kt** - Debug logs from PluginLogger.
- **components/rag/RagViewPanel.kt** - RAG indexing/embedding progress and controls.
- **components/steps/StepsQueueView.kt** - Execution steps queue with status and controls.
- **components/steps/PlanSummaryPanel.kt** - Header above the step list summarizing how the plan as a whole went (failures, duration).
- **components/steps/StepRowView.kt** - One execution step reduced to what a single 26px row shows.
- **components/steps/StepListRenderer.kt** - One-line list renderer for steps: status icon, number, tool, description, right-aligned duration.
- **components/debug/DebugPanel.kt** - Debug screen showing internal plugin state, usage analytics and API data (~970 LOC).
- **context/ContextInspectorPanel.kt** - Context Inspector: what entered the LLM prompt, token usage per section and what was dropped.
- **context/ContextInspectorViewModel.kt** - Observes the `PromptSnapshot` from `SessionManager` for the Context Inspector.
- **components/agents/AgentExecutionPanel.kt** - Agent execution screen with Trace and Graph tabs (single session or multi-agent run).
- **components/agents/SessionTracePanel.kt** - Hierarchical session trace (turns, LLM calls, tool calls, nested subagents) with tokens, cost and timing.
- **components/agents/AgentGraphPanel.kt** - Agent execution DAG as a vertical list of nodes indented by depth.
- **components/agents/AgentNodeComponent.kt** - One agent node: name, status, iteration count, duration.
- **components/agents/EventTimelinePanel.kt** - Table timeline of agent events with per-session totals from `GlobalMetrics`.
- **execution/NowRunningBar.kt** - Sticky bar above the transcript while a turn runs: current tool, step, elapsed time, stop button.
- **execution/NowRunningState.kt** - Pure mapping from turn state to what the now-running bar shows.
- **execution/ReviewDiff.kt** - Lines the review panel draws for one edit, with their signs and the cut-off note.
- **execution/ReviewPanel.kt** - The agent's saved edits under its last answer, to accept or reject one by one (`general.review_changes`).
- **components/common/PromptDialog.kt** - Reusable multiline prompt dialog (add steps, re-plan).
- **settings/ApiLogsPanel.kt** - API call logs with timestamps and durations.
- **settings/ApiLogDetailsDialog.kt** - Detailed API call information dialog.
- **dialogs/LLMPromptViewerDialog.kt** - Shows actual LLM prompt sent to model.
- **dialogs/ProjectTrustDialog.kt** - Dialog listing the project's commands with "Trust This Project", "Only for This Session" and "Do Not Trust".
- **components/toolbar/StatusBar.kt** - Operation progress, token usage, cost.

### `ui/` - Settings Panels
- **settings/SettingsView.kt** - Main settings panel coordinating all tabs.
- **settings/GeneralSettingsPanel.kt** - General preferences: format markdown, streaming, advanced view, thinking mode, no-egress, execution mode (AUTO/INTERACTIVE). All six write to `general.*` config keys.
- **settings/AdvancedSettingsPanel.kt** - Advanced config options: read-only mode, timeouts, size limits, auto-optimize threshold. (No-egress toggle moved to General.)
- **settings/ModelsSettingsPanel.kt** - Model selection/config.
- **settings/ProvidersSettingsPanel.kt** - LLM provider config and API keys; per-provider context window and the custom-provider raw-request toggle.
- **settings/NumericDropdownValue.kt** - Picks what a numeric dropdown shows for a configured value outside its option set (largest option not exceeding it), so a hand-set context window is not misrepresented.
- **settings/ContextSizeOptions.kt** - Context-window sizes offered per provider (Ollama / LM Studio / custom OpenAI-compatible), kept as independent sets so one runtime's limit does not constrain the others.
- **components/history/SessionListRenderer.kt** - Session row in two shapes: stacked while docked, metadata beside the title once the row passes the wide boundary; title length derived from the row width instead of a fixed character count.
- **settings/ContextSettingsPanel.kt** - Context building and RAG config.
- **settings/PromptsSettingsPanel.kt** - Prompt template management.
- **settings/ToolsSettingsPanel.kt** - Tool registry and config.
- **settings/SubagentSettingsPanel.kt** - Subagent config.
- **settings/DocsSettingsPanel.kt** - Documentation integration.
- **settings/MCPSettingsPanel.kt** - MCP settings.
- **settings/BuiltinPromptEditDialog.kt** - Edit built-in prompt templates.
- **settings/SystemPromptEditDialog.kt** - Edit system prompt.
- **settings/PromptEditDialog.kt** - Add/edit a slash prompt.
- **settings/RuleEditDialog.kt** - Edit context rules.
- **settings/ThemeSettingsPanel.kt** - Visual preview of `LCATheme` constants and standard components for checking dark/light compatibility.
- **settings/SettingsLayout.kt** - Shared layout support for settings pages in a narrow docked tool window (minimum widths, scrolling).

### `ui/` - Theme
- **theme/LCATheme.kt** - Theme definitions: colors, fonts, borders, styling constants.
- **theme/ContextSectionColorPalette.kt** - Color palette for context section visualization.

### `ui/` - Completion
- **completion/RefioCompletionContributor.kt** - IntelliJ completion provider for slash commands and context.

### `ui/` - Listeners
- **listeners/SwingWorkflowListener.kt** - Bridges core workflow events to Swing UI updates.

## `cli/` - CLI / TUI

### Entry Points
- **main.kt** - `RefioCommand` (Clikt): handles `--project`, `--mode`, `--headless`, `--acp`, `--prompt`, `--multi-agent`, `--config`, `--print-config` and more; implements `runAcp()`, `runHeadless()`, `runMultiAgent()`, `runMcpProbe()`, `runPrintConfig()` and `runGate()`.
- **HeadlessResult.kt** - Exit-code contract for headless and multi-agent runs: 0 only for a delivered (SUCCESS) turn, non-zero otherwise.
- **HeadlessTurnListener.kt** - Mirrors headless turn/tool progress to the log file and to stderr, keeping stdout for `run.json`.
- **HeadlessRoundListener.kt** - Prints the rounds of a headless long task (`--until` / `--goal`) and the progress of attempts to stderr, next to the turn progress lines.
- **MultiAgentSession.kt** - Runs a `--multi-agent` session; with `--auto-approve` every agent's approvals are decided by the pattern instead of waiting out the approval timeout.
- **AutoApproveListener.kt** - Headless auto-approval: resolves pending tool approvals via `AutoApprover` so a run never blocks on the approval timeout.
- **McpProbe.kt** - Connects the declared MCP servers and reports what they expose without any LLM call, to tell a dead server from a model that did not call its tool.
- **SessionStart.kt** - Which task a run works in (`--resume`, `--continue`, `--fork`, `--new`, the last session by default in the TUI), with the check that the task belongs to `--project`.
- **StandaloneCoreBootstrap.kt** - Two-tier init (app + project routers) for non-IntelliJ; SQLite at `~/.refio/data/database.sqlite`; registers standalone context providers and optional MCP.

### `cli/jobs/` - Background jobs

- **JobCommand.kt** - Handles queue commands, including patch preview, apply and discard confirmations.
- **JobStore.kt** - Persists the queue, job metadata and artifacts by project in the Refio home.
- **JobWorker.kt** - Runs a queued AGENT request in a detached worktree and records the patch.
- **JobVerification.kt** - Checks whether an isolated build can run and records the verification outcome.

### `cli/` - ACP agent mode (`refio --acp`)
- **acp/AcpPeer.kt** - JSON-RPC 2.0 over stdin/stdout, one message per line, both directions; one ordered outbox, concurrent request handling so `session/cancel` can arrive mid-turn.
- **acp/AcpAgent.kt** - Agent Client Protocol (v1) methods: `initialize`, `session/new`, `session/load` (replays the stored conversation), `session/set_mode`, `session/prompt` (text, resources, images saved to `.refio/images/`), `session/cancel`; one ACP session per Refio task; keeps the client's capabilities.
- **acp/AcpSession.kt** - Per-session state and the `TurnEventListener` that reports tool calls (with diffs) as `session/update`; replays a stored conversation for `session/load`.
- **acp/AcpTerminalRunner.kt** - `CommandRunner` that runs `run_terminal_command` in the client's terminal (`terminal/create`, `wait_for_exit`, `output`, `release`; `kill` on timeout or cancel) when the client advertised `terminal`.
- **acp/AcpPermissionBridge.kt** - Turns pending `ToolApprovalService` requests into `session/request_permission` and feeds the IDE's answer back.
- **acp/AcpMappings.kt** - Pure translations: tool kinds, stop reasons, prompt blocks to turn input (sandbox-checked file links), IDE MCP servers, permission options and decisions.
- **acp/AcpBackend.kt** - The core seen from the ACP layer (open, tasks, history for `session/load`, turns through `MessageTurnRunner`, long tasks and `@name` included); `StandaloneAcpBackend` opens one project per process, passes the client terminal runner to its tools and turns the approval timeout off; task status is recorded by the runner.
- **acp/AcpStdio.kt** - Claims stdout for the protocol and sends `System.out` to stderr.

### `cli/` - TUI Application
- **tui/TuiApp.kt** - Main TUI entry: interactive (raw mode) vs simple (line-based) fallback; alternate screen buffer, resize detection (SIGWINCH plus 300 ms polling), input loop and a render loop throttled to about 30 frames per second.
- **tui/FrameThrottle.kt** - `throttleLatest`: passes at most one state per frame interval (33 ms) and always delivers the newest one last.

### `cli/` - TUI Clipboard
- **tui/clipboard/ClipboardImageReader.kt** - Reads an image (or a copied image file) from the system clipboard for Ctrl+V / Alt+V / `/paste-image`: `osascript` on macOS, `wl-paste` or `xclip` on Linux, PowerShell on Windows, AWT as fallback; detects the type from the bytes and scales an image over 5 MB down.

### `cli/` - TUI Components
- **tui/components/StatusBar.kt** - Bottom row of every screen: mode badge, model, what Refio is doing and the session numbers on the left, the keys of the focused pane on the right; the least useful segments drop first on a narrow terminal.
- **tui/components/Sidebar.kt** - Left column of the wide layout: REFIO navigation with F-keys and live badges, SESSIONS (current and recent) and SYSTEM (provider, connection, session toggles).
- **tui/components/ApprovalFrame.kt** - Approval asked for at the end of the conversation instead of in a dialog: what the tool will do, the diff with long unchanged runs folded, and the choices as keys (`y`, `a`/`t`, `d`, `n`); also used for agents of a multi-agent run.
- **tui/components/CommandPopup.kt** - Suggestions for `/` and `@` in a frame above the prompt (name, description, key); on a wide chat the selected entry is explained on the right.
- **tui/components/OutputLimitNotice.kt** - Shown in place of an answer stopped at the output limit, with the ways out as keys: `c` continue, `s` split the task in PLAN, `l` raise the limit (not offered when the context window was the cap), `m` switch model.
- **tui/components/TuiCollapsible.kt** - Expandable section with arrow indicator (▼/▶).
- **tui/components/TuiDialog.kt** - Modal confirmation dialog with bordered box and Y/N prompts.
- **tui/components/TuiMessageBubble.kt** - Message renderer with role-based routing; parses code blocks, thinking tags, JSON, markdown.
- **tui/components/TuiProgressBar.kt** - Text-based `[████░░░░ 45%]` with color styling.
- **tui/components/TuiPromptInput.kt** - Body of the PROMPT frame: attached context references, the long-task status line and the input (mode, model and session numbers live in the status bar).
- **tui/components/TuiSpinner.kt** - Braille Unicode spinner with 10-frame animation.
- **tui/components/TuiTable.kt** - Generic table renderer via Mordant with scrolling.

### `cli/` - TUI Input

- **tui/input/RuleListCommand.kt** - Handles the terminal command rule lists for `/rules`.
- **tui/input/TuiContextValidator.kt** - Validates @file/@folder references; 100KB file limit, depth 3.
- **tui/input/TuiInputHandler.kt** - Dual-mode: raw (F-keys, Ctrl) for TTY, line mode (stdin) for non-interactive; slash command handlers.
- **tui/input/TuiKeybindings.kt** - Key bindings: escape sequences, F-keys, control chars → `TuiAction` sealed class.
- **tui/input/SlashActions.kt** - Slash commands that do what a key does (`/model` = Ctrl+O, `/new`, `/resume`, `/fork`, `/effort`, `/paste-image`, ...) plus `/mode`, `/status`, `/mcp`, `/agents`, `/skills`, `/export`, `/theme`; a prompt template of the same name wins; unknown `/word` is reported instead of sent.

### `cli/` - TUI Rendering
- **tui/rendering/TuiColors.kt** - Style names the views use (roles, status, log levels, 8 per-agent colours) mapped onto the current `Theme`, so colour depth and `NO_COLOR` apply to the whole screen.
- **tui/rendering/TuiContentParser.kt** - Parses assistant messages into segments (thinking, code, JSON, markdown) via regex.
- **tui/rendering/TuiContentSegment.kt** - Sealed interface: Thinking, Code (with language/path), Json, Markdown.
- **tui/rendering/TuiLayout.kt** - `TuiLayoutRegions`: older split-pane geometry, still used to place the file viewer and model selector overlays (the screen columns come from `LayoutMode`).
- **tui/rendering/LayoutMode.kt** - Layout chosen from the terminal size: Wide (180+ columns: sidebar, chat, right column), Medium (120+: chat and right column), Narrow (one pane at a time), TooSmall (below 80x24); the right column exists only while a panel is open.
- **tui/rendering/Frame.kt** - Rounded frames with a title and meta text; the border colour says the pane's state (inactive, focused, warning, popup, dashed placeholder).
- **tui/rendering/TextFit.kt** - Fits text to a column budget (wide glyphs count 2, escape codes 0): truncate at the end or in the middle, and word wrap.
- **tui/rendering/TuiMarkdown.kt** - Markdown rendering wrapper using Mordant's widget.
- **tui/rendering/TuiRenderBuffer.kt** - Fixed-width line buffer: ANSI-aware measurement, truncation, word-wrapping, side-by-side merging.
- **tui/rendering/TuiRenderer.kt** - Full-screen compositor: sidebar, chat and prompt frames, right-column panel per `LayoutMode`, status bar, then overlays (command popup, approval, file viewer, model selector); one atomic flush per frame.
- **tui/rendering/TuiScreenBuffer.kt** - Full-screen framebuffer: ANSI-padded rows, overlay splicing, atomic flush with clear-to-EOL, cursor positioning.

### `cli/` - TUI Screens
- **tui/screens/TuiHistoryScreen.kt** - Session history browser (Alt+H): load, pin, delete and filter sessions.
- **tui/screens/TuiChangesScreen.kt** - `/changes` (F4): the session and each turn with the files its tools changed on the left, the selected file's diff on the right; `r` rewinds to before the turn.
- **tui/screens/TuiRewindScreen.kt** - `/rewind` screen: the session's turns with the files each changed, then the files to restore and the choice files and conversation / files only / conversation only.
- **tui/screens/TuiHelpScreen.kt** - Help (F1): every key and command as frames in up to three columns; `/` filters the rows.
- **tui/screens/TuiSettingsScreen.kt** - Settings (F9): 11 sections (General ... Theme) listed on the left, each section's settings as one frame per group in up to three columns; every change is saved at once.
- **tui/screens/ToolGroups.kt** - Groups the tools of the Tools settings section by the category the core gives each tool; unknown tools go to "Other".

### `cli/` - TUI State
- **tui/state/TuiChatMessageMapper.kt** - Maps `AgentEvent` to `TuiChatMessage` with per-agent color index assignment.
- **tui/state/TuiLogSink.kt** - `LogSink` capturing log messages into TUI state for Logs tab (max 500 entries).
- **tui/state/TuiState.kt** - Unified state: screen, activeTab, messages, agents, steps, context, logs, approvals, sessions, mode, model, toggles.
- **tui/state/TuiViewModel.kt** - Coordinator ViewModel (~1960 lines): creates and wires 5 sub-VMs, manages tabs/screens/settings, lifecycle; exposes `chat`, `session`, `obs`, `rewind`, `changes`.
- **tui/state/TuiChatViewModel.kt** - Chat sub-VM (~1210 lines): messages, input, autocomplete, approvals, slash commands, sendMessage.
- **tui/state/TuiRewindViewModel.kt** - Rewind sub-VM: `/undo` (plan, then `/undo confirm`) and the `/rewind` screen state; applies the rewind through `CoreSessionService.rewindHistory` and puts the rewound message back in the prompt.
- **tui/state/TuiSessionViewModel.kt** - Session sub-VM (~740 lines): session history, execution/steps, model selector, mode cycling.
- **tui/state/TuiObservabilityViewModel.kt** - Observability sub-VM (~1050 lines): RAG, logs, debug, API logs, file browser, content viewer.
- **tui/state/TuiChangesViewModel.kt** - `/changes` sub-VM: rows for the whole session and each turn with the files its tools wrote, and the diff of the selected file (from `SessionUndoService`).
- **tui/state/Transcript.kt** - Pairs each tool call with its result into one transcript row (`ToolCallRow`: running, done, failed, recovered, no result) and groups rows for the chat view.
- **tui/state/StoredChatMessages.kt** - Maps messages read from the database to chat messages in the same shape the live listener builds, so a reloaded session looks like a live one.
- **tui/state/FolderTrustRule.kt** - Session rule "allow this tool in this folder" as an anchored pattern for the approval service; never matches arguments that contain a `..` path segment.
- **tui/state/TuiModelOverride.kt** - Run-scope config overrides of a TUI session: `--model` becomes `ui.selected_model` for every model slot, replaced for this run by a model picked later; `--no-egress` becomes `general.no_egress_enabled`, replaced by Ctrl+N.
- **tui/state/BulkShowGuard.kt** - `a` / `n` on the Models settings section change every listed model; a list longer than the limit needs the key pressed twice.
- **tui/state/TuiToolCallListener.kt** - `AbstractToolCallLifecycleListener` variant that renders tool-call lifecycle as `TuiChatMessage` entries.
- **tui/state/TuiWorkflowListener.kt** - `WorkflowEventListener` with 500ms debounce on stream chunks; accumulates content, marks steps complete, extracts metrics.

### `cli/` - TUI Theme
- **tui/theme/Theme.kt** - `ThemeColor` palette tokens with RGB, xterm-256 and 16-colour fallbacks, and `Theme`, which emits the escape codes for the terminal's colour depth.
- **tui/theme/ThemePalette.kt** - The colour themes (default plus nord, dracula, gruvbox, tokyo-night, catppuccin, one-dark, monokai, everforest, solarized-light, github-light), chosen with `/theme` or Settings > Theme and stored as `ui.tui_theme`.
- **tui/theme/ThemeCommand.kt** - What `/theme [name|next|prev]` does, decided without touching the config.
- **tui/theme/ColorDepth.kt** - Truecolor, 256, 16 or no colours, taken from Mordant's detection (`NO_COLOR`, `COLORTERM`, `TERM`, ...).
- **tui/theme/Glyphs.kt** - Status, gauge and frame glyphs, each one column wide; an ASCII set with `REFIO_ASCII=1` or a terminal without UTF-8.

### `cli/` - TUI Views
- **tui/views/TuiChatView.kt** - The conversation: `YOU` / `REFIO` headers, answers, tool calls grouped into a nested TOOLS frame (one row per call, output expanded on demand) and the output-limit notice; Ctrl+P / Ctrl+B select messages and tool rows.
- **tui/views/TuiStepsView.kt** - Steps of the current task, one row per stored step (status, number, tool, target, time), the selected step's details and the step actions (approve, skip, delete, move, pause, replan, cancel all).
- **tui/views/TuiContextView.kt** - How full the context window is: used / window, a gauge split into conversation, project analysis and overhead, then the sections with the selected one's preview.
- **tui/views/TuiDebugView.kt** - Session state display with core health indicator.
- **tui/views/TuiLogsView.kt** - Scrollable color-coded log list (DEBUG=gray, INFO=white, WARN=yellow, ERROR=red).
- **tui/views/TuiRagView.kt** - RAG stats: indexed files, chunks, embeddings with completion percentage.
- **tui/views/TuiApiLogsView.kt** - API call table: timestamp, provider, model, tokens, cost.
- **tui/views/TuiAgentFlowView.kt** - ASCII DAG of a multi-agent session: agent boxes with dependency arrows, status and cost.
- **tui/views/TuiFilesView.kt** - File browser tab (Midnight Commander style): directory listing, navigation, file info, quick actions.
- **tui/views/TuiFileViewerOverlay.kt** - Full-screen content viewer overlay for files, log details and API payloads (scroll, line numbers, wrap, copy, add as context).

## `./` - Root scripts

- **start-plugin.sh** - Stops running Gradle daemons, then runs `./gradlew runIde` (a sandbox IntelliJ with the plugin); warns when `JAVA_HOME` is not set. `start-plugin.bat` is its Windows sibling.

## `tools/install/` - CLI installer

- **install.sh** - Installs the self-contained CLI archive for the current user on macOS or Linux (arm64 / x64): downloads a release of `shadoq/refio` (or takes `REFIO_ARCHIVE`), checks its SHA-256, unpacks to `REFIO_INSTALL_DIR` (default `~/.local/share/refio`) and links `refio` into `REFIO_BIN_DIR` (default `~/.local/bin`). Windows uses `install.ps1`.

## `tools/e2e/` - E2E harness

- `tools/e2e/` - Headless e2e harness: `e2e-run.sh` / `.ps1` run the scenarios of `test_data/e2e/*.json` through the CLI and assert on `run.json`; the TypeScript case catalog (`gen-catalog.ts`, `lib/`, `src/`) generates those scenarios, and `npm run gen-catalog:check` fails on drift (CI job `e2e-catalog`). `compare-providers.mjs` runs the same scenarios on two model servers in turn, through a recording proxy (`lib/provider-recorder.mjs`), and compares them.

## `test_data/docs/` - Documentation-indexing fixtures

- **make_pdf.py** - Writes `datasheet.pdf`, a one-page PDF 1.4 with a needle token, using the standard library only, for the manual test of PDF text extraction in `DocumentationIndexingService`.

## `test_data/docsite/` - Crawl fixture site

- **index.html**, **offsite.html**, **guide/page1.html**, **guide/page2.html** and **guide/deep.html** - Static site served with `python -m http.server 8799` for the documentation-crawl manual test: `index` and `guide/deep` carry needle tokens (the latter is reachable only at crawl depth 2), `guide/page2` has none and only raises the page count, `offsite` links to another domain the crawler must not follow.

## `test_data/mcp/` - MCP stub servers

- **mcp_core.py** - Shared JSON-RPC logic of the offline MCP stubs (`StubServer`, `PROFILES`: legacy, docs, context7, terminal, notes, flaky); every tool answer carries a needle that is a salted SHA-256 digest of the call (`receipt_for`), so a match on disk proves a real round trip.
- **context7_fixture.py** - Invented corpus and behaviour of the `context7` profile: library search then docs by `/owner/repo` id, deliberately ambiguous `ktor` ids, and the 401 / 429 / 202 / 404 failure modes; the API key in it is a fake value.
- **stub_server.py** - stdio front end over `mcp_core` (newline-delimited JSON-RPC, Refio server type `STDIO`); default profile `legacy`.
- **stub_http.py** - HTTP front end for `HTTP_STREAMABLE`; `--dialect refio` answers with plain JSON, `--dialect spec` with an SSE-framed body and an `Mcp-Session-Id` header.
- **stub_sse.py** - SSE front end for `HTTP_SSE`; `--dialect refio` uses one URL for the stream and POSTs, `--dialect spec` announces a separate POST endpoint and delivers responses over the stream.

## Local execution

`core/services/turn/LocalExecution.kt` holds turn-local tool selection, editing strategy, progress, recovery and pending file checks. `tools/e2e/calibrate.py` compares saved runs without invoking a model.
