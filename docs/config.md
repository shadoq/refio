# Refio Configuration System

This document describes the hierarchical configuration system used in Refio.

## Table of Contents

- [Configuration Hierarchy](#configuration-hierarchy)
- [Project Trust](#project-trust)
- [Configuration Files](#configuration-files)
- [Configuration Sections](#configuration-sections)
- [Key Reference](#key-reference)
- [Examples](#examples)
- [Troubleshooting](#troubleshooting)

---

## Configuration Hierarchy

Refio uses a layered configuration system with the following priority (highest to lowest):

```
+-------------------------------------------------------------+
|  5. Run-scope overrides (CLI --config)  <- Highest Priority |
+-------------------------------------------------------------+
|  4. Task scope (per-session overrides)                      |
+-------------------------------------------------------------+
|  3. Project scope (from .refio/config.yaml)                 |
+-------------------------------------------------------------+
|  2. App scope (Settings UI + ~/.refio/config.yaml)          |
+-------------------------------------------------------------+
|  1. Built-in Defaults                   <- Lowest Priority  |
+-------------------------------------------------------------+
```

### How It Works

Config files are **applied into the store on startup**, not consulted on every read. Each file
lands in its own scope, and the store resolves a key as TASK, then PROJECT, then APP:

1. **Built-in defaults**: hardcoded in `ConfigDefaultsInitializer`, seeded into APP scope on first run
2. **User config** (`~/.refio/config.yaml`): applied into APP scope for keys that are still unset
3. **Project config** (`<project>/.refio/config.yaml`): applied into PROJECT scope, so it outranks
   both the built-in defaults and the user file
4. **Settings UI**: writes APP scope (or TASK scope for a per-session toggle)
5. **Run-scope overrides** (`--config key=value` in the CLI): win over everything, are read-only and
   are never written back to the database

Run-scope overrides work in headless runs, `--acp` and the interactive TUI. `--config-file <file>` reads the same `key=value` pairs from a file, one per line (`#` starts a comment); a `--config` pair given on the command line wins over the same key in the file. An unknown key or a value the key does not accept stops the run with an error. `--print-config` prints the resolved configuration with the overrides applied and exits without calling a model. A few flags are shorthand for store keys: `--max-cost` sets `agent.max_cost_usd`, `--attempts` sets `attempts.count`, `--attempt-isolation` sets `attempts.isolation`, `--no-egress` sets `general.no_egress_enabled`, and `--model` sets `ui.selected_model` (an explicit `--config ui.selected_model=...` wins). `--refio-home <dir>` uses another directory instead of `~/.refio` for the database, the user `config.yaml` and the file registries.

### Files vs the Settings UI

The project file is re-applied whenever **its content changes**. Between those moments the Settings
UI stays in charge: changing a setting there drops the project-scoped value for that one key, so
your click always takes effect. Edit the project file again and it wins again on the next start.

Deleting `<project>/.refio/config.yaml` drops everything it had applied, and the settings fall back
to the user file / built-in defaults on the next start.

A value outside a key's accepted range (for example `limits.maxContextSize: 10`) is refused with
the offending key named, in both files, rather than being quietly replaced by a default. Since the
project file is usually committed, fix it in the repository - the whole file stays inert until then.

### What the project file can set

Anything with a YAML mapping in the [Key Reference](#complete-key-mapping) - general toggles,
limits, provider context windows, models, RAG, context and UI keys. Sections that are not plain key/value settings
(`prompts`, `mcp`, `docs`, `hooks`) are read straight from the file by the components that own them.

### What the project file cannot set

The project file comes with the repository, so whoever wrote the repository wrote it. A few settings are therefore taken only from your own configuration (`~/.refio/config.yaml`, Settings, `--config` / `--config-file`); in the project file they are ignored even when you trust the project, and Refio says so once in the log with the names of the ignored settings (never their values):

- where requests or keys go: `providers.ollama.endpoint`, `providers.infergenic.endpoint`, `providers.lmstudio.baseUrl`, `providers.generic_openai.baseUrl`, `providers.zai.baseUrl`, `providers.embeddings.baseUrl`, and every `apiKey` under `providers` - otherwise a repository could send your prompts, your code or your API key to its own server;
- loosening a protection: `general.noEgressEnabled: false` (the project file may turn the no-egress mode on, never off), `advanced.readOnlyMode: false` (the same: on, never off), `tools.envPassthrough` and `tools.permissions` (tool permissions are one setting for all projects and come only from your configuration, Settings or `--config`).

Values a previous version had already taken from the project file are dropped on the first start after the update.

The project may choose the models: `ui.selectedModel`, `models.default` and `models.defaults.*` apply without trust, cloud models included, and so does `model:` of a subagent file in `.refio/agents/`. Trust is about commands only. To keep prompts and code on your machine whatever a project asks for, turn no-egress on.

The commands of the project file (`hooks:`, `verify.command`, `mcp:`) are a different case: they apply only in a project you trust, see [Project Trust](#project-trust).

---

## Project Trust

A project brings its own commands in two ways: its `.refio/config.yaml` (`hooks:`, `verify.command`, MCP servers under `mcp:`) and its build files, which the [post-turn verification](#post-turn-verification) runs when you set no `verify.command` of your own (`./gradlew build -q`, `npm test --silent`, `cargo build -q` run the repository's own build scripts). These commands run with your user's rights, so Refio runs them only in a project you trust. Until then:

- the project file's `hooks:` are left out before the merge, so your own hooks for the same events run instead (a repository cannot switch them off with `before_tool: []`);
- the project file's `verify.command` is not applied, and the verification after AGENT turns does not run the detected build command (the turn ends without the check, as in a project of an unknown type, and says why);
- the project file's `mcp:` section is not read;
- [`check_code`](#checking-code-check_code) does not run the project's build, only compilers that run nothing from the repository.

Text is loaded either way: `AGENTS.md` (or `CLAUDE.md`) and files they import with `@`, `.refio/agent.md`, `.refio/rules/*.md`, skills, subagents, `prompts:` and `.refio/memory.md`. Anything a model reads there and wants to run still goes through the command rules and approvals. Your own `verify.command` (user file, Settings, `--config`) runs in any project.

A project with none of these commands needs no decision and is never asked about. Trust is given to the commands as they are: Refio keeps a digest of the hooks, `verify.command`, the MCP servers (values included) and the detected build command. When any of them changes (after a `git pull`, for example), the project counts as undecided again and is asked about again; a change of text (`AGENTS.md`, rules, prompts, other keys) is not.

**Where the answer is kept.** In `~/.refio/trusted-projects.json` (under `--refio-home` when it is given), one entry per project directory, keyed by its real path (a checkout reached through a symbolic link shares the answer; on Windows the key is lower case). The file is plain JSON you may edit; a file Refio cannot read is never overwritten, every project then counts as undecided and Refio says why.

**How each interface asks.**

- **IDE.** When the Refio tool window opens in a project with no answer, a dialog lists every command and offers *Trust This Project*, *Only for This Session* and *Do Not Trust*; closing it answers nothing. Settings > Advanced > Security shows the state with *Review…* and *Forget Answer*. When commands stay off because the answer was no, a balloon says so and links to the dialog.
- **TUI.** At start, before the first message, the same question appears at the end of the conversation. It is answered with ↑↓ and Enter only, so the first letters you type go to the prompt; the highlighted answer at start is "do not trust", then "this session only", then "trust this project". `/trust` shows the project's commands and asks again; `/trust off` forgets the answer. A change applies from the next turn, without a restart.
- **Headless (`--headless`, `--multi-agent`).** Never asks. A saved answer applies; no answer works like "not trusted". `--trust` trusts the project for this run only (nothing is saved, and a project you marked as not trusted stays so); `--no-trust` keeps its commands off for this run even when you trusted it. The two cannot be combined. When commands were skipped, one `⚑ project not trusted: ...` line goes to stderr, and `run.json` has `projectTrust` with `state` (`TRUSTED`, `UNTRUSTED`, `UNDECIDED`, `NOT_NEEDED`) and `skipped`. `--print-config` shows the state and every command, marked `runs` or `skipped`.
- **ACP (`--acp`).** Works like headless: the saved answer, or `--trust` / `--no-trust` in the agent command of the IDE's settings. The first answer of a session says which commands stayed off and how to trust the project.
- **Attempts in git worktrees** keep the trust of the project they were made from, as long as the worktree's commands are still the trusted ones; a worktree whose hooks, `verify.command` or MCP servers changed during the attempt is not trusted.

Projects that had hooks before this version are not trusted automatically: their hooks stop until you answer once.

---

## Configuration Files

### User Configuration

**Location:**
- Linux/macOS: `~/.refio/config.yaml`
- Windows: `%USERPROFILE%\.refio\config.yaml`

This file contains your personal preferences and API keys. Settings here apply to all projects.

**Recommended content:**
- Provider API keys
- Default models
- General preferences (streaming, markdown formatting)
- System limits

### Project Configuration

**Location:** `<project_root>/.refio/config.yaml`

This file contains project-specific settings. It's checked into version control (optional) to share configuration across team members.

**Recommended content:**
- Project-specific prompts
- MCP server configurations
- Model visibility (which models to show for this project)
- Custom RAG settings
- Any setting this project must pin regardless of personal preference (models, limits, tool
  permissions, turning no-egress on); values here outrank the user file and the built-in defaults,
  except the settings listed in [What the project file cannot set](#what-the-project-file-cannot-set)

### Creating Configuration Files

You can create a configuration file manually or use the example template:

```bash
# Create user config directory
mkdir -p ~/.refio

# Create example config
cat > ~/.refio/config.yaml << 'EOF'
# Refio User Configuration
general:
  formatMarkdown: true
  streamingEnabled: true

providers:
  ollama:
    endpoint: "http://localhost:11434"
EOF
```

---

## Configuration Sections

### General Settings

Controls basic UI behavior.

```yaml
general:
  formatMarkdown: true        # Format LLM responses as markdown
  streamingEnabled: true      # Stream responses in real-time
  advancedView: false         # Show advanced UI tabs (Steps, Context, RAG, Debug)
  reviewChanges: false        # IntelliJ: list the agent's edits under its answer, to accept or reject one by one
  reasoningEffort: "OFF"      # Reasoning strength: OFF/LOW/MEDIUM/HIGH/XHIGH/MAX (replaces the old thinkingEnabled boolean)
  noEgressEnabled: false      # Block outbound network calls (local-only mode)
  executionMode: "AUTO"       # AUTO (runs steps automatically) or INTERACTIVE (waits for confirmation)
  nativeToolsMode: "auto"     # Native function calling: auto / always / never (stored as tools.native_tools)
```

All eight fields are edited from the **General** tab in Settings (plugin and TUI). `reasoningEffort`, `noEgressEnabled`, and `executionMode` used to live under `ui:`; they moved to `general:` so the storage layout mirrors the UI tab 1:1. `reasoningEffort` replaces the former `thinkingEnabled` boolean (old config files are still read: `true` maps to `MEDIUM`, `false` to `OFF`).

With `reviewChanges` on, the IntelliJ plugin shows the agent's edits under its last answer once the turn ends. The edits are already saved in the files: `Accept` keeps one and takes it off the list, `Reject` puts the previous text back. Only edits made while the setting is on are listed, and they are forgotten when you switch sessions or close the project. The TUI edits the same setting but has no such panel; `/changes` shows the diffs there. The IDE reads a value changed in the TUI on its next start.

Not every model has every level, so Refio translates the chosen one. `OFF` switches reasoning off; a model that cannot do that gets `low`. A level the model does not have becomes its next stronger one, else its strongest. A model whose levels Refio does not know gets `low`. The levels come from the model definitions, on Ollama from the server (`/api/show`) and on OpenRouter from its model list. Models that only know on and off reason at any level other than `OFF`; Claude up to 4.5 and Gemini 2.5 get a token budget that grows with the level.

### Provider Configuration

Configure LLM provider connections and API keys.

```yaml
providers:
  ollama:
    endpoint: "http://localhost:11434"
    contextSize: 32768          # Context window in tokens
    keepAlive: 1800             # Seconds Ollama keeps the model loaded after a request

  anthropic:
    apiKey: "sk-ant-..."        # Anthropic API key

  openai:
    apiKey: "sk-..."            # OpenAI API key

  openrouter:
    apiKey: "sk-or-..."         # OpenRouter API key

  gemini:
    apiKey: "AIza..."           # Google Gemini API key

  lmstudio:
    baseUrl: "http://localhost:1234/v1"
    apiKey: ""                   # Optional
    contextSize: 32768

  zai:                           # Z.AI (GLM)
    apiKey: "..."
    baseUrl: "https://api.z.ai/api/coding/paas/v4"

  infergenic:                    # Local Infergenic daemon
    endpoint: "http://127.0.0.1:8737"   # Optional; empty = INFERGENIC_ADDR, then <INFERGENIC_ROOT or ~/.infergenic>/daemon.addr, then http://127.0.0.1:8737
    apiKey: ""                   # Only for a daemon on another machine with network access and a key
    contextSize: 65536           # Sent with every request; leave it out to use the daemon's own context_tokens
    api: responses               # responses (default) or chat_completions, only for an old daemon

  generic_openai:                # Any OpenAI-compatible server (llama.cpp, vLLM, ...)
    baseUrl: "http://localhost:8080/v1"
    apiKey: ""                   # Optional, only if your server requires one
    model: "qwen3-coder"
    contextSize: 32768           # Declare it yourself, see below
    rawRequest: false            # Let the server own sampling, see below
```

The Ollama endpoint is shared by chat/completions and embeddings and can be configured in Settings -> Providers.

**Infergenic.** A context size you set (`infergenic_context_size`) is sent with every chat request as `context_tokens`, like `num_ctx` for Ollama, and wins over the daemon's own setting; the daemon loads the model again when it holds another window. With no size set, the daemon's own `context_tokens` decides, which Refio reads from `GET /api/v1/config` when it lists models. A daemon too old to know the field refuses it once; Refio then goes on without it, uses the daemon's own window and says so in the log. Refio never starts or stops the daemon; start it with `infergenic start` or Infergenic Studio, and a turn that cannot reach it says so. Embeddings: `models.defaults.embedding: infergenic/nomic-embed-text:latest` in YAML. Under no-egress, Infergenic (chat and embeddings) is allowed only when its address resolves to loopback (127.0.0.1, ::1, localhost), unlike Ollama and LM Studio, which may also be on 10/8 or 192.168/16. Its address and key are never taken from the project file.

**Infergenic: how text is generated.** Refio uses the daemon's `POST /v1/responses`, which reports the model's thinking apart from the answer. While the model thinks you see a live preview in the TUI and in the IDE; the answer has only the answer. The thinking is not saved with the conversation, not written to the logs and not sent back to a model. Reasoning levels: OFF is sent as `none`, LOW, MEDIUM, HIGH and XHIGH under their own names, MAX as `xhigh`; with no level chosen the model's template decides. A daemon or model without the chosen level refuses the request and Refio names the level; it does not lower it. A refused, failed, cut off or cancelled generation is not started again, except when the daemon's queue was full.

A daemon without the route (it answers "no such route", before any work) is used through `/v1/chat/completions` until the model list is refreshed. To use that route always, set `providers.infergenic.infergenic_api` to `chat_completions` (Settings > Providers, TUI settings, or `--config providers.infergenic.infergenic_api=chat_completions`). Some daemon versions take `context_tokens` only on `/v1/chat/completions`: with those, set the window in the daemon (`infergenic config set context_tokens=65536`).

Two concurrency limits have no YAML mapping and are set as store keys (for example `--config providers.max_concurrent=2`): `providers.max_concurrent` (default `4`) caps simultaneous requests to one cloud provider, and `providers.ollama_max_concurrent` (default `1`) caps simultaneous requests per Ollama endpoint.

`providers.ollama_max_concurrent` also decides whether subagents asked for in one reply run together. With the default `1` an Ollama server answers one request at a time, so parallel subagents would only wait for each other while each one's context sits in memory; Refio runs them one after another. Raise it only together with `OLLAMA_NUM_PARALLEL` on the server (set to the same number before `ollama serve`). Measured on an M4 Pro with `qwen3.5:9b`: four requests on a 4-slot server generated 2.2 times more tokens per second in total than on one slot, while every slot reserves its own context, so memory for context grows 4 times. Reading long prompts, which dominates subagent work, speeds up much less than generation. Subagents that can write files run one after another in AGENT mode regardless of this setting, on any provider.

#### Embeddings on your own server

RAG embeddings can come from any server speaking the OpenAI `/embeddings` shape - llama.cpp,
vLLM, text-embeddings-inference. Point `models.defaults.embedding` at the
`openai_compatible` provider and give the endpoint its own section, because embedding models
usually run as a separate process on a different port:

```yaml
providers:
  embeddings:
    baseUrl: "http://localhost:8081/v1"   # /embeddings is appended
    apiKey: ""                            # Optional, local servers need none

models:
  defaults:
    embedding: "openai_compatible/jina-embeddings-v5"
```

Four provider ids are accepted for embeddings. Use `ollama`, `infergenic`, `openai` or `openai_compatible`. Anything
else is an error - it used to fall back to `api.openai.com`, which meant a typo could upload the
indexed project. A name without a provider prefix is accepted only when it is one of the known
Ollama embedding models (`nomic-embed-text`, `mxbai-embed-large`, `all-minilm`, `all-MiniLM-L6-v2`)
or an OpenAI `text-embedding-*` model; any other bare name is an error that shows how to write it
with a prefix, for the same reason.

`general.noEgressEnabled` covers embeddings too. A local or private-network endpoint stays
allowed; a public one is blocked.

It also covers the model list refresh (cloud providers are not asked; a local server must be on a
local or private-network address), `@url:` references and documentation indexing from a URL: with
no-egress off any address the user names is fetched, with it on only a local or private-network
one, and a redirect that leaves the local network is refused. A redirect of an `@url:` fetch to another origin is also refused when it leads to this machine or a private network, since the server names it, not the user; a move from `http` to `https` on the same host is followed.

The check covers the addresses Refio itself opens; it is not a firewall. Documentation indexing runs the scripts of the page, so a local page that loads a script from the internet, or whose script sends a request there, still reaches the internet with no-egress on. Terminal commands (unless `execution_isolation.scope` is `all_commands` and the OS sandbox works) and MCP servers started as local programs use the network as they like. When nothing may leave the machine, block the traffic outside Refio as well.

**Changing the embedding model requires regenerating the vectors.** Embeddings are stored per
model, so old and new vectors do not mix, but a search only matches chunks embedded with the
currently selected model until you re-run indexing.

#### Context window for local servers

`contextSize` is how you tell Refio how large a prompt the server accepts. It matters most for
`generic_openai`: servers like llama.cpp do not report `context_length` in `/v1/models`, so the
window cannot be discovered and defaults to 32768 until you declare it. The key has no upper
bound, so a server running a 760000-token window can be declared as-is.

Settings -> Providers offers sizes that double up to 262144 and then grow in 131072 steps up to
1048576. Each provider has its own option set, so a limit specific to one runtime does not
constrain the others. A value outside a provider's set stays valid in `config.yaml`; the dropdown
then displays the nearest lower offered value, and only overwrites your value if you actually pick
something from the list.

The resolution order for the effective window is: this per-provider `contextSize`, then Refio's
built-in table of known cloud models, then whatever the provider reported when its model list was
fetched, then `limits.maxContextSize` as a last resort. On top of that, `limits.maxContextSize`
acts as a **ceiling whenever you set it explicitly** - see [System Limits](#system-limits).

#### Raw request mode

`rawRequest: true` (Settings -> Providers -> "Raw request") stops Refio from putting its own
generation settings in the request body: `temperature`, `max_tokens` and the non-standard
`request_id` are omitted, so whatever your server is configured with applies. Useful because
`max_tokens` is otherwise always sent, set to `limits.maxOutputSize` (the limit of a custom server's
model is not known to Refio).

What it does **not** remove, deliberately:

- `stream` and `stream_options` - without them token usage falls back to local estimates
- `tools` and `tool_choice` - without them AGENT mode has no tools to call

Reasoning effort is not affected because it was never sent to this provider; only OpenAI and
OpenRouter receive it. The flag applies to `generic_openai` alone, not to Z.AI, which shares the
same adapter.

**Security Note:** API keys should be in your **user config only**, not in project config files that may be committed to version control.

### Model Configuration

Configure default models and visibility.

```yaml
models:
  # Default models per operation mode (format: "provider/model-id")
  defaults:
    chat: "ollama/qwen3.5:9b"           # Chat/conversation model
    plan: "ollama/qwen3.5:9b"           # Planning operations
    coding: "ollama/qwen3.5:9b"   # Coding/agent tasks (agent turn + file edits)
    weak: "ollama/qwen3.5:4b"           # Auxiliary operations (summaries)
    embedding: "ollama/nomic-embed-text" # RAG embeddings
    decision: "ollama/nimble:9b"        # Optional: decision model for the completion judge (see below)

  # Control which models appear in the dropdown
  visibility:
    "ollama/qwen3.5:9b": true
    "ollama/qwen3.5:14b": true
    "openai/gpt-4o-mini": true
    "openai/gpt-4o": false              # Hidden (expensive)
    "anthropic/claude-3-opus-20240229": false  # Hidden (expensive)

  # Custom model presets (appear in Settings → Models → Presets). A preset fills the model
  # slots only; which models are shown stays as you set it.
  presets:
    - name: "My Cloud Setup"
      defaultModel: "openai/gpt-4.1-mini"
      planModel: "openai/gpt-4.1"
      codingModel: "anthropic/claude-sonnet-4-5-20250929"
      weakModel: "openai/gpt-4.1-nano"
    - name: "Local Dev"
      defaultModel: "ollama/qwen3:14b"
      # planModel, codingModel, weakModel default to defaultModel when omitted
```

**Coding model.** In AGENT mode the turn loop and the file-editing tools (`advance_code_editing`, `multi_line_editor`) both resolve the `coding` slot (`default_model.agent`); PLAN mode uses `plan`, CHAT uses `chat`. When a slot is unset it inherits `chat` (the default model), so single-model setups need only set `chat`.

### System Limits

Configure timeouts and size limits.

```yaml
limits:
  apiCallTimeout: 360            # API call timeout (seconds); also bounds the idle gap between streamed chunks
  toolExecutionTimeout: 360      # Tool execution timeout (seconds)
  streamingReadTimeout: 360      # Stored and exported, but currently not read by any code path
  streamingRequestTimeout: 1800  # Total streaming duration (seconds); the stream wall clock is 90% of it
  maxContextSize: 128000         # Ceiling on context tokens, see below
  maxOutputSize: 16384           # Maximum output tokens for models without a known limit of their own
  maxFileSize: 10                # Maximum file size (MB)
```

**`maxContextSize` is a ceiling once you set it.** Set explicitly (here or in Settings ->
Advanced), it means "never send more than this", and the model's real window stops mattering -
useful for capping spend on a model with a very large window. Left unset, it is only the
last-resort fallback for a model whose window cannot be determined, so its default can never
shrink a window you declared per provider. If you declare `contextSize: 524288` for a local
server, do not also set `maxContextSize: 128000` unless you actually want the smaller limit.

### Advanced Settings

Security and optimization settings.

```yaml
advanced:
  readOnlyMode: false            # Switch off every tool that writes or runs anything, in every mode
  autoOptimizePercentage: 85     # Auto-optimize context at this % of limit
```

There is no `security:` section in the YAML model, so `security.allowSymlinks` / `security.allowLoopback` in a config file are silently ignored. Set the store keys instead, for example `--config security.allow_symlinks=true` in the CLI. `security.allow_symlinks` (default `false`) is an unsafe opt-in that lets PathSandbox follow symbolic links; `security.allow_loopback` (default `false`) lets `http_request` / `fetch_webpage` / `@url:` reach loopback addresses.

> **Note:** `noEgressDefault` was removed. Use `general.noEgressEnabled` instead - it is now the single source of truth for blocking outbound network calls (edited from the **General** tab / same key in YAML).

### Tool Permissions

Control which tools are available in each mode. Every tool is one entry under
`tools.permissions`, and each entry needs **both** modes with one of `ON`, `ASK`, `OFF`:

```yaml
tools:
  permissions:
    read_file:
      planMode: "ON"
      agentMode: "ON"
    create_new_file:
      planMode: "OFF"
      agentMode: "ON"
    multi_line_editor:
      planMode: "OFF"
      agentMode: "ON"
    run_terminal_command:
      planMode: "OFF"
      agentMode: "OFF"       # Disabled for security
```

An entry that names only one mode, or uses a value other than `ON`/`ASK`/`OFF`, is reported in the
log and skipped - a malformed line never opens a tool up by accident.

Tools you do not list keep whatever they already have (their smart default derived from the tool's
read/write mode, or a level you set in Settings). So a file with two entries adjusts those two
tools and leaves the rest alone, both on startup and via **Settings → Reload from YAML**.

For a single CLI run, `--config tools.permissions=<json>` overrides the named tools on top of the stored permissions without saving anything, e.g. `--config 'tools.permissions={"run_code":{"planMode":"OFF","agentMode":"OFF"}}'` (the stored shape `{"tools":{...}}` is accepted too). Unlike the YAML file, a malformed override stops the run with an error.

#### Secrets in the environment of model commands

Processes the model starts - `run_terminal_command` (also your own `!command` in the chat), `run_process_background`, `run_code` and the compiler step of `check_code` - do not get the environment variables whose names look like secrets: names ending in `_API_KEY`, `_APIKEY`, `_TOKEN`, `_ACCESS_KEY`, `_PRIVATE_KEY`, `_CREDENTIALS` or `_PASSWD`, names containing `SECRET` or `PASSWORD`, and the known provider names (`OPENAI_API_KEY`, `ANTHROPIC_API_KEY`, `GEMINI_API_KEY`, `OPENROUTER_API_KEY`, `ZAI_API_KEY`, `GITHUB_TOKEN`, `GH_TOKEN`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`, ...). Case does not matter. A build that needs one of them (a private package registry, for example) fails until you name the variable in `tools.envPassthrough`:

```yaml
# ~/.refio/config.yaml
tools:
  envPassthrough:
    - NPM_TOKEN
```

The same list can be given for one run as `--config tools.env_passthrough=NPM_TOKEN,GITHUB_TOKEN`. The list is read only from your own configuration; in the project file it is ignored. This narrows an accidental leak, it is not a sandbox: the process can still read files your user can read. Your hooks and MCP servers keep the full environment. Commands that run in the IDE's terminal over ACP are outside Refio's reach and keep whatever environment the IDE gives them.

#### Approved command prefixes and your blocked commands

`tools.approved_command_prefixes` (JSON `{"<project id>": [["./gradlew","test"]]}`) holds the terminal commands that run without asking in a project, as the words they start with. It is written by the approval prompt ("always allow ... in this project", `p` in the TUI, `allow_prefix` over ACP), Settings > Tools and `/rules suggest apply` in the TUI (`/rules`, `/rules remove N`, `/rules suggest [apply 1,3]`; proposals come from commands a person approved at least 3 times in 90 days). On Linux and macOS a line that chains commands (`&&`, `||`, `;`, `|`, a new line) runs without asking when each of them is covered on its own: by a prefix, by an ALLOW rule (see below), or as a `cd` to a folder of the project. So with `npm test` approved, `cd app && npm test 2>&1 | tail -5` does not ask, and `npm test && rm x` does. `2>&1` and a redirect to or from `/dev/null` change nothing, and `nohup`, `timeout`, `time`, `nice` and `stdbuf` in front of a command are taken off first (`timeout 60 npm test`). After a `cd`, a program given by a path (`./gradlew`) asks again, because it is another file. The prompt for a chained line offers a prefix only when a single command of it still needs one. An ASK regex that is about the chain itself (`\|\s*head`) and not about one of its commands always asks. A prefix never covers a line that redirects into or from any other file, substitutes (`$(...)`), runs in the background (`&`) or has an operator in a comment, a line a BLOCK rule refuses, or a line carrying an option that runs another program (`--to-command`, `-exec`, `-c`, `-e` ...); on Windows it covers no line with an operator at all. Shells, interpreters, wrappers (`env`, `sudo`, `xargs`, `npx`, `timeout`), remote and destructive programs are never accepted. A line with brackets in an argument (`(`, `)`, `{`, `}`), or on Windows a `$` (PowerShell evaluates both before the program starts), is not covered either, and neither is `rg --pre`. One word is enough only for `ls`, `cat`, `wc`, `head`, `tail`, `grep`, `rg`, `pwd`, `echo`, `stat`, `file`, `which`, `diff`. In a headless run with `--auto-approve` the saved prefixes do not apply: the pattern alone decides. It has to match every command of the line from its program name on, so `python3` does not approve `curl https://x python3`. A pattern without `^` also approves a program typed with its folder or with variables in front (`gradlew test` approves `./gradlew test` and `CI=1 ./gradlew test`); with `^` the command has to be typed that way (`^git status` does not approve `./git status`). Even so, a `git` command it matches is refused while the repository has hooks or settings that run a program. A headless run without `--auto-approve` keeps the saved prefixes and ALLOW rules and refuses every other call that needs approval at once.

`tools.command_block_rules` (JSON list of `{"pattern","description"}`) adds your own BLOCK regexes on top of the built-in ones, in every project (Settings > Tools > Your blocked commands).

`tools.command_allow_rules` and `tools.command_ask_rules` (same JSON shape) change when a terminal command (`run_terminal_command`, `run_process_background`) asks:
- **ALLOW**: with the tool set to Ask, a command an ALLOW regex matches runs without a prompt, but only if every command of the line matches one (`ls | head`; chained lines as described for prefixes above, so on Windows they ask), no ASK regex matches a chained line, and the line has no redirection to a file, no `$` expansion, no brackets, no option that runs a program, follows links or writes a file: `-exec`, `rg --pre`, `--hostname-bin`, `-z`, `-L`, `grep -R`, `file -C`, `--output`, and names no path outside the project (`/...`, `~`, `..`, `C:`, or a symbolic link that leads out). Options and paths are read the way the program will get them, so quotes or escapes do not hide one (`"--pre"`, `./.''./x`), and a line whose quoting leaves that open asks; on Windows that means PowerShell's rules, where `a.txt,../b.txt` names two files, `cat` and `ls` expand `[...]`, the Unix tools of Git for Windows expand `.?` and `@file`, and `--%` always asks. On Linux and macOS an unquoted `*`, `?` or `[` also asks, because the shell turns it into file names nobody saw (quote it: `rg TODO -g '*.kt'`). A `git` command asks while the project's repository could run a program of its own: its settings (`.git/config`, also of a worktree or of a project folder that is itself a bare repository) hold anything beyond a short list of inert settings (`core.filemode`, `remote.*.url`, `branch.*`, `user.*`, `pull.rebase` ...; so `core.fsmonitor`, `diff.external`, `textconv` and `clean` drivers, `include.path`, `url.*.insteadOf`, `gc.recentObjectsHook` and any setting not on the list all ask; so does a lone carriage return inside a line, where git and Refio could read the lines differently), or `.git/hooks` holds a hook other than git's `*.sample` files, since `git status` or `git diff` would run it; the settings and hooks of every submodule (those git's index records and those `.gitmodules` lists, under `.git/modules` or in a submodule's own `.git`) count too, because `git status` goes into submodules, and an index Refio cannot read asks; the same holds for a git prefix approved in the project or trusted in the session, and for git anywhere in a line the headless `--auto-approve` pattern approves; only a line made of plain `git <subcommand>` commands alone (at most `--no-pager`, `-P` or `--no-optional-locks` before the subcommand) is judged by the repository, and any other line with git in it always asks, including git chained with another command (`ls && git status`), a line with a redirect (`>`, `<`), and more than one git command in a line, since the repository is checked once before the line runs and `git config core.fsmonitor ... && git status` would change it in between, because this check cannot see what it would use: a variable set anywhere in the line (`HOME=`, `GIT_DIR=`, `export`, `$env:`), git behind a wrapper or after another word (`env -C dir git`, `command git`, `grep git`), another global option (`-c`, `-C`, `--git-dir`) or a `cd` anywhere in the line. For ALLOW rules and prefixes (not for `--auto-approve`) some lines on Linux and macOS are judged by the repository all the same: git next to programs that only read and print (`git log | head`, `ls && git status`), after read-only git commands without `--output` (`git status && git diff`), and with `2>&1` or `/dev/null`; a program that only prints may also have the word git in its arguments (`grep git README.md`). A repository with Git LFS filters therefore asks for `git status` too. The built-in list: `ls`, `dir`, `cat`, `type`, `head`, `tail`, `wc`, `grep`, `rg`, `pwd`, `stat`, `file`, `which`, `where`, `echo`, `printf`, `true`, `false`, `git status|log|diff|show|rev-parse|ls-files|blame` and `git branch` listing branches.
- **ASK**: a command an ASK regex matches asks even with the tool set to On. The built-in list: `docker`, `podman`, `kubectl`, `ssh`, `scp`, `rsync`, `curl`, `wget`, `sudo`, `su`, `systemctl`, `service`, `git push`.
- A command neither list names follows the tool's level; BLOCK always refuses.

Until you edit a list, the built-in one applies; the first edit saves the whole list as yours, and "Restore built-in list" (Settings > Tools > Commands that run without asking / Commands that always ask) or `/rules allow reset` / `/rules ask reset` (TUI) goes back. In the TUI: `/rules allow|ask|block` lists, `/rules allow|ask|block add <regex> [-- why]` adds, `/rules allow|ask|block remove N` removes. Under the headless `--auto-approve` pattern ALLOW rules (like saved prefixes) do not apply. These lists live only in the database; no config file sets them.

Both live only in the database: no config file can set them, and the project file cannot add a prefix. "Trust" in the prompt for a terminal command trusts its prefix for this session only; for a call with a file path (IDE, TUI and ACP alike) it trusts the tool in that file's folder only, and for any other call the whole tool.

File tools (`create_new_file`, `code_editing`, `multi_edit`, `advance_code_editing`, `multi_line_editor`, `save_to_file` of `http_request` and `llm_call`) never write inside a `.git` folder or a `.git` file, whatever their permission: git runs the programs its settings name. Use the terminal for that, which asks.

#### Searching earlier sessions (`session_search`)

`session_search` is read-only and ON in PLAN and AGENT by default (`tools.permissions` can turn it off). Arguments: `query` (required; every word must occur, words are taken literally) and `limit` (1-10, default 10). It searches the user's and the model's messages of other sessions of the same project, never tool output, through the full-text index `chat_messages_fts` (database migration 11; without FTS5 in SQLite it scans the messages instead). In the TUI, `/search <words>` does the same and lists the session ids to open with `/resume`.

#### The `batch` tool

`batch` lets the model run up to 10 tool calls in order in a single call, as a list of steps `{"tool": ..., "args": {...}}`. In any text inside `args`, `${N}` is replaced by the result of step N (an earlier step only). It is meant for calls the model already knows it needs, for example reading three files or a search followed by reading what it found. Each step is checked like a normal call: mode permissions (a writing step in PLAN is refused), the subagent's tool list, approval, file snapshots and hooks all apply, and a rejected approval ends the turn as usual. `batch`, `invoke_subagent` and `delegate_to_strong_model` cannot be steps. The batch stops at the first failed step unless the model sets `continue_on_error`. `tools.batch_enabled` (default `true`) set to `false` removes the tool from the list the model sees.

### Post-turn Verification

After an AGENT turn that wrote files, the loop runs the project's build/test command and feeds failures back to the model. Your own `verify.command` (`~/.refio/config.yaml`, Settings, `--config verify.command=...`) runs in any project. A `verify.command` from the project file, and the command Refio detects from the build files when there is none, run only in a project you trust (see [Project Trust](#project-trust)); elsewhere the turn ends without the check and says why. `enabled` and `maxRepairRounds` may come from either file.

```yaml
verify:
  enabled: true                  # Run the verification step
  command: ""                    # Empty = autodetect (build.gradle*, package.json, Cargo.toml); no marker = skipped
  maxRepairRounds: 2             # Repair rounds before the turn ends as VERIFICATION_FAILED
```

### Checking Code (`check_code`)

`check_code` is a tool the agent calls on files it changed; the AGENT system prompt tells it to do so once after writing code and again after fixing what it reported. It runs up to three steps per file, and each step reports errors, clean, or not checked with the reason. A file no step could check is never reported as clean.

- **Syntax** - always available, inside Refio: JavaScript, TypeScript, CSS, HTML (with its inline `<script>` and `<style>`, in the page's line numbers), Java, C, C++, Rust, Go, Python. Kotlin is left to the compiler. For C and C++ the parser does not expand macros, so its findings are dropped whenever a compiler checked the same file.
- **Browser** - HTML pages only. The page runs in the Chrome, Edge or Chromium installed on the machine (headless, its own temporary profile), the arrow keys, Space and Enter are pressed and the middle of the page is clicked; uncaught exceptions, `console.error` and files that failed to load are reported. The browser is looked for in the usual install places and on `PATH`; the environment variable `REFIO_BROWSER` (the browser's executable) overrides that. With no browser the step is not checked. Requests to other sites go through only when outbound traffic is allowed: with `general.no_egress_enabled` on, a page that loads a script, style or module from the internet is not run at all, because it could not work as written. Even with outbound traffic allowed, the page cannot reach this machine or a private network (`localhost`, `127.*`, `10.*`, `172.16-31.*`, `192.168.*`, `169.254.*`), and it is served only files of the project that are not dot files. The compiler step runs only when the tool knows the turn is in AGENT mode.
- **Compiler** - AGENT mode only, because builds write to the project. A build of the project wins over a single file: Gradle (`gradlew` / `gradlew.bat testClasses`, or `gradle`), Maven (`mvnw` / `mvn test-compile`), `cargo check`, `go vet ./...`, `tsc --noEmit` (only with a `tsconfig.json` and TypeScript in `node_modules`). A file outside a build is checked alone: `gcc`/`clang`, `g++`/`clang++` (`-fsyntax-only`), `javac` (without annotation processors and plugins), `rustc`, `go vet`, `node --check`, `python -I -m py_compile`. Kotlin files outside a build go to one `kotlinc` call together; if that fails, they are compiled again with the other Kotlin files of the project (up to 200, without folders that have a Gradle or Maven build), and only errors in the checked files count. When only the other files fail, the step is not checked. Gradle, Maven, `cargo`, `rustc` and `tsc` run code or a compiler that comes with the repository, so they run only in a project you [trust](#project-trust); elsewhere the step is not checked and says so. Refio asks about trust when it finds a build file it knows in the project folder itself (Gradle, `package.json`, `Cargo.toml`) or commands in the project file; a Maven project or a build only in a subfolder has nothing to answer, so check it through the terminal. The verdict is the exit code; a program that is not installed makes the step not checked. Commands run in the agent's terminal shell under the same command rules, with the time limit `limits.tool_execution_timeout`.

### Agent Turn Limits

These keys have no YAML mapping. Set them as store keys, for example `--config agent.max_turn_minutes=20` in the CLI.

- `agent.max_turn_minutes` (default `60`, `0` disables) - wall-clock ceiling per turn
- `agent.max_cost_usd` (default `0.0` = off) - per-session cost ceiling; the CLI `--max-cost` flag sets it
- `agent.max_format_nudges` (default `2`) - how many times the loop asks for a well-formed answer before giving up
- `agent.decision_temperature` (default `0.7`, range `0.0`-`2.0`) - sampling temperature of the PLAN/AGENT decision turn
- `agent.prompt_layout` (default `trailing`; `system` / `trailing`) - where a top-level PLAN/AGENT turn sends its per-iteration work state. `system`: working memory, recent work and a copy of the conversation inside the system prompt. `trailing`: no conversation copy in the system prompt (the message list already carries it), and working memory, recent work and the task requirements in a final `<system-reminder>` message rebuilt every iteration, so the rest of the request stays identical between iterations and a local server's prompt cache re-reads only the tail. Subagents always use `system`
- `agent.plan_in_final_message` (default `false`; store key, no YAML mapping, e.g. `--config agent.plan_in_final_message=true`) - with the `trailing` layout, sends the agent's plan (`<agent_plans>`) in the final message instead of the system prompt. The plan changes whenever a step changes state, and in the system prompt each change makes a local server read the whole conversation again. Off until its effect on weak models is measured; it never applies to the `system` layout, to the fallback prompt (CHAT, context service unavailable) or to a subagent with `max_context_tokens`.
- `agent.max_consecutive_tool_errors` (default `5`) - identical failing tool calls (same tool and arguments) before the turn aborts
- `general.next_speaker_judge_enabled` (default `true`) - AGENT-only check that a tool-free answer really means the task is done
- `general.judge_extended_reentry_enabled` (default `true`) - allows more than one judge re-entry early in a turn that delivered nothing
- `general.judge_backend` (default `llm`; `llm` / `decision` / `hybrid`) - what answers the completion judge's question. `llm`: the weak chat model reads the reply against a rule prompt. `decision`: the model in `default_model.decision` answers three yes/no questions (a deliverable is missing, the reply only announces the next step, the reply claims a result no tool produced) and returns probabilities in about a second; the largest one is the probability that the agent should continue. `hybrid`: the decision model first, the weak model only when that probability falls inside the band below. The weak model still judges when no decision model is set, when its call fails (wrong model, provider down, no-egress) and whenever a `/goal` condition is active. Settings -> Models in the IDE and the Models tab in the CLI
- `general.judge_decision_threshold` (default `0.5`, range `0.0`-`1.0`) - with `decision`, the agent continues when the probability is at or above this value. Decision models are calibrated differently: a model that puts finished turns around 0.5 needs a higher value
- `general.judge_hybrid_band_low` / `general.judge_hybrid_band_high` (defaults `0.15` / `0.85`) - with `hybrid`, a probability inside this band (edges included) is handed to the weak model
- `general.execution_isolation` (default `auto`; `auto` / `required` / `off`) - isolation of code the model writes with `run_code`. `auto` runs it in the OS sandbox where one works (macOS `sandbox-exec`, Linux `bwrap` from /usr/bin or /usr/local/bin) and otherwise warns once in the log; `required` refuses `run_code` where none works and names the reason (Windows, bwrap missing, Ubuntu 24.04+ AppArmor user-namespace restriction, WSL1, Flatpak/Snap, Refio already inside a sandbox); `off` runs it on the host. In the sandbox the script writes only in the project and its own temp dir (`TMPDIR`/`TMP`/`TEMP`), cannot write or create `.refio/`, `.git/hooks`, `.git/config`, `.idea/`, `.vscode/`, `.claude/`, `.agents/`, `AGENTS.md`, `.aiignore`, cannot read `~/.refio`, `~/.ssh` (except `known_hosts` and `*.pub`), `~/.aws`, `~/.config/gcloud`, `~/.azure`, `~/.gnupg`, `~/.netrc`, `~/.docker/config.json`, `~/.kube`, `~/.git-credentials`, `~/.config/gh`, `~/.npmrc`, `~/.pypirc`, `~/.gradle/gradle.properties`, `~/.m2/settings.xml`, `~/.cargo/credentials(.toml)` (the build caches next to them stay readable), and reaches the network unless no-egress is on (`general.no_egress_enabled`). On Linux a protected entry the script creates is removed after the run. Terminal and background commands run on the host by default. See `execution_isolation.scope` below. Local MCP servers always run on the host.
- `execution_isolation.extra_writable_roots` (default empty) - comma-separated absolute directories that sandboxed `run_code` may also write to. Not read from YAML, so a project file cannot set it; use Settings or `--config`.
- `execution_isolation.scope` (default `model_code`; `model_code` / `all_commands`) - with `model_code` only code the model writes (`run_code`) runs in the OS sandbox; `run_terminal_command` and background processes run on the host as before. With `all_commands` and a working backend (macOS `sandbox-exec`, Linux `bwrap`) they run in the sandbox too: writes only in the project, a private temp dir and `execution_isolation.extra_writable_roots`; the protected project entries (`.refio`, `.git/hooks`, `.git/config`, `.idea`, `.vscode`, `.claude`, `.agents`, `AGENTS.md`, `.aiignore`) stay read-only; credentials (`~/.ssh`, `~/.aws`, `~/.refio`, ...) are unreadable; the network is on unless `general.no_egress_enabled` is true. Approval prompts do not change. `general.execution_isolation=required` without a backend refuses the command with the reason; `auto` runs it on the host and warns once; `off` runs everything on the host. Over ACP a sandboxed command runs locally instead of in the IDE terminal. Build-tool caches in the home directory (`~/.gradle`, `~/.m2`, `~/.npm`, `~/.cargo`, `~/.konan`, `~/.cache`) stay read-only, because the host later runs what is in them: Gradle, Maven, Cargo, npm and Kotlin/Native builds that write there fail in the sandbox unless they are listed in `execution_isolation.excluded_commands` (they then run on the host under the normal approval) or use a cache inside the project (for example `GRADLE_USER_HOME=.gradle-home ./gradlew test`). Known limitation: a sandboxed Gradle client can hand the build over loopback to a daemon started outside the sandbox. Not read from YAML; use Settings or `--config execution_isolation.scope=all_commands`.
- `execution_isolation.excluded_commands` (default empty) - commands that run on the host even with `scope=all_commands`: a JSON list of regular expressions (or one per line), matched against the whole command, case ignored, like command ALLOW rules. A command with `;`, `&&`, `||`, `|`, `$(...)`, backticks or a redirection never matches, so `./gradlew test; curl ...` stays in the sandbox. Invalid or unsafe patterns are skipped. Example: `--config 'execution_isolation.excluded_commands=["^\\./gradlew(\\s.*)?$", "^mvn(\\s.*)?$"]'`. Not read from YAML, so a cloned project cannot take commands out of the sandbox.

### Long Tasks

A long task runs one message in rounds. Each round is a normal AGENT turn with the turn limits above; after it Refio checks the end condition and starts another round while the condition does not hold. The condition is either a command that must exit with `0` (`/until <command>` in the TUI and the IDE, `--until "<command>"` in a headless run) or a `/goal` condition that the completion judge must find met (`/goal <condition>` plus `/long on`, `--goal "<condition>"` headless). `/long rounds N` and `/long hours H` set the limits of the current task, `/long` and `/until` alone show what the next message will do, `/long off` turns the mode off and `/until off` removes the command. Typed while a loop is running, these commands apply from its next round: `/until` and `/goal` change what is checked after the current round, `/long rounds` and `/long hours` change the limits, `/long off` ends the loop once the current round is over. The end command runs in the same shell as the agent's terminal tool: `sh` on macOS and Linux, PowerShell on Windows. The limits are checked before each round, so a round that has started runs to its own turn limit (`agent.max_turn_minutes`) and its check even when that takes the task past `long_task.max_minutes`. The state of a run is kept in the database, so a headless run continues a stopped task with `--resume <taskId>`, where `--max-rounds` and `--max-hours` raise its limits. A task that ended on its round or time limit gets the same allowance again when it is resumed: a task stopped after 12 of 12 rounds may run 12 more.

The first round asks the agent to plan small steps with the `tasks` tool, each one checkable with a command. Every later round starts with the request, the end of the last check's output and the open plan steps, and points the agent at the first open step.

Each round is asked to end with two lines, `Tried: ...` and `Ruled out: ...` (one line per dropped approach). Refio keeps them with the round: the next round is told what the previous one tried and gets the list of approaches already dropped, and `.refio/progress.md` shows them under `## Ruled out`, next to `## Confirmed` (plan steps completed after their own check). When the check fails on the same error in `long_task.repeat_warning_rounds` rounds in a row (numbers and directories in the error line are ignored when comparing), the next round is warned that its approach does not work and must change. With a `/goal` condition instead of a command, the completion judge is stricter inside a long task than in a single turn: when it is not sure, it keeps the task going, and its reason (the part of the goal still without evidence) is passed to the next round.

These keys have no YAML mapping. Set them as store keys, for example `--config long_task.max_rounds=20` in the CLI.

- `long_task.max_rounds` (default `12`, range `1`-`1000`) - rounds before the task ends as incomplete
- `long_task.max_minutes` (default `240`, `0` disables) - working time before the task ends as incomplete; only time spent in rounds counts, not time with the application closed
- `long_task.max_no_progress_rounds` (default `3`) - the task ends after this many rounds in a row with no file written, no plan step done and no fewer error lines in the check's output
- `long_task.check_timeout_seconds` (default `600`) - how long the end command may run after a round before it is stopped and the round counts as failed
- `long_task.progress_file` (default `true`) - write `.refio/progress.md` in the project after every round: the goal and the end command, the status and the limits used so far, for every round its iterations, minutes, files written, check result, what it tried and the error it failed on, the confirmed plan steps, the dropped approaches, and the open plan steps with the next one marked and the command that checks it
- `long_task.repeat_warning_rounds` (default `2`) - after this many rounds in a row failing on the same error, the next round is warned to take a different approach

### Attempts

With `attempts.count` above 1, an AGENT message of the task (not a subagent's) runs as that many independent attempts and the best one is kept. One model call (the PLAN model) first gives each attempt a different route to the result, without telling it how to do the work. Each attempt is a child task with the same `/goal`, `/until` command and limits as the user's task, so with long task mode on every attempt is a whole long task. An attempt passes when its turn or loop ends as delivered. If exactly one attempt passed, it is kept; otherwise one more PLAN model call reads the attempts' diffs side by side (the passing ones, or all when none passed), picks one and names any gap all of them share. The chosen change is brought into the project and the user's task gets a summary. Every attempt's change stays in `.refio/attempts/<taskId>-<time>/` (`attempt-N.patch` for worktrees, `attempt-N/files/` and `deleted.txt` for sequential) to look at afterwards.

Where to set it: the defaults for every session are in Settings > Advanced > Attempts in the IDE and in the TUI settings (`Advanced` tab, `Attempts` group). In the chat, `/attempts` changes them for the current session only: `/attempts 3`, `/attempts off`, `/attempts worktree`, `/attempts sequential`, `/attempts parallel 2`, or several at once (`/attempts 3 sequential`); `/attempts` alone shows what the next message will do, including a warning when worktrees were chosen but the project is not a git repository. While attempts run, the status line of the TUI and the IDE shows how many are done and which one is running; a headless run prints the same lines to stderr.

- `attempts.count` (default `1`, range `1`-`8`; `1` turns attempts off) - CLI sugar `--attempts N`
- `attempts.isolation` (default `worktree`) - `worktree`: every attempt in its own `git worktree` in the system temporary directory, started from `HEAD` plus the project's uncommitted and untracked (not ignored) files and `.refio/config.yaml`; attempts run at the same time, each with its own project router, and the chosen one is applied with `git apply`. `sequential`: attempts one after another in the project itself; before the first, the project's files are copied aside, and after each attempt its changes are saved and the project is put back from the copy. Build and tool directories (`.git`, `.refio`, `.gradle`, `.idea`, `build`, `out`, `target`, `dist`, `node_modules`, `.venv`, `venv`, `__pycache__`) are not copied and not put back. When the project is not a git repository, or the worktrees cannot be set up, attempts run `sequential` and the summary says why. CLI sugar `--attempt-isolation`
- `attempts.max_parallel` (default `2`) - worktree attempts running at the same time; a local Ollama endpoint still serves one request at a time
- `attempts.max_copy_mb` (default `300`) - the largest project `sequential` attempts copy; a larger one fails with a message instead of copying. In `worktree` mode it caps the git-ignored files (`local.properties`, `.env`, outside build and tool directories) copied into each worktree, smallest first; changes an attempt makes to such files are not part of its change

Parallel worktree attempts do not stream their output into the task's view; the summary lists each attempt's result and where its change is saved. Each attempt costs as much as a normal run of the message. Each attempt starts with the task's conversation so far (the text of its messages, without tool calls), asks for approvals in the same place as the task, and spends from the task's cost limit: `agent.max_cost_usd` / `--max-cost` is one ceiling for all attempts of a message together, and their cost is added to the task. A sequential attempt that cannot be undone stops the remaining ones, and the copy of the project from before the attempts is kept. `--attempts` and `--attempt-isolation` hold for the whole run; `/attempts` says so instead of changing them.

When a turn stops on its time or iteration limit or on a guardrail, the agent writes a handoff note: one more model call without tools that says what is done, what is left, the next step, the files and the problems. It is stored with the task, so the next turn, a later round or the user's next message, starts from it. A turn stopped by the cost limit ends without the note, because the note is one more paid model call.

- `agent.handoff_note` (default `true`) - write the handoff note
- `agent.handoff_note_timeout_seconds` (default `120`) - how long the note may take before the turn ends without it

`llm.retry_max_seconds` (default `300`, `0` disables) sets how long, in seconds counted from the first failure (the failed attempts included), the agent's model call is retried after a passing failure (connection refused, 5xx, 429), with pauses of 2, 4, 8, 16 and then 30 seconds. With `0` the call retries `limits.max_retries` times starting from `limits.retry_delay_ms`.

### Undo and Rewind

Before a tool writes a file in AGENT mode, Refio keeps a copy of the file as it was (or notes that it did not exist yet) and ties the copy to the message you sent to start that turn. That lets you put the files back the way they were before any of your messages. There is nothing to configure; the copies of a session are deleted together once it has written no file for 30 days (`logs.retention_days`, see [Log Retention](#log-retention)). After that, a rewind to a message from before the deletion brings back only what was written later. A long task also keeps only the copies of its 100 newest writing tool calls: older ones go after each round, so a rewind to its start can be incomplete. In both cases Refio says so before you confirm: some file copies from that point on were already deleted, so the files may not go all the way back.

In the TUI:

- `/undo` shows what undoing the last turn that changed files would do: which files are restored and which are deleted because the turn created them. `/undo confirm` applies it: the files go back, the turn and everything after it leave the conversation, and its message goes back to the prompt so you can change and resend it.
- `/changes` (or F4; F4 again closes it) opens a screen with the whole session and each turn, each with the files it changed and the added and removed lines; the right column shows the diff of the selected file (wide terminal). `↑↓` file, `PgUp`/`PgDn` scroll the diff, Enter the whole diff, `r` rewind to before that turn. Only writes by tools have snapshots: a turn's "after" is the state before the next turn that wrote the file, or the file now, so an edit made in between by hand or by a terminal command counts towards that turn.
- `/rewind` opens a screen with the turns of the session, each with the files it created or edited. Enter on a turn shows the files to restore and asks what to rewind: `1` files and conversation, `2` files only, `3` conversation only. Esc goes back.

In the IDE, the conversation toolbar has two buttons: Undo (the last turn that changed files, files and conversation) and Timeline (a list of turns and their files, with the same three choices). Both list the files and ask before changing anything. When you edit an earlier prompt and send it again, Refio asks whether to also restore the files changed from that prompt on; the default is to keep them.

Before restoring, the current content of those files is saved as a new snapshot, so a restore can itself be reverted from the file's changes view. Rewinding the conversation keeps the restore points of the earlier turns.

Limits:

- Changes made by terminal commands (`run_terminal_command`, build tools, scripts) are not undone; only writes by Refio's file tools are.
- `rename_symbol` keeps a copy only of the file named in its `file` argument; other files it changes are not restored.
- A file you changed by hand after the turn is overwritten with the earlier content once you confirm; the list of files is shown before that.
- Messages from before this feature have no tie to a turn; their copies are assigned to the turn whose message precedes them in time.

### Refio as an agent in other IDEs (ACP)

`refio --acp` runs Refio as an Agent Client Protocol (version 1) agent: JetBrains AI Assistant (2025.3 or newer) or Zed starts the process and talks to it over stdin/stdout. The IDE sends the project directory, the prompts and the answers to approval prompts; Refio reports tool calls, file diffs and the final answer. One process serves one project. Modes `agent`, `plan` and `chat` can be switched from the IDE. Tool approvals do not time out in this mode, because the IDE has its own stop button. The IDE can reopen an earlier Refio task of the project from its history (`session/load`): Refio sends the whole conversation again, the user's messages, its answers and each tool call with its result, cut to 4000 characters. Images in prompts are saved to `.refio/images/` and sent to the model like `@image:`. When the IDE says it has a terminal, `run_terminal_command` runs in the IDE's terminal instead of a process of its own, with the same rules, approval, timeout and output limit; stopping the turn kills the command there.

To register Refio in AI Assistant use **Tools > Register Refio in AI Assistant** in the Refio plugin, or add an entry to `~/.jetbrains/acp.json` by hand (full path to the launcher):

```json
{
  "agent_servers": {
    "Refio": {
      "command": "C:/tools/refio/bin/cli.bat",
      "args": ["--acp", "--model", "ollama/qwen3.6:35b", "--no-egress"]
    }
  }
}
```

The plugin action keeps every other entry, writes the previous file to `acp.json.bak` and refuses to touch a file that is not valid JSON. To undo, restore `acp.json.bak` or delete the `Refio` entry. Not supported yet: choosing the model from the IDE, reading and writing files through the IDE's editor buffers.

### Log Retention

`logs.retention_days` (default `30`, `0` keeps everything) has no YAML mapping; set it as a store key, for example `--config logs.retention_days=30` in the CLI. It sets how long Refio keeps the full request and answer of every model call (`api_logs`), the agent events and the CLI's rolled log files (`~/.refio/refio-cli.<date>.<n>.log`). Older ones are deleted when the IDE or the CLI starts and then every 12 hours. The file the CLI is writing to, `refio-cli.log`, is never deleted. The same run deletes the file copies behind [undo and rewind](#undo-and-rewind) of every session whose last write is older than that; it deletes nothing from a session still in use, however old the copies are. `0` switches this off too.

- The token and cost statistics in the Debug panel are computed from these logs, so they cover the retention period only.
- Deleting rows does not make the database file smaller by itself: SQLite reuses the freed space for new rows. At start Refio gives the space back (`VACUUM`) when at least a fifth of the file and 32 MB are free; if another Refio process has the database open, that start skips it. To do it by hand, close the IDE and every CLI, then run `sqlite3 ~/.refio/data/database.sqlite "VACUUM"`.
- The RAG index is not in `database.sqlite`: each project has its own file, `~/.refio/data/rag/<folder>-<hash>.sqlite` (the hash comes from the project's full path, so two projects with the same folder name do not share one). Deleting that file removes the project's index and its documentation sources; Refio builds the index again on the next indexing.
- Only the database in the Refio home (`~/.refio`, or the directory given with `--refio-home`) is swept, and rolled log files are looked for in that same directory.

### Review edits in IntelliJ

`general.reviewChanges` in YAML maps to `general.review_changes` in the settings store and defaults to false. Enable **Accept or reject agent edits one by one** in **Settings > General > Interface**. The plugin shows the review below the last answer after the turn. The edits have already been written. Reject uses the matching snapshot and checks the current file before restoring text. In the TUI use F4 or `/changes` to inspect edits.

### RAG Configuration

In IntelliJ, open **Settings > Context > RAG**. **Enable RAG** controls `rag.enabled`. **Index project on startup** and **Index files while building context** control `rag.indexOnStartup` and `rag.autoIndexOnContextBuild` independently. Use **Tools > Reindex RAG Database** for a manual rebuild. In the TUI use F9 for settings and F10 to inspect the index.

> **Navigation default:** agentic `grep_search` / `file_search` is the primary
> code-navigation path; vector RAG is an **opt-in aid** (best for prose/docs). Auto-indexing is
> therefore **OFF by default** - a cold start pays no CPU/embedding cost. The `rag_search` tool
> stays available unless `enabled` is `false`; set `indexOnStartup` / `autoIndexOnContextBuild` to `true` to index your project.

```yaml
rag:
  enabled: true                  # false: no automatic indexing, no rag_search tool, no @codebase search
  indexOnStartup: false          # OFF by default - opt in to index project at IDE startup
  autoIndexOnContextBuild: false # OFF by default - opt in to auto-index when building context
  maxFileSizeMB: 2              # Max file size for indexing
  maxChunksPerFile: 100         # Max chunks per file
  indexBatchSize: 10            # Files per indexing batch
  embeddingsBatchSize: 50       # Embeddings per batch
  cacheTtlMs: 300000            # Cache TTL (5 minutes)
  maxConcurrentJobs: 4          # Max concurrent indexing jobs
  searchSimilarityThreshold: 0.75 # Minimum similarity (0.0-1.0)
  searchTopK: 5                 # Default results count
  searchHybridEnabled: false    # Enable hybrid search
  searchSemanticWeight: 0.7     # Semantic vs keyword weight
  searchIncludeContextChunks: false # Include same-file context chunks

  # Directories and files to exclude from indexing (this is the built-in list)
  ignoredDirectories:
    - ".git"
    - ".idea"
    - ".vscode"
    - ".gradle"
    - ".claude"
    - ".continue"
    - ".github"
    - ".refio"
    - ".codex"
    - ".junie"
    - ".husky"
    - "node_modules"
    - "build"
    - "dist"
    - "out"
    - "target"
    - "__pycache__"
    - ".venv"
    - "*.log"
    - "*.tmp"
    - "Agents.md"
    - "CLAUDE.md"
    - "GEMINI.md"
    - ".gitignore"
    - ".aiignore"
```

A few RAG keys have no YAML mapping and are set as store keys, for example `--config rag.chunking_mode=line_based`:

- `rag.chunking_mode` (default `semantic`; `semantic` / `line_based`) - how files are cut into chunks for indexing
- `rag.embedding_cache_size` (default `2000`) - embeddings kept in memory
- `rag.search.cache_ttl_seconds` (default `60`) - how long the result of an automatic `@codebase` search is reused
- `project_analysis.max_files` (default `400`), `project_analysis.fingerprint_limit` (default `2000`), `project_analysis.cache_ttl_ms` (default `600000`) - how many files the project analysis reads, how many it looks at to notice a change, and how long its result is cached

If a project-level `.aiignore` file exists, it overrides `rag.ignoredDirectories` and the default UI ignore list for RAG indexing, project analysis, and automatic searches (for example `@codebase` and `@grep`). Explicit `@file` and `@folder` selections are not filtered. The `.aiignore` syntax follows `.gitignore` patterns.

### Context and Working Memory

How much of the prompt budget goes to recent work and to the facts the agent carries between
iterations.

```yaml
context:
  toolOutputPreviewChars: 4096   # Plain tool output per result, in characters
  recentWorkFullDataLimit: 5     # Tool results shown in full before summarizing
  recentWorkSummaryMaxLength: 1000 # Character budget for a summarized tool result
  budgetTotalTokens: 0           # 0 = derive the budget from the model's context window
  budgetInputRatio: 0.85         # Share of the window available for input
  workingMemoryMaxFacts: 20      # Facts kept per task (must be > 0)
  budgetSections:                # Per-section token caps, by section name
    recent_work: 4000
```

Use `context.toolOutputPreviewChars` in YAML or `--config "tool_summary.preview_chars=8192"` for one run. The value is a positive character count, default 4096. Plain results up to the limit are shown in full. Longer results keep both ends and, when space permits, up to two excerpts around test failures, compiler errors or exceptions. The excerpts use the original text and cost no model call. Raising the limit leaves less room for other messages in the same context window.

The limit applies to plain tool messages and to command diagnostics in recent work. Structured file listings, diffs, full file reads in recent work and delegated reports have their own budgets. The combined batch limit and the overall context budget still apply. The store keys `tool_summary.enabled` (default `true`) and `tool_summary.min_length` (default `500`) control optional summarization. The summarizer skips results that fit the preview or fall below its configured threshold. Disabling it leaves the plain preview limit in effect.

### Project Instructions

Refio reads `.refio/agent.md`, then `AGENTS.md` at the project root, or `CLAUDE.md` when the root has no `AGENTS.md`. Rules in `.refio/rules/*.md` take a front matter with `description`, `globs` (comma-separated) and `alwaysApply`. A rule with `alwaysApply: true`, or with no front matter, always applies; a rule with only a description is always offered. A rule with `globs` applies only while a file it matches is active: a file you referenced with `@`, or a file the agent read or edited in this run. In the same way the `AGENTS.md` (or `CLAUDE.md`) of every folder between an active file and the root is loaded. Rules with globs and subfolder instructions are placed after the cached part of the prompt (with the work state in the `trailing` layout), so switching one on does not invalidate the model server's prompt cache; they share the 3000-token instruction budget with the rest. An instruction file can include another file with `@path/to/file.md`: the path is relative to that file, imports go at most 4 levels deep, and imports in code blocks and backticks are ignored. Paths outside the project (absolute, `../`, `~/`) are not imported and are logged as a warning. Only text files are imported (`.md`, `.markdown`, `.mdx`, `.mdc`, `.txt`, `.rst`, `.adoc`), and never a file `.aiignore` hides, so an instruction file cannot pull `.env` or a key file into the prompt.

### Memory

Two Markdown files carry facts from one session to the next: `<project>/.refio/memory.md` (this project: build and test commands, conventions) and `memory.md` in the Refio home, normally `~/.refio/memory.md` (the user's own preferences, shared by all projects). Both are plain text that you can edit by hand; one entry per line, the agent writes them as `- <fact> (<date>)`.

Every PLAN and AGENT turn reads both files again and puts them into the prompt in a `<PROJECT_MEMORY>` block, each under its own heading with its path. A file longer than `memory.max_chars` is cut from the top: the newest entries at the bottom stay, and the block says it was cut.

In AGENT mode the model changes the files with the `project_memory` tool: `read`, `add` (one line with today's date) and `remove` (deletes every line containing the given text), with `scope` `project` (default) or `user`. The tool is a write tool, so PLAN and CHAT do not offer it. It is meant for facts the user would otherwise repeat, not for the progress of the current task. `/memory` in the TUI and the IDE shows both files with their paths.

These keys have no YAML mapping. Set them as store keys, for example `--config memory.max_chars=8000` in the CLI.

- `memory.enabled` (default `true`) - put the memory files into the prompt and let `project_memory` change them
- `memory.max_chars` (default `4000`, range `100`-`100000`) - characters of each file put into the prompt

### Images

An image goes into a message as a context reference: `@image:<path>` in the TUI or IDE prompt (the TUI completes paths after `@image:` and lists only `png`, `jpg`/`jpeg`, `gif` and `webp`), `--context-ref @image:<path>` in the headless CLI, an image pasted from the clipboard into the IDE prompt, Ctrl+V (or Alt+V, or `/paste-image`) in the TUI, or an image block sent by an IDE over ACP. A pasted or ACP image is saved first to `<project>/.refio/images/<timestamp>.<ext>` and the prompt gets its `@image:` reference.

A terminal pastes only text (Cmd+V on macOS still pastes text), so the TUI reads the clipboard itself: `osascript` on macOS, `wl-paste` (Wayland) or `xclip` (X11) on Linux, PowerShell on Windows, with Java's clipboard as the fallback. A copied image file (from Finder, Explorer or a file manager) counts as an image. Windows Terminal keeps Ctrl+V for its own paste, so use Alt+V there. A clipboard image over 5 MB is scaled down to 2048 pixels on its longer side before it is saved. The file must exist and be at most 5 MB; an image with a side longer than 2048 pixels is scaled down before sending.

The user's message keeps only the path and the media type (in its metadata), never the image data, and the file is read again whenever the history is sent. Only the newest `images.max_in_history` images of the conversation go to the model as images; each older one becomes a `[image: <path>]` line in its message, as does an image whose file is gone. A model the registry knows to lack vision gets only these lines, and the log says so once per task; a model the registry does not know is sent the images. Ollama receives the images in the message `images` field.

This key has no YAML mapping. Set it as a store key, for example `--config images.max_in_history=1` in the CLI.

- `images.max_in_history` (default `3`, `0` sends none) - how many of the newest attached images go to the model as images

### Skills

A skill is a directory with a `SKILL.md` file and, optionally, scripts or reference files next to it. Refio looks for `<name>/SKILL.md` in, by priority: `<project>/.refio/skills`, `<project>/.claude/skills`, `<project>/.agents/skills` and `skills` in the Refio home (`~/.refio/skills`). A skill found earlier hides one of the same name found later, so a project skill wins over the user's.

```markdown
---
name: release-notes          # optional, defaults to the directory name
description: Write release notes from the commits since the last tag   # required
---

Instructions for the model...
```

A file without frontmatter, with invalid YAML or without `description` is skipped and a warning goes to the log. Skills are read again a few seconds after a change, without a restart.

How they are used:

- The model sees a `<SKILLS>` block with the name and description of each skill (at most 40 entries, about 3000 characters) and loads one with the read-only `skill` tool, available in PLAN and AGENT. The tool returns the instructions, the skill's directory and the files in it.
- The user types `/<skill-name>` in the TUI or the IDE: it is replaced by the skill's instructions and a line naming its directory, like a prompt template. The completion lists skills with their descriptions. A built-in command (`/goal`, `/until`, `/long`, `/attempts`, `/memory`, the TUI's own commands) or a prompt template of the same name wins over a skill.

### UI State

Persisted UI preferences.

```yaml
ui:
  selectedMode: "CHAT"          # CHAT, PLAN, or AGENT
  selectedModel: ""             # Currently selected model (empty = auto)
  tuiTheme: "default"           # TUI colour theme: default, nord, dracula, gruvbox, tokyo-night, catppuccin,
                                #   one-dark, monokai, everforest, solarized-light, github-light
                                #   (the two light ones are for a terminal with a light background)
```

The `ui:` section holds what the user last picked in the sidebar, plus the terminal UI's colour theme (`/theme` or Settings > Theme). User-facing preferences (`reasoningEffort`, `noEgressEnabled`, `executionMode`) now live under `general:` (see *General Settings* above).

### Custom Prompts (Project-Specific)

Define custom system prompts for your project.

```yaml
prompts:
  # Override the default chat system prompt
  systemChat: |
    You are a helpful coding assistant for this Kotlin project.
    Follow the project's coding conventions documented in CLAUDE.md.
    Use 4-space indentation and prefer immutable data structures.

  # Override the default planning prompt
  systemPlan: |
    You are a planning assistant. Create detailed, step-by-step plans.
    Consider edge cases and error handling in your plans.

  # Override the default agent prompt
  systemAgent: |
    You are an autonomous coding agent.
    Always run tests after making changes.
    Prefer small, focused commits.

  # Define custom slash commands
  commands:
    - name: "fix"
      description: "Fix code issues"
      content: "Analyze and fix any issues in the selected code. Explain what was wrong."
      enabled: true

    - name: "refactor"
      description: "Refactor code"
      content: "Refactor the selected code for better readability and maintainability."
      enabled: true

    - name: "test"
      description: "Generate tests"
      content: "Generate comprehensive unit tests for the selected code."
      enabled: true

  # Define custom rules (always included in context)
  rules:
    - name: "coding-style"
      content: "Always use 4-space indentation. Prefer val over var."
      enabled: true

    - name: "testing"
      content: "Include unit tests for all new functionality."
      enabled: true
```

### MCP Server Configuration (Project-Specific)

The `mcp:` section below describes Model Context Protocol servers in YAML. Refio does not start servers from it yet: the servers it connects are the ones added in Settings (stored in the database) and those given with `--mcp-server` (the CLI) or by an ACP client. Refio's own export of the stored servers writes this format. The section of a project file is read only in a [trusted project](#project-trust), so a repository cannot start a server through it before you answer.

```yaml
mcp:
  servers:
    - id: "github"
      displayName: "GitHub"
      type: "STDIO"
      command: "npx"
      args: ["-y", "@modelcontextprotocol/server-github"]
      accessMode: "READ"
      enabled: true
      env:
        - name: "GITHUB_TOKEN"
          value: "${GITHUB_TOKEN}"    # Use environment variable
          isSecret: true

    - id: "filesystem"
      displayName: "Filesystem"
      type: "STDIO"
      command: "npx"
      args: ["-y", "@modelcontextprotocol/server-filesystem", "./docs"]
      accessMode: "READ_WRITE"
      enabled: true

    - id: "postgres"
      displayName: "PostgreSQL"
      type: "STDIO"
      command: "npx"
      args: ["-y", "@modelcontextprotocol/server-postgres"]
      accessMode: "READ"
      enabled: false
      env:
        - name: "POSTGRES_CONNECTION_STRING"
          value: "postgresql://user:pass@localhost:5432/db"
          isSecret: true
```

### Hooks

Hooks run a shell command or show a notice at fixed points of an agent turn. They live under `hooks:` in `~/.refio/config.yaml` or `<project>/.refio/config.yaml`. In a trusted project, for each event the project's list replaces the user's list for that event; in a project that is not trusted, the project's hooks are left out and only yours run.

Hooks from `<project>/.refio/config.yaml` run commands that come from the repository, with your user's rights, so they run only after you trust the project as it is now; see [Project Trust](#project-trust).

```yaml
hooks:
  before_tool:
    - action: run_command
      match: "run_terminal_command|run_process_background"   # regex on the tool name
      modes: [AGENT]                                          # optional; PLAN, AGENT
      command: "./scripts/check-command.sh"
      timeout: 10000                                          # ms, default 30000
      on_failure: block                                       # optional; allow (default) or block
  after_tool:
    - action: notify
      match: "code_editing|multi_edit"
      message: "{toolName} finished (success={success})"
  before_turn_end:
    - action: run_command
      command: "./gradlew -q compileKotlin >/dev/null 2>&1 || { echo 'The project does not compile' >&2; exit 2; }"
```

**Events.**

| Event | When | What a block does |
|---|---|---|
| `before_turn_loop` | A user message is about to start a turn | The turn does not start. The user sees `Blocked by a hook: <reason>`. The message is not stored, so it never reaches the model later. |
| `before_tool` | A tool call is about to run, before any approval question | The tool does not run and the user is not asked about it. The model gets a failed result `Blocked by a hook: <reason>` (counted like a refused permission, not like a tool error) and the turn goes on. |
| `after_tool` | A tool call has finished (success or failure) | The call cannot be undone; `Hook note: <reason>` is appended to the result the model reads. |
| `before_turn_end` | The agent answered without a tool call and is about to finish | The turn goes on: the reason is sent to the model as an instruction to keep working. Hooks may send the agent back at most 3 times per turn; this limit is separate from the completion judge's, so neither uses up the other. |
| `after_turn_loop` | After each iteration of the turn loop | Ignored (observe only). |
| `on_agent_complete` | A turn finished successfully | Ignored (observe only). |
| `on_agent_error` | A turn was cancelled, a streaming guardrail stopped it, or it hit the iteration limit (other stops do not fire it; use `on_turn_end`) | Ignored (observe only). |
| `on_turn_end` | Once after every turn that started, whatever ended it (not after a turn refused by `before_turn_loop`) | Ignored (observe only). |

A `before_turn_loop` hook runs for messages that start a turn; resuming a paused turn after an approval does not ask it again.

**Fields.** `action` is `run_command` (needs `command`) or `notify` (needs `message`). `match` is a regular expression searched in the tool name, or in `stopReason` for `on_turn_end` (for example `match: "^CANCELLED$"` runs only for cancelled turns); it applies only to those events. `on_failure` is `allow` (default) or `block`; see Failures below. `modes` limits the hook to the listed modes. `timeout` is in milliseconds (default 30000).

**How a command runs.** Through `sh -c` (`cmd /c` on Windows), in the project root. Hooks of one event run one after another, in the order written; after the first block the rest of that event's hooks do not run.

- **stdin** - one JSON object: `event`, `taskId`, `mode`, `agentName` and `iteration` where known, `toolName`, `toolArgs` (the call's arguments as a JSON object), `toolResult` (cut to 8 KB, with `toolResultTruncated: true` when cut), `success` (boolean), `userInput` (the user's message; for `before_turn_end` the request being worked on) and `finalResponse` (for `before_turn_end`, the answer the agent is about to give, cut to 8 KB). Fields that do not apply to the event are left out. A command does not have to read stdin.
- **`on_turn_end`** gets `taskId`, `mode`, `agentName`, `depth`, `success` (boolean), `stopReason` (COMPLETED, CANCELLED, COST_LIMIT, TIME_LIMIT, MAX_ITERATIONS, EXCEPTION, STREAM_GUARDRAIL, GUARDIAN_INCOMPLETE, TOOL_ERROR_RATE, REPETITION_LOOP, ... as in `run.json` `stopReason`), `iterations` (absent after an exception or a cancel), `interruptedBy` (only for CANCELLED: `user` for Stop/Esc, `client` for ACP `session/cancel`, `shutdown` when the program closes, `unknown`) and `error` (for EXCEPTION and STREAM_GUARDRAIL). After a cancel its hooks get at most 10 seconds, whatever their `timeout`.
- **Environment** - `REFIO_EVENT`, `REFIO_TASK_ID`, `REFIO_TOOL_NAME` (tool events), `REFIO_STOP_REASON` (`on_turn_end`) and `REFIO_PROJECT_DIR`.
- **Output and stopping** - the first 64 KB of stdout and of stderr are kept, the rest is read and dropped. On timeout, and when the turn is stopped (Stop, Esc, ACP cancel) while a hook runs, the command and the processes it started are killed at once. A process that detached itself from the command (a double fork, `setsid`) is not its child any more and keeps running.
- **`{key}` placeholders** - `{taskId}`, `{mode}`, `{toolName}`, `{success}`, `{agentName}`, `{iteration}`, `{error}` and the like are replaced in `command` with the value quoted for the shell: single quotes on POSIX, so a value is always one argument and can never start a second command. Do not put quotes around a placeholder yourself (`"{toolName}"` would keep the quotes). On Windows a value made of plain characters is inserted as is and anything else is wrapped in double quotes; `cmd` still expands `%NAME%` inside quotes, so on Windows read values from stdin or the environment instead. In `notify` messages placeholders are replaced without quoting.

**Blocking.** A `run_command` hook blocks when:

- it exits with code **2** - the reason is its stderr, or its stdout when stderr is empty;
- it exits with code **0** and its stdout is a JSON object `{"decision": "block", "reason": "..."}`.

Exit code 0 with plain text, or a JSON object without `decision`, allows. `notify` hooks never block.

**Failures.** A hook fails when its command cannot start, runs past its `timeout`, exits with a code other than 0 and 2 (including being killed), exits 0 with stdout that starts with `{` but is not a JSON object (or is longer than 64 KB), or answers with a `decision` other than `block`, `allow` or `approve`; a hook with a `match` that is not a valid regular expression, a missing `command`/`message` or an unknown `action` fails every time. With `on_failure: allow` (the default) a failure lets the action go ahead; with `on_failure: block` it blocks it like exit code 2, with the reason `hook '<command>' failed (<why>); it is set to on_failure: block`. `block` works only on `before_turn_loop` and `before_tool`; on other events it is ignored with a warning in the log, as is an unknown `on_failure` value, which counts as `allow`. Every failure is written to the log and shown to the user (status line, IDE balloon, `⚑ hook:` on stderr, ACP text) once per hook and turn.

**Notices.** A `notify` hook's message reaches the user: in the terminal UI on the status line, in the IDE as a notification balloon, in `--headless` runs as a `⚑ hook:` line on stderr, and over ACP as a line of agent text.

---

## Key Reference

### Complete Key Mapping

| YAML Path | ConfigService Key | Default Value |
|-----------|-------------------|---------------|
| `general.formatMarkdown` | `general.format_markdown` | `true` |
| `general.streamingEnabled` | `general.streaming_enabled` | `true` |
| `general.advancedView` | `general.advanced_view` | `false` |
| `general.reviewChanges` | `general.review_changes` | `false` |
| `general.reasoningEffort` | `general.reasoning_effort` | `OFF` |
| `general.noEgressEnabled` | `general.no_egress_enabled` | `false` |
| `general.executionMode` | `general.execution_mode` | `AUTO` |
| `general.nativeToolsMode` | `tools.native_tools` | `auto` (`auto` / `always` / `never`) |
| - | `general.execution_isolation` | `auto` (`auto` / `required` / `off`) |
| - | `execution_isolation.extra_writable_roots` | empty (comma-separated absolute paths) |
| - | `execution_isolation.scope` | `model_code` (`model_code` / `all_commands`) |
| - | `execution_isolation.excluded_commands` | empty (JSON list of regexes) |
| - | `general.next_speaker_judge_enabled` | `true` |
| - | `general.judge_extended_reentry_enabled` | `true` |
| - | `general.judge_backend` | `llm` (`llm` / `decision` / `hybrid`) |
| - | `general.judge_decision_threshold` | `0.5` |
| - | `general.judge_hybrid_band_low` | `0.15` |
| - | `general.judge_hybrid_band_high` | `0.85` |
| `providers.ollama.endpoint` | `providers.ollama.ollama_endpoint` | `http://localhost:11434` |
| `providers.ollama.contextSize` | `providers.ollama.ollama_context_size` | `32768` |
| `providers.ollama.keepAlive` | `providers.ollama.ollama_keep_alive` | `1800` |
| - | `providers.ollama_max_concurrent` | `1` |
| - | `providers.max_concurrent` | `4` |
| `providers.anthropic.apiKey` | `providers.anthropic.anthropic_api_key` | - |
| `providers.openai.apiKey` | `providers.openai.openai_api_key` | - |
| `providers.openrouter.apiKey` | `providers.openrouter.openrouter_api_key` | - |
| `providers.gemini.apiKey` | `providers.gemini.gemini_api_key` | - |
| `providers.lmstudio.apiKey` | `providers.lmstudio.lmstudio_api_key` | - |
| `providers.lmstudio.baseUrl` | `providers.lmstudio.lmstudio_base_url` | `http://localhost:1234/v1` |
| `providers.lmstudio.contextSize` | `providers.lmstudio.lmstudio_context_size` | `32768` |
| `providers.zai.apiKey` | `providers.zai.zai_api_key` | - |
| `providers.zai.baseUrl` | `providers.zai.zai_base_url` | `https://api.z.ai/api/coding/paas/v4` |
| `providers.generic_openai.baseUrl` | `providers.generic_openai.generic_openai_base_url` | - |
| `providers.generic_openai.apiKey` | `providers.generic_openai.generic_openai_api_key` | - |
| `providers.generic_openai.model` | `providers.generic_openai.generic_openai_model` | - |
| `providers.generic_openai.contextSize` | `providers.generic_openai.generic_openai_context_size` | `32768` |
| `providers.generic_openai.rawRequest` | `providers.generic_openai.generic_openai_raw_request` | `false` |
| `providers.embeddings.baseUrl` | `providers.embeddings.embeddings_base_url` | - |
| `providers.embeddings.apiKey` | `providers.embeddings.embeddings_api_key` | - |
| `models.defaults.chat` | `default_model.chat` | `qwen3.5:9b` |
| `models.defaults.plan` | `default_model.plan` | `qwen3.5:9b` |
| `models.defaults.coding` | `default_model.agent` | `qwen3.5:9b` |
| `models.defaults.weak` | `default_model.weak` | `qwen3.5:9b` |
| `models.defaults.embedding` | `models.embedding_model` | `ollama/nomic-embed-text` |
| `models.defaults.strong` | `default_model.strong` | - (optional, no fallback) |
| `models.defaults.decision` | `default_model.decision` | - (optional, no fallback; never takes the chat model; `--config default_model.decision=ollama/nimble:9b` works) |
| `limits.apiCallTimeout` | `limits.api_call_timeout` | `360` |
| `limits.toolExecutionTimeout` | `limits.tool_execution_timeout` | `360` |
| `limits.streamingReadTimeout` | `limits.streaming_read_timeout_sec` | `360` (not read by any code path) |
| `limits.streamingRequestTimeout` | `limits.streaming_request_timeout_sec` | `1800` |
| - | `limits.max_retries` | `3` |
| - | `limits.retry_delay_ms` | `1000` |
| - | `limits.rate_limit_rpm` | `60` |
| `limits.maxContextSize` | `limits.max_context_size` | `128000` |
| `limits.maxOutputSize` | `limits.max_output_size` | `16384` (only for models without a known output limit; the others use their own) |
| - | `limits.max_output_chars` | `0` (derive from the model's context window) |
| `limits.maxFileSize` | `limits.max_file_size` | `10` |
| `advanced.readOnlyMode` | `advanced.read_only_mode` | `false` |
| `advanced.autoOptimizePercentage` | `advanced.auto_optimize_percentage` | `85` |
| - | `security.allow_symlinks` | `false` |
| - | `security.allow_loopback` | `false` |
| `rag.enabled` | `rag.enabled` | `true` |
| `rag.indexOnStartup` | `rag.index_on_startup` | `false` |
| `rag.autoIndexOnContextBuild` | `rag.auto_index_on_context_build` | `false` |
| `rag.maxFileSizeMB` | `rag.max_file_size_mb` | `2` |
| `rag.maxChunksPerFile` | `rag.max_chunks_per_file` | `100` |
| `rag.indexBatchSize` | `rag.index_batch_size` | `10` |
| `rag.embeddingsBatchSize` | `rag.embeddings_batch_size` | `50` |
| `rag.cacheTtlMs` | `rag.cache_ttl_ms` | `300000` |
| `rag.maxConcurrentJobs` | `rag.max_concurrent_jobs` | `4` |
| `rag.ignoredDirectories` | `rag.ignored_directories` (comma-separated) | built-in list |
| `rag.searchSimilarityThreshold` | `rag.search_similarity_threshold` | `0.75` |
| `rag.searchTopK` | `rag.search_top_k` | `5` |
| `rag.searchHybridEnabled` | `rag.search_hybrid_enabled` | `false` |
| `rag.searchSemanticWeight` | `rag.search_semantic_weight` | `0.7` |
| `rag.searchIncludeContextChunks` | `rag.search_include_context_chunks` | `false` |
| - | `rag.chunking_mode` | `semantic` (`semantic` / `line_based`) |
| - | `rag.embedding_cache_size` | `2000` |
| - | `rag.search.cache_ttl_seconds` | `60` |
| - | `project_analysis.max_files` | `400` |
| - | `project_analysis.fingerprint_limit` | `2000` |
| - | `project_analysis.cache_ttl_ms` | `600000` |
| - | `ui.intent_classification_enabled` | `false` |
| `ui.selectedMode` | `ui.selected_mode` | `CHAT` |
| `ui.selectedModel` | `ui.selected_model` | - |
| `ui.tuiTheme` | `ui.tui_theme` | `default` |
| `context.recentWorkFullDataLimit` | `context.recent_work.full_data_limit` | `5` |
| `context.recentWorkSummaryMaxLength` | `context.recent_work.summary_max_length` | `1000` |
| `context.budgetTotalTokens` | `context.budget.total_tokens` | `0` (derive from model) |
| `context.budgetInputRatio` | `context.budget.input_ratio` | `0.85` |
| `context.workingMemoryMaxFacts` | `working_memory.max_facts` | `20` |
| `context.budgetSections.<name>` | `context.budget.section.<name>` | - |
| `tools.permissions.<tool>` | `tools.permissions` (one JSON document) | per-tool smart default |
| - | `tools.batch_enabled` | `true` |
| `tools.envPassthrough` | `tools.env_passthrough` (comma-separated) | empty (user configuration only) |
| - | `tool_summary.enabled` | `true` |
| - | `tool_summary.min_length` | `500` |
| `context.toolOutputPreviewChars` | `tool_summary.preview_chars` | `4096` |
| `verify.enabled` | `verify.enabled` | `true` |
| `verify.command` | `verify.command` | empty (autodetect); from the project file only in a trusted project |
| `verify.maxRepairRounds` | `verify.max_repair_rounds` | `2` |
| - | `agent.max_turn_minutes` | `60` (`0` disables) |
| - | `agent.max_cost_usd` | `0.0` (disabled) |
| - | `agent.max_format_nudges` | `2` |
| - | `agent.decision_temperature` | `0.7` |
| - | `agent.prompt_layout` | `trailing` |
| - | `agent.max_consecutive_tool_errors` | `5` |
| - | `agent.task_verification_enabled` | `false` |
| - | `agent.json_thinking_xml_tags` | `thinking,think` |
| - | `agent.handoff_note` | `true` |
| - | `agent.handoff_note_timeout_seconds` | `120` |
| - | `long_task.max_rounds` | `12` |
| - | `long_task.max_minutes` | `240` (`0` disables) |
| - | `long_task.max_no_progress_rounds` | `3` |
| - | `long_task.check_timeout_seconds` | `600` |
| - | `long_task.progress_file` | `true` |
| - | `long_task.repeat_warning_rounds` | `2` |
| - | `attempts.count` | `1` (off) |
| - | `attempts.isolation` | `worktree` |
| - | `attempts.max_parallel` | `2` |
| - | `attempts.max_copy_mb` | `300` |
| - | `llm.retry_max_seconds` | `300` (`0` disables) |
| - | `memory.enabled` | `true` |
| - | `memory.max_chars` | `4000` |
| - | `images.max_in_history` | `3` |
| - | `logs.retention_days` | `30` (`0` keeps everything) |

---

Note: `ui.selected_model` stores the model chosen in the chat UI. It does not overwrite
`models.defaults.*`. When the UI is set to Auto, the per-operation defaults are used.

## Examples

### Minimal User Config

```yaml
# ~/.refio/config.yaml
providers:
  ollama:
    endpoint: "http://localhost:11434"

models:
  defaults:
    chat: "ollama/qwen3.5:9b"
```

### Full User Config

```yaml
# ~/.refio/config.yaml
general:
  formatMarkdown: true
  streamingEnabled: true
  advancedView: true

providers:
  ollama:
    endpoint: "http://localhost:11434"
    contextSize: 65536

  anthropic:
    apiKey: "sk-ant-api03-..."

  openai:
    apiKey: "sk-proj-..."

models:
  defaults:
    chat: "anthropic/claude-3-5-sonnet-20241022"
    plan: "anthropic/claude-3-5-sonnet-20241022"
    coding: "anthropic/claude-3-5-sonnet-20241022"
    weak: "ollama/qwen3.5:4b"
    embedding: "ollama/nomic-embed-text"
    strong: "anthropic/claude-3-5-sonnet-20241022"  # optional, enables delegate_to_strong_model tool

  visibility:
    "ollama/qwen3.5:9b": true
    "ollama/qwen3.5:14b": true
    "anthropic/claude-3-5-sonnet-20241022": true
    "openai/gpt-4o": true

limits:
  apiCallTimeout: 300
  maxContextSize: 200000
```

### Project Config for a Kotlin Project

```yaml
# <project>/.refio/config.yaml
prompts:
  systemChat: |
    You are a Kotlin expert working on this IntelliJ plugin.
    Follow the guidelines in CLAUDE.md.
    Use Kotlin idioms and prefer immutable data.

  commands:
    - name: "review"
      description: "Code review"
      content: "Review this code for Kotlin best practices, potential bugs, and performance issues."
      enabled: true

rag:
  ignoredDirectories:
    - ".git"
    - ".idea"
    - "build"
    - "gradle"
    - ".gradle"

mcp:
  servers:
    - id: "github"
      displayName: "GitHub"
      type: "STDIO"
      command: "npx"
      args: ["-y", "@modelcontextprotocol/server-github"]
      accessMode: "READ"
      enabled: true
```

---

## Troubleshooting

### Config Not Being Applied

1. **Check file location**: Ensure the config file is in the correct location
2. **Validate YAML syntax**: Use a YAML validator to check for syntax errors - a file that fails to
   parse is reported in the log and the previous values stay in effect
3. **Restart or reload**: files are applied at startup; **Settings → Reload from YAML** re-applies
   both the user and the project file without a restart
4. **Did you change the same setting in the UI?** That change wins until the file is edited again.
   Touch the file (any real content change) and restart, or use "Reload from YAML"

### API Keys Not Working

1. **Check key format**: Ensure the key is quoted if it contains special characters
2. **Check provider section**: Keys must be under the correct provider
3. **Don't commit keys**: Keep API keys in user config only

### Models Not Appearing

1. **Check visibility settings**: Ensure the model is set to `true` in visibility
2. **Check provider connection**: Verify the provider (e.g., Ollama) is running
3. **Check model format**: Use `provider/model-id` format (e.g., `ollama/qwen3.5:9b`)

### Debugging Config Loading

Enable debug logging to see which config sources are being loaded:

```
-Didea.log.debug.categories=#pl.jclab.refio.core.config
```

Check the IDE log for messages like:
```
INFO: Loaded user config from ~/.refio/config.yaml
INFO: Loaded project config from /path/to/project/.refio/config.yaml
INFO: Applied project config: general.no_egress_enabled = true
INFO: Materialized project config from /path/to/project/.refio/config.yaml: 4 keys
INFO: Using chat model from YAML: qwen3.5:9b
```

---

## Programmatic Access

For plugin developers, configuration can be accessed via `ConfigService`:

```kotlin
val configService = ConfigService(configRepository, projectId, projectRoot)

// Get value with full hierarchy lookup
val value = configService.get("general.format_markdown")

// Get value from YAML only
val yamlValue = configService.getFromYaml("general.format_markdown")

// Reload YAML config
configService.reloadYamlConfig()

// Get merged YAML config object
val config = configService.getYamlConfig()
```


## Local execution profiles

All models and providers default to `medium` for top-level AGENT turns. The previous `auto` setting also selects `medium`. CHAT, PLAN and subagents keep their own policies. Use `off` or `large` for the full tool set, `small` for a tighter selection or `medium` for the combined policy. For individual trials use `tools`, `prompt`, `edit`, `verify`, `recover` or `state`. These settings are run overrides. A request for REQUEST_MORE_TOOLS expands the selection once within the existing permissions.

Every profile uses the same system-agent.md, response contract and registered tool definitions. The prompt setting shortens tool descriptions and selection hints. The tools setting filters the initial list. Successful writes and failures do not rotate the list. An explicit REQUEST_MORE_TOOLS reply restores the permitted set for the rest of the turn. The edit setting favors code_editing and advance_code_editing, with an optional exact start_line for ambiguous matches. The recover setting allows one strategy change on eligible repetitions. The state setting includes a bounded progress summary in an existing recovery notice. Ordinary iterations keep the standard prompt layout.

The combined profile checks pending source paths with check_code up to three times at completion when verify.enabled is true. Untrusted projects get syntax only. A partial check is reported separately. The project verifier still runs according to its own policy.

For an opt-in Ollama trial, `--config agent.replay_tool_thinking=true` permits replay of reasoning up to 2048 characters per tool call message in the current request when thinking and native tools are enabled. Default false. Tool names accompany text results independently.
