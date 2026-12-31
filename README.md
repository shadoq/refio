# RefIo

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![IntelliJ](https://img.shields.io/badge/IntelliJ-2024.2+-orange.svg)](https://www.jetbrains.com/idea/)
[![Changelog](https://img.shields.io/badge/changelog-unreleased-green.svg)](CHANGELOG.md)
[![Stage](https://img.shields.io/badge/stage-early--active-yellow.svg)](docs/ROADMAP.md)
[![Website](https://img.shields.io/badge/web-refio.dev-blue.svg)](https://refio.dev/)

## Choose how to run Refio

Refio is a local-first coding assistant for IntelliJ IDEA and the terminal. The native plugin and the CLI share the same engine, project permissions and session store. Start with the [quickstart](QUICKSTART.md) or choose a workflow below.

| I want to | Start here | Where to review the result |
|---|---|---|
| Work in the editor | [IntelliJ plugin](#intellij-plugin) | RefIo tool window and editor diffs |
| Work interactively in a terminal | [TUI](#terminal-user-interface-tui) with `refio -p .` | F4 Changes, F2 Steps, F3 Context |
| Run a request from a script | [Headless CLI](#headless-cli) | Progress on stderr and a JSON report |
| Review a patch before applying it | [Background jobs](docs/overview.md#background-jobs) | `/jobs diff <id>` or `refio --jobs diff --job-id <id>` |
| Use JetBrains AI Assistant or Zed | [Agent Client Protocol](QUICKSTART.md#use-an-acp-client) with `refio --acp` | The client displays the conversation and approvals |

**Development status** - Early and actively developed. See the [changelog](CHANGELOG.md) for released and unreleased changes and the [roadmap](docs/ROADMAP.md) for future work.

---

## More than a coding agent: a workbench for building agents

The coding agent is one use of the engine, not the whole point. The same `:core` - turn loop, tools, context pipeline, subagents, MCP, headless runner - is a **workbench for building, running, and hardening agents of your own**, coding or not.

**Build a whole agent workflow, declaratively.**

- **Define an agent** as Markdown + YAML in `.refio/agents/*.md`: its system prompt, the tools it may touch, its model (Claude Code compatible format).
- **Compose agents.** Multi-agent A2A with per-agent inboxes (`send_message` / `answer_message`) lets agents hand work to each other; subagent invocation (`invoke_subagent`, nested up to depth 3) isolates a sub-task in its own context window - useful for keeping a small local model's context clean.
- **Give them tools.** Built-in file / grep / terminal / http / code-runner, plus any MCP server (STDIO or HTTP/SSE) you plug in. An agent does not have to be about code - point the tools at whatever your workflow needs.
- **Steer them.** Project instructions (`AGENTS.md`, `.refio/rules/*.md`), per-mode tool permissions, no-egress, cost ceilings.

**Run any agent headless, and assert on the result.**

The CLI runs the exact same loop as the IDE, but scriptable:

```bash
./cli/build/install/cli/bin/cli --headless --project <dir> --mode AGENT \
  --prompt-file task.md --output json --output-file run.json
```

| Headless option | Effect |
|---|---|
| `--prompt` or `--prompt-file` | Supply the request inline or read it from a file |
| `--model <provider/model>` | Select a model for the run, including editing and subagent calls. An explicit `--config ui.selected_model=...` wins |
| `--config key=value` or `--config-file <file>` | Override settings for this run. Inspect them with `--print-config` |
| `--refio-home <dir>` | Use a separate database and user configuration |
| `--context-ref @file:...` | Attach context to the request |
| `--max-cost <usd>` | Set a session cost ceiling |
| `--trust` or `--no-trust` | Control project commands for one run. See [project trust](docs/config.md#project-trust) |
| `--auto-approve "<regex>"` | Limit automatic approval to matching commands. Refio checks each command from its program name |
| `--no-egress` | Restrict model, embedding, web and MCP HTTP traffic. [Host processes](PRIVACY.md#no-egress-mode) need separate controls |
| `--mcp-server <json>` or `--mcp-probe` | Declare a server for the run or inspect exposed tools |
| `--multi-agent <yaml>` | Run a set of agents with dependencies |
| `--until "<cmd>"` or `--goal "<condition>"` | Repeat AGENT rounds within `--max-rounds` and `--max-hours` |
| `--attempts N` and `--attempt-isolation` | Compare independent attempts using `worktree` or `sequential` isolation |
| `--resume <taskId>`, `--continue` or `--fork <taskId>` | Reopen a session, continue the latest or work in a copy |
| `--output json --output-file run.json` | Save a report. `--debug-level` accepts `minimal`, `standard`, `full` or `judge` |

Progress goes to stderr. Add `-v` for live tokens. The CLI writes its trace to `~/.refio/refio-cli.log`. A headless turn exits with code 0 on `SUCCESS`.

`run.json` carries the full record - status, tokens, cost, every tool call, errors, warnings. That turns an agent run into something you can **test**, not just watch. The e2e harness (`tools/e2e/e2e-run.*` + `test_data/e2e/`) is exactly this: scenarios that drop an agent into a throwaway project and assert on the **final state** (right file changed, build green, files it must not touch left intact) rather than on the path it took. `e2e-run.sh --list` shows the scenarios, `--self-test` checks the assertion engine without any LLM call, `--model <provider/model>` compares models on the same task (all at a 64k Ollama context window by default), and `E2E_OUT_DIR=<dir>` keeps every `run.json` plus a `results.jsonl` verdict record. The benchmark harness, which runs the same prompt across many models to compare how they behave, lives on the `benchmark` branch: it extends this one with the result data and the review viewer.

**Build agents with agents.**

Because an agent run is *measurable*, a coding agent can drive the loop on RefIo itself: run the e2e gate, read `run.json`, judge regressions (LLM-as-judge), and propose fixes in an isolated worktree - turning "is the agent getting better?" from a hunch into a delta against a baseline. This eval-driven, self-improving loop is the near-term direction (the CLI already aggregates repeated e2e runs into a pass-rate verdict with `--gate <out-dir>`, optionally against a per-scenario baseline), built on the headless runner and harness that already exist.

> **Honest scope.** The subagents, multi-agent inboxes, MCP tools, headless runner and the e2e / benchmark harnesses are here today - you can build and test a non-coding agent workflow now. The *closed* self-improvement loop (an agent that hardens RefIo from its own eval results) is specced and partly built, not finished - see the [Roadmap](docs/ROADMAP.md) Phase 1.

---

## Three modes

**Chat** - Ask questions about your code. Full project context via `@mentions`. No tools, no file changes.

**Plan** - Explore the project with read-only tools and get a proposed approach. Switch to Agent to apply changes.

**Agent** - Full read/write with automatic file snapshots. Per-tool, per-mode permissions (`ON` / `ASK` / `OFF`). Rollback via `SnapshotService`. Visible tool calls.

Plus built-in **subagents** for specialized tasks (`@code-reviewer <task>`, `@security-engineer <task>`, …) and custom ones as Markdown + YAML in `.refio/agents/`.

---

## Quick start

### IntelliJ plugin

```bash
# 1. Install Ollama + models (for local-first setup)
ollama pull nomic-embed-text       # optional for local semantic search
ollama pull qwen3.5:9b             # small & fast, good for laptops
# or for bigger hardware:
ollama pull qwen3.5:35b
ollama pull qwen3.5:122b

# 2. Build & install plugin
git clone https://github.com/shadoq/refio.git && cd refio
./gradlew :intellij-plugin:buildPlugin   # → intellij-plugin/build/distributions/refio-*.zip
# Install ZIP via: Settings → Plugins → Install from Disk

# 3. Or run in sandbox IDE for development
./gradlew :intellij-plugin:runIde
```

Open **View > Tool Windows > RefIo**, select a model and try CHAT. From the editor, console or test tree, **Fix with Refio** and **Explain with Refio** prepare an editable prompt.

To review each edit after an AGENT turn, enable **Settings > General > Interface > Accept or reject agent edits one by one**. Edits are already on disk when the panel appears below the last answer. Reject restores the earlier text when the file still matches. For semantic search, see [indexing settings](QUICKSTART.md#optional-semantic-search).

### Terminal: install the standalone CLI (no Java needed)

Each release ships a self-contained `refio` for macOS (arm64, x64), Linux (x64, arm64) and Windows (x64), with its own trimmed Java runtime.

```bash
# macOS / Linux: installs into ~/.local/share/refio and links ~/.local/bin/refio
curl -fsSL https://raw.githubusercontent.com/shadoq/refio/main/tools/install/install.sh | sh

# Windows (PowerShell): installs into %LOCALAPPDATA%\Programs\refio and adds it to the user PATH
irm https://raw.githubusercontent.com/shadoq/refio/main/tools/install/install.ps1 | iex

refio --project /path/to/your/project
```

The scripts check the archive's SHA-256 before unpacking. `REFIO_VERSION=0.0.2.4` picks a release, `REFIO_INSTALL_DIR` / `REFIO_BIN_DIR` change the folders, and `REFIO_ARCHIVE=<file>` installs an archive you already have. To uninstall, delete the install folder and the `refio` link.

Build the same archive yourself (Gradle running on JDK 21 or newer, for the platform you build on):

```bash
./gradlew :cli:refioArchive      # → cli/build/refio-dist/refio-<version>-<os>-<arch>.tar.gz (.zip on Windows) + .sha256
REFIO_ARCHIVE=cli/build/refio-dist/refio-<version>-<os>-<arch>.tar.gz sh tools/install/install.sh
```

### Terminal (TUI) from source

```bash
./gradlew :cli:installDist
./cli/build/install/cli/bin/cli --project /path/to/your/project

# Options
./cli/build/install/cli/bin/cli --project . --mode AGENT --model ollama/qwen3.5:35b --no-egress
```

From a source checkout, use `./refio` (Windows PowerShell `.\refio.bat`) after `:cli:installDist` wherever the examples use `refio`.

### Headless CLI

```sh
refio -p . --print-config
refio -p . --headless --mode PLAN --model ollama/qwen3.5:9b --no-egress --prompt "Find the entry points and explain the startup sequence" --output json --output-file run.json
```

The first command shows the effective configuration without a model call. The second runs a turn. Use `--prompt-file request.md` for multiline input and `--resume <taskId>` with another prompt to continue. AGENT can edit the project directly. [Quickstart](QUICKSTART.md#run-a-scripted-request) covers approvals, limits and reports.

---

## What's under the hood

**Execution modes** - Chat goes straight to `ChatService`; Plan and Agent run through the `AgentTurnLoop` with iteration limits, output-hash repetition tracking, error-rate circuit breaker, and **content-chanting detection** (Gemini CLI's loop-detection pattern - aborts when the model repeats the same word phrase 10+ times consecutively).

**`/goal`** - set an explicit completion condition for the active task (`/goal all tests in src/test pass`). A `NextSpeakerJudgeGuardian` (Gemini CLI's `checkNextSpeaker` pattern) runs after each terminal-of-turn moment in AGENT mode: the configured judge checks whether the goal is *demonstrably* met against transcript evidence, or pushes the loop back into another iteration with a nudge re-injecting the goal text. Closes the failure mode where weak models stop mid-task ("Done.") after a single step. Works in both TUI and IntelliJ; condition persisted on the task row across restarts.

**`/until` and `/long`** - tasks that outlast one turn. `/until npm test` makes the next message run in rounds: each round is a normal AGENT turn, after it Refio runs the command in the project and, while it fails, starts another round with the end of the command's output and the open plan steps. `/goal <condition>` plus `/long on` does the same with the completion judge instead of a command. `/long rounds N` and `/long hours H` set the limits (by default 12 rounds and 4 hours of work), and a task also stops after 3 rounds in a row without progress. Typed while the loop runs, these commands apply from its next round, and `/long off` ends it after the current one. The run's state lives in the database, so `--resume <taskId>` continues it after a crash, Ctrl+C or a used-up limit (with the same allowance again), and `.refio/progress.md` in the project shows the rounds, the plan and the next step. A turn that stops on its time or step limit or on a guardrail leaves a handoff note (done, left, next step, files) that the next turn starts from.

**Multi-agent workflows** - `--multi-agent <yaml>` runs agents with `depends_on`; a dependent agent's task gets each dependency's status, changed files and report. Run limits: `on_failure` (`skip` the dependents of an agent that did not complete, the default; `stop` everything not started yet; `continue`), `max_minutes`, `max_cost`, `max_parallel`; per agent `profile` (a subagent definition: its prompt, tools and step limit), `max_iterations` and `max_minutes`.

**Tool system** - up to 37 built-in tools including file operations, text and session search, terminal commands, HTTP, code execution, subagent invocation and `check_code`, which checks changed files for errors in up to three steps: syntax (tree-sitter: JS, TS, HTML, CSS, Java, C, C++, Rust, Go, Python), a run of HTML pages in a headless installed Chrome, Edge or Chromium (`REFIO_BROWSER=<path>` points at the browser when it is not found), and the project's compiler or build (AGENT mode only, because builds write to the project). Per-mode permissions via `ToolPermissionsService`. Session-scoped approval via `ToolApprovalService`.

**Context system** - `@mention` providers for directing context, RAG with semantic chunking (9 language analyzers: Kotlin, Java, Python, TypeScript, Go, Rust, C++, HTML, CSS), token budget scaled to the active model's context window, tool-result compression with graceful step-down (FULL → DETAILED → SUMMARY) when context fills up. Conversation compaction at ~80% of the conversation budget. **Content-aware diff compression** elides the body of large pure-create diffs (a 700-line `+`-only generated file collapses to head + tail + a `memory(get_subtask_output)` recovery hint) - the wrap-up turn no longer pays for the file the agent just wrote.

**Security layers** - `PathSandbox` with symlink resolution + parent-chain check + TOCTOU revalidation. `CommandRule` (regex `ALLOW` / `BLOCK` / `ASK`). Secret redaction in logs. `detectSensitiveLogging` Gradle task fails the build if an API-key pattern appears in a log statement.

**Models** - 9 providers including Ollama, LM Studio, Infergenic, OpenAI, Anthropic, Gemini, OpenRouter, Custom OpenAI, Z.AI. Universal tool-calling protocol works with models that lack native function calling; native function calling is now wired across the OpenAI-compatible adapters (OpenRouter / Z.AI / Generic OpenAI / LM Studio) too. Models that fail the native-tools probe are remembered across restarts via `models.native_tools_fallbacks`, so users don't pay the probe cost on every fresh process. **Anthropic prompt-prefix caching** - the system prompt is split at a stable/volatile boundary and the stable prefix carries a `cache_control: ephemeral` marker; subsequent turns in the same 5-minute window are billed at the cache-hit rate (~10% of normal input cost).

**Extensibility** - subagents as Markdown + YAML (Claude Code compatible format). MCP protocol support (STDIO + HTTP/SSE) with built-in presets. Project instructions via `AGENTS.md`, `.refio/agent.md`, `.refio/rules/*.md` with glob-based activation. Skills (`<name>/SKILL.md` under `.refio/skills/`, `.claude/skills/`, `.agents/skills/` or `~/.refio/skills/`, called with `/name`), memory across sessions (`.refio/memory.md`, `~/.refio/memory.md`), hooks in `config.yaml` (see [docs/config.md](docs/config.md)). `.aiignore` for RAG exclusions.

**Shared execution** - `MessageTurnRunner` handles messages from IntelliJ, the TUI, the headless CLI and ACP. See [the execution paths](docs/ARCHITECTURE.md#entry-points).

---

## Status & known limitations

Honest assessment - developers deserve to know what they're looking at:

- **Orchestration is a light mode dispatch**, not a deep agent engine. Chat calls `ChatService` directly; Plan and Agent share the `AgentTurnLoop`.
- **Multi-agent A2A messaging is now wired** via per-agent inboxes (`AgentInboxRegistry` + `AgentMessageInbox`). `send_message` enqueues to a peer's inbox; the peer reads it on the next turn via the prompt builder; `answer_message` replies to a specific inbound message. Integration-tested but still maturing - production-grade orchestration coverage is incomplete.
- **Working directory** - Ordinary turns edit your checkout. Attempts can use separate Git worktrees. Background jobs start from the queued commit and produce a patch for explicit review.
- **Planning loop is basic.** Plan mode works, but no plan-refinement iterations (plan → execute → evaluate → refine → continue) yet.
- **Security layers are pragmatic v1.** Working, but this is defense-at-depth-MVP, not hardened multi-layered security.
- **No agent dashboard.** Tool calls are visible in the chat stream and multi-agent runs get an agents graph panel in the IDE, but there is no dedicated command center UI for long-running tasks.
- **Small community, fast changes** - v0.0.x. Breaking changes possible pre-1.0. Not yet battle-tested at scale.

See [**docs/ROADMAP.md**](docs/ROADMAP.md) for where each of these is heading.

---

## Features

- **@mentions** - `@file`, `@folder`, `@image`, `@codebase` (RAG), `@grep`, `@diff`, `@commit`, `@problems`, `@terminal`, `@docs`, `@url`, `@clipboard`, `@current`, `@recent`, `@open`, `@rules`
- **RAG-powered semantic search** - optional project indexing with 9 language analyzers; each project's index in its own SQLite file, `~/.refio/data/rag/<folder>-<hash>.sqlite`; circuit breaker for graceful degradation
- **Tool library** - up to 37 built-in tools across reading/search, web/HTTP, system, editing, execution and delegation groups (`check_code`, `http_request`, `run_code`, `invoke_subagent`, `delegate_to_strong_model`, and more), with per-mode permissions (PLAN gets the read-only subset, AGENT the full set)
- **LLM providers** - Ollama, OpenAI, Anthropic, Gemini, OpenRouter, LM Studio, Infergenic, Custom OpenAI, Z.AI
- **Model presets** - fill all model slots in one step (Settings > Models in the IDE and TUI): Economy / Balanced / Max for Anthropic and OpenAI, Economy / Balanced for Gemini, Z.AI GLM 5.4, Ollama Qwen 4, Qwen 3.8, Qwen 3.5, Gemma 4, GPT-OSS, Local + Claude; your own under `models.presets` in `config.yaml`
- **Shell commands without the model** - `!<command>` runs a command in the project directory and adds it and its output to the conversation; `!!<command>` then asks the model about the output at once (TUI and IDE)
- **MCP protocol support** - STDIO + HTTP/SSE, with built-in presets (GitHub, PostgreSQL, Brave Search, …)
- **Built-in subagents** - specialized roles invocable with `@agent-name` at the start of a message
- **Project instructions** - `AGENTS.md`, `.refio/agent.md`, `.refio/rules/*.md` (glob-activated)
- **Custom subagents** - define your own in `.refio/agents/*.md` (a name may not be one of the `@` context words such as `file`, `diff` or `codebase`)
- **Token budgeting** - per-section context limits scaled to the active model
- **File snapshots** - automatic backup before every write operation, zlib compressed with SHA-256 dedup
- **Auto-compaction** - prevents context overflow during long agent sessions
- **Parallel tool execution** - READ_ONLY tools run concurrently (~2-3x faster for multi-file analysis)
- **`/goal` command** - explicit completion condition with LLM-judged verification (Claude Code parity, AGENT-only); content-chanting detection aborts runaway generation loops
- **Anthropic prompt caching** - stable system-prompt prefix marked with `cache_control: ephemeral`; subsequent turns ~10% of normal input cost
- **Multi-agent A2A** - per-agent inboxes, `send_message` / `answer_message` tools
- **Native Swing UI + TUI** - IntelliJ Swing components and standalone terminal interface, no WebView

---

## Terminal User Interface (TUI)

RefIo ships a standalone CLI with a full-screen TUI that mirrors the IntelliJ plugin GUI - works in any terminal emulator.

### Layout

```
┌─F1:Help│F2:Steps│F3:Context│F4:Changes│F5:Logs│F6:Debug│F7:API│F8:Files  F9:Set  F10:RAG  [CHAT|model] $0.02│5K tok─┐
├────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
│ ## Architecture                        │ Steps                                                            │
│                                        │                                                                  │
│ The project uses a layered            │  [OK] analyze_codebase                                           │
│ architecture:                          │  [OK] identify_patterns                                         │
│  1. API Layer (routers, api)           │  [>>] generate_report                                           │
│  2. Service Layer                      │  [ ] review_output                                               │
│  3. Domain Layer                       │                                                                  │
│                                        │                                                                  │
│────────────────────────────────────────│                                                                  │
│ [CHAT]                                 │                                                                  │
│ > your message here_                   │                                                                  │
└────────────────────────────────────────┴──────────────────────────────────────────────────────────────────┘
```

### Features

- **Layout that follows the terminal** - from 180 columns a sidebar, the chat and a right column (STEPS over CONTEXT); from 120 the chat and the right column; from 80 one pane at a time. Below 80x24 Refio says how much room it needs
- **Panels and screens** - F1 Help, F2-F3 and F5-F8 panels (Steps, Context, Logs, Debug, API, Files), F4 Changes (diffs per turn and for the session), F9 Settings, F10 RAG panel
- **Approval inside the conversation** - a tool set to ASK shows its diff at the end of the chat with the choices `y` once, `a` allow this tool in this folder for the session, `d` full diff, `n` say what to change
- **Plain terminals** - `NO_COLOR=1` turns colours off (focus and selection stay visible in bold and reverse video), `REFIO_ASCII=1` draws frames and status marks in plain ASCII
- **Colour themes** - 11 TUI themes (default, nord, dracula, gruvbox, tokyo-night, catppuccin, one-dark, monokai, everforest, solarized-light, github-light): `/theme` lists them, `/theme <name>` or `/theme next` switches at once, Settings (F9) > Theme lists them, ↑↓ previews and Enter keeps; saved as `ui.tui_theme`
- **Two input modes** - raw TTY (real terminal) and line mode (IDE terminal, pipes)
- **`@context` autocomplete** - typing `@` opens a popup with context prefixes
- **Settings screen** - 11 sections covering providers, models, prompts, context/RAG, MCP, tools (grouped by what they do), subagents; every change is saved at once
- **Resize-responsive** - UI adapts to terminal window size changes in real time

### Keyboard shortcuts (selection)

| Key | Action |
|-----|--------|
| F1 | Help screen |
| F2-F8 | Panels (F4 is the Changes screen) |
| F9 / Ctrl+S | Settings |
| Shift+Tab | Cycle mode (Chat → Plan → Agent) |
| Ctrl+O | Select model |
| Ctrl+T | Cycle reasoning effort through off, low, medium, high, xhigh and max |
| Ctrl+E | Toggle execution mode (AUTO / INTERACTIVE) |
| Ctrl+N | Toggle no-egress mode |
| Ctrl+W | New session |
| Alt+H | Browse session history |
| Ctrl+L | Continue conversation |
| Ctrl+D | Summarize conversation |
| Ctrl+Y | Copy selected (or last) message |
| Ctrl+V / Alt+V | Attach the clipboard image (saved to `.refio/images`, added as `@image:`); also `/paste-image` |
| Ctrl+P / Ctrl+B | Select the previous / next message or tool call; Space expands a tool's output, `o` opens all of it, `v` shows a whole message |
| Ctrl+R | Expand or fold the last tool group (the selected tool row when one is selected) |
| `@` / `/` | Context and subagent (`@name <task>`) / command, skill and template suggestions |
| `!<command>` | Run a shell command in the project directory without the model; the command and its output join the conversation (BLOCK rules still apply) |
| `!!<command>` | Same as `!<command>`, then ask the model about the output at once |
| `/continue` `/compact` (`/summarize`) `/context` `/plan` `/model` `/new` (`/clear`) `/resume` `/effort` `/config` (`/settings`) `/help` `/quit` (`/exit`) | Same as Ctrl+L, Ctrl+D, F3, PLAN mode, Ctrl+O, Ctrl+W, Alt+H, Ctrl+T, F9, F1, Ctrl+Q (a prompt template with the same name wins) |
| `/mode chat\|plan\|agent` `/status` (`/cost`) `/mcp` `/agents` `/skills` `/export [file]` `/theme [name\|next\|prev]` `/rag-search <query>` | Switch mode; model, tokens, cost and context; MCP settings; list subagents; list skills; conversation to Markdown; colour theme; search the index, matches in the RAG panel |
| `/changes` `/rewind` `/undo` `/fork` `/memory` | Files changed per turn and in the session (F4); go back to an earlier turn; undo the last turn that changed files; continue in a copy of the session; show the memory files |
| `/init` | Template: the agent writes or updates AGENTS.md for the project |
| `/<unknown>` | Reported as an unknown command instead of being sent to the model |
| `c` / `s` / `l` / `m` | When an answer was cut off at the output limit (prompt empty): continue / split into steps / raise the limit and continue / switch model |
| `/goal <condition>` | Set completion condition (AGENT mode); `/goal` shows status, `/goal clear` removes |
| `/until <command>` | Long task: the next message runs in rounds until the command exits 0; `/until` shows status, `/until off` removes the command |
| `/long on\|off\|rounds N\|hours H` | Long task with the `/goal` condition, or the task's limits; `/long` shows status |
| `/search <words>` | Search earlier conversations in this project |
| `/trust` and `/trust off` | Review or revoke trust in project commands |
| `/rules` and `/rules suggest` | Inspect terminal approvals and suggested command rules |
| `/attempts N` and `/attempts off` | Compare independent attempts or return to a single run |
| `/bg <request>` and `/jobs` | Queue an AGENT request or inspect jobs. Start `refio -p . --jobs work` in a separate terminal |
| Ctrl+Q | Quit |

### Architecture

The TUI is built with **Mordant 3.0.1** (ANSI rendering) and **JLine3 3.26.3** (raw input), following an MVVM pattern. Same `:core` as the IntelliJ plugin.

---

## Configuration

```yaml
# ~/.refio/config.yaml
providers:
  ollama:
    endpoint: "http://localhost:11434"
  anthropic:
    apiKey: "sk-ant-..."

models:
  defaults:
    chat: "ollama/qwen3.5:9b"
    coding: "ollama/qwen3.5:35b"
    embedding: "ollama/nomic-embed-text"
```

See [docs/config.md](docs/config.md) for full configuration reference.

---

## Project status

| |                                          |
|---|------------------------------------------|
| **Build version** | `refioVersion` in [gradle.properties](gradle.properties) |
| **Stage** | Early-stage - active development         |
| **License** | MIT                                      |
| **Community** | Small, growing - PRs and issues welcome  |
| **Change cadence** | Fast. Breaking changes possible pre-1.0. |

---

## Documentation

- [Quickstart](QUICKSTART.md) - first session, command examples and troubleshooting
- [Contributor onboarding](docs/onboarding.md) and [source map](docs/files.md)
- [**Roadmap**](docs/ROADMAP.md) - where the project is heading
- [Architecture Reference](docs/ARCHITECTURE.md) - internal architecture, components, data flows
- [Technical Overview](docs/overview.md) - execution paths, storage and terminal controls
- [Configuration Guide](docs/config.md) - full configuration reference
- [Changelog](CHANGELOG.md) - version history
- [Privacy](PRIVACY.md) - local storage, cloud behavior, no-egress mode, secret handling

---

## Contributing

Early-stage projects benefit enormously from contributions. Good entry points:

- **Issues & discussions** - bug reports, design questions, feature requests
- **Roadmap items** - see [docs/ROADMAP.md](docs/ROADMAP.md) for open areas
- **Docs & onboarding** - always useful, low-friction contributions
- **Tests** - the `:core:jacocoTestCoverageVerification` gate enforces coverage

```bash
./gradlew :intellij-plugin:runIde       # Run in sandbox IDE
./gradlew :intellij-plugin:buildPlugin  # Build plugin ZIP
./gradlew :cli:installDist              # Build standalone CLI
./gradlew test                          # Run all tests
./gradlew :core:check                   # Tests + coverage gate
./gradlew :intellij-plugin:check        # Includes detectSensitiveLogging
```

**Prerequisites:** JDK 21; IntelliJ IDEA 2024.2+; a configured embedding provider for optional semantic search.

---

## License

MIT License. See [LICENSE](LICENSE).
