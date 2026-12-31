# Stack: Kotlin/JVM, Gradle, Exposed + SQLite, Ktor client, IntelliJ Platform, Clikt + Mordant

This project's own rules for its stack, read from the code on 2026-12-15. Whoever writes or tests code here reads this file first. Commands and module layout are in `AGENTS.md`; per-file detail in `docs/files.md`.

## Find your way

- Build, tests and the single-test form are under "Build Commands" in `AGENTS.md` (source: `*/build.gradle.kts`, `.github/workflows/test.yml`). What CI runs on every push is `./gradlew check`: tests of all three modules, the Jacoco gate of `:core` (`minimum = 0.50` in `core/build.gradle.kts`) and `detectSensitiveLogging` of `:intellij-plugin`.
- Versions come from the build files: Kotlin plugin 2.3.20 with `apiVersion` / `languageVersion` 1.9 (`core`, `intellij-plugin`); JDK 17 toolchain for `:core` and `:cli`, JDK 21 for `:intellij-plugin`; Ktor 2.3.7, Exposed 0.46.0, sqlite-jdbc 3.44.1.0, Caffeine 3.1.8 (`core/build.gradle.kts`); Clikt 5.0.2, Mordant 3.0.1, JLine 3.26.3 (`cli/build.gradle.kts`); IntelliJ Platform Gradle Plugin 2.14.0 (`settings.gradle.kts`).
- Read first: `core/api/CoreApiRouter.kt` and `core/api/modules/DomainRouters.kt` (what exists and how it is wired), then the flow chains in `docs/overview.md`, section 14.

## Where things go

- IDE-independent logic goes to `:core` (`core/src/main/kotlin/pl/jclab/refio/core/`); `:core` has no IntelliJ dependency. IDE code goes to `:intellij-plugin`, terminal code to `:cli`; both depend on `:core`, never on each other.
- A new tool: a class in `core/tools/implementations/` implementing `Tool` (`core/tools/base/Tool.kt`). Most are registered in `core/tools/base/ToolFactory.kt`; system tools in `core/api/modules/SystemToolsRegistrar.kt`, and `project_memory`, `session_search`, `skill`, `batch` and `rag_search` in `core/api/modules/CoreApiRouterBootstrap.kt`, some only when a config switch is on. File-editing tools extend `core/tools/base/FileTool.kt` for sandbox and lock handling.
- A new table: usually `core/db/<Name>Table.kt` (some files hold several: `AgentTables.kt`, `RagTables.kt`), its repository in `core/db/repositories/`, created by `DatabaseFactory`; a change to an existing table is a new `core/db/migrations/V<N>....kt`, idempotent through `SqliteIntrospection` (`tableExists` / `columnExists`).
- A new config key: `core/config/ConfigKeys.kt`, documented in `docs/config.md`.
- New domain behaviour exposed to the UIs goes through one of the domain routers in `core/api/routers/`; `CoreApiRouter` gets no business logic.

## Validation at the boundary

- File paths from the model pass `PathSandbox` (`core/tools/PathSandbox.kt`); terminal commands pass `CommandRule` / `ShellCommandAnalyzer` (`core/tools/security/`); outbound HTTP passes `NetworkPolicy` (`core/security/`).
- Tool arguments arrive as a map; a tool rejects bad input by returning `ToolResult.error(...)` (242 calls in `core/src/main`), not by throwing.
- Config from YAML is parsed by `ConfigKeys` parsers; `--config` overrides fail loud on unknown keys (`core/config/RunConfigOverrides.kt`).

## Data access

- Exposed DSL only (`Table.insert`, `select`, `update` inside `transaction { }`); no DAO entities under `core/db/`.
- Repositories open their own `transaction { }` (e.g. `TaskRepository.create`); no file outside `core/db/` calls `insert`, `update` or `deleteWhere` on a table.
- One shared SQLite database (`~/.refio/data/database.sqlite`) plus one RAG file per project (`core/db/RagDatabases.kt`). Only without a RAG directory (in-memory databases, tests) are the RAG tables created in the main database (`DatabaseFactory.kt`, `ragTables`).
- Primary keys: task-like tables use `varchar(36)` UUID strings with `clientDefault { UUID.randomUUID().toString() }` (`TasksTable`); RAG tables are `IntIdTable`; `ConfigTable` and `MCPServersTable` have composite keys; `TaskStateTable` is keyed by the task id.

## Errors

- Provider and LLM failures are `RefioError` subclasses (`core/errors/RefioError.kt`: `MalformedResponse`, `ProviderNotConfigured`, `LLMError`, `LLMTimeout`, ...); elsewhere code throws `IllegalArgumentException` (131) or `IllegalStateException` (59) for programming errors.
- Logging goes through `dualLogger(component)` (`core/logging/`), which writes to SLF4J and to the UI log sink; about 200 files of `core/src/main` use it. `SecureLogger` redacts secrets; `detectSensitiveLogging` fails the plugin build when a key could reach a log line.

## Time, money, identifiers

- Timestamps are epoch milliseconds from `System.currentTimeMillis()` stored as `Long` (108 files); `java.time.Instant` appears in 16 files.
- Costs are `Double` in USD (`cost...: Double`, 49 declarations); there is no `BigDecimal`.
- Identifiers are UUID strings.

## Tests

- JUnit 5 with `kotlin.test` assertions (about 325 test files; JUnit `Assertions` in about 47) and MockK 1.13.8 (about 125).
- Test names are backtick sentences: all but one of about 3290 `@Test` functions.
- Coroutines: `runTest` (64 files) and `runBlocking` (76) both in use.
- Tests live in `core/src/test/kotlin/` and `cli/src/test/kotlin/`, mirroring the source packages; `:intellij-plugin` declares JUnit but the logic it relies on is tested in `:core` (`AGENTS.md`).
- Databases in tests are real SQLite, not mocks: mostly in-memory through `core/src/test/kotlin/pl/jclab/refio/testutil/TestDatabase.kt`, some on a temporary file (`@TempDir`, about 50 files) or through `DatabaseFactory.init` on a temporary directory; about 25 test files mock a repository class instead.
- No test calls a real LLM provider; providers are faked with MockK or Ktor's `MockEngine` (21 test files) (inferred: from these fakes; no test was run).

## Traps

- `apiVersion` / `languageVersion` are pinned to 1.9 although the compiler is 2.3.20: a language feature newer than 1.9 does not compile.
- `:core` targets JDK 17: a JDK 21 API used in `:core` compiles in the IDE module but fails in `:core` and `:cli`.
