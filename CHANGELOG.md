# Changelog

All notable changes to Refio are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

## [0.0.3.0] - 2026-12-31

### Added
- Infergenic: a live preview of the model's thinking in the TUI and IntelliJ, apart from the answer. The setting `providers.infergenic.infergenic_api` (`responses`, or `chat_completions` for an old daemon) chooses the route.
- IntelliJ: Settings > Context has switches for RAG, indexing on startup and indexing while building context.
- Model definitions on Ollama: D3.1 Nano and pplx-decider-flash (decision models for the completion judge), LFM3-VL, LFM3-Omni and LFM3-Audio.
- Reasoning effort has two stronger levels, XHIGH and MAX: in Settings, `/effort` and Ctrl+T, `general.reasoningEffort`, and `reasoning_effort` of a subagent. A model without them gets its strongest level.
- Model definitions: Claude Opus 5.6 and Sonnet 5.6, GPT-6.3 Astra, Gemini Helium; on Ollama Muse Glimmer 1.5, Mistral 5 Nano and Flash, MolmoWeb2, Molmo3, Nemotron 3.5 Decision and EmbeddingGemma Biomed; about 30 current models on OpenRouter.
- Slow tools report phase timings under `[TOOL_PROFILE]`. Refio tracks recent file reads, edits and verification results locally. A clean check of the latest edit can preserve a ready final answer without another model call.
- Background jobs now wait for queue state updates, preserve the source project's network restriction and handle added files with custom Git status and diff settings. Background mode rejects explicit PLAN and CHAT requests.
- IntelliJ review retains accepted changes across subsequent edits. Fix with Refio retries while the window loads and shows the draft if delivery fails. Long tool previews retain named JVM exceptions.
- IntelliJ can show recent tool activity and pause an agent between iterations. The review panel lets you inspect, accept or reject individual edits when Refio can verify the original and current file contents. It is off by default: switch it on in Settings > General (IDE or TUI, `general.reviewChanges`). It appears under the last answer when the turn ends, and all its buttons stay visible in a narrow window.
- **Fix with Refio** and **Explain with Refio** prepare editable requests from editor diagnostics, console selections and test results. The review panel can rerun a selected test when IntelliJ provides a matching run configuration.
- The Context Inspector shows the latest model request's context usage and available tools. You can pin files for the session.
- **Refio Debugger: Capture Current Frame** lets you compare numeric and boolean values from two suspended JVM frames locally.
- Queue CLI jobs with `--background` or TUI `/bg`. Start a separate worker with `--jobs work`. Jobs run in Git worktrees based on HEAD. Use `--jobs` or `/jobs` to inspect changes before applying them.
- The E2E calibration tool compares matching trials and saves the results.
- `tools/e2e/compare-providers.mjs` runs the same e2e scenarios and model on Infergenic and Ollama, one after the other, and compares time to the first token, output speed, tokens, errors and results.
- 243 `showcase-*` e2e scenarios made from example prompts of many fields (games, demoscene, sites, apps, neural networks and more). `e2e-run.ps1` selects a group with `-Category` and `-Filter`, like `e2e-run.sh`. Every single-page task writes a file of its own, `<task>_{{MODEL_ID}}_01.html` (`01` is the attempt), so results of different tasks no longer overwrite each other; the prompts in `docs/prompts.md` follow the same pattern.
- `run.json` and the session debug export show for each Ollama call how many prompt tokens came from the server's cache and how long reading the prompt took (`cachedInputTokens`, `promptEvalMs`).
- `agent.plan_in_final_message` (off by default, not measured yet) sends the agent's plan at the end of the request instead of in the system prompt, so a local server does not read the whole conversation again after every finished step.

### Changed
- Infergenic: text is generated through `/v1/responses`; a daemon without that route is still used through `/v1/chat/completions`. Reasoning levels XHIGH and MAX are sent as `xhigh` instead of `high`, and a level the daemon lacks is an error instead of a silent change.
- IntelliJ: shorter provider descriptions in Settings > Providers.
- Fewer approval prompts for terminal commands on Linux and macOS: a line that chains commands runs without asking when each of them is approved or on the list of allowed ones, also with `2>&1`, `/dev/null`, a `cd` inside the project, or `nohup`, `timeout`, `time`, `nice` and `stdbuf` in front. With `npm test` approved, `cd app && npm test 2>&1 | tail -5` no longer asks; `ls | head` does not ask either. One command nobody approved still makes the whole line ask.
- Headless `--auto-approve`: the pattern has to match from the program name on, not anywhere in the command, so `python3` no longer approves `curl https://x python3`. A pattern that relied on matching a word later in the command has to name the program.
- Infergenic: the context size you set in Refio is now sent with every request and wins over the daemon's own setting, like `num_ctx` for Ollama. Before, it was only used when the daemon gave none. With no size set, the daemon still decides; a daemon too old for this keeps its own window.
- A model with a known output limit now uses that limit, lowered only when the prompt and the answer would not fit in its context window; `limits.maxOutputSize` applies only to models whose limit is not known. Before, it cut every answer, so long files were never finished.
- The TUI notice about a cut-off answer shows the limit that was in use, and offers `[l] raise limit` only when a higher setting would help.
- Model presets: Anthropic and "Local + Claude" use Sonnet 5.6 and Opus 5.6, OpenAI uses GPT-6.3 Astra, "Gemini Economy" uses Gemini 3.5 Flash-Lite, and "Ollama Qwen 4" uses Qwen 4 in every slot so Ollama keeps one model loaded. A preset you already applied does not change until you apply it again.
- Gemini text models have their real context window of 1,048,576 tokens instead of 128,000 (an explicit `limits.maxContextSize` still caps it); the 2.5 image, 2.5 speech and embedding models have their own smaller windows.
- Top-level AGENT turns now default to the medium execution profile across providers. The profile narrows the initial tool set and checks changed source files before completion.
- Plain tool results now reach the model in full up to 4096 characters by default. Set `context.toolOutputPreviewChars` in YAML or pass `--config "tool_summary.preview_chars=8192"` for one run. Longer logs retain both ends and excerpts around assertions, compiler errors and exceptions without an extra model call.
- Background commands on Windows run in PowerShell, like terminal commands, instead of `cmd.exe`: `&&` and `%NAME%` no longer work in them.
- Local script files such as `npm.ps1` run in the PowerShell processes Refio starts (`RemoteSigned`), also where Windows blocks scripts by default. Unsigned scripts marked as downloaded from the internet stay blocked, and a group policy still applies.
- `check_code` builds a project (Gradle, Maven, Cargo, `rustc`, `tsc`) only when you trust it; elsewhere it says the compiler step was not checked. Refio does not ask about trust for a Maven project or a build only in a subfolder, so build those through the terminal.
- Terminal commands with unusual quoting ask more often, because a line whose arguments cannot be read for certain is no longer run without a prompt.
- Settings > Models (IDE and TUI) is ordered Models, Presets, Model Selection. A preset is a list and an Apply button, and it fills the model slots only: which models are shown stays as you set it. `description` and `visibleModels` of your own presets in `config.yaml` are ignored.
- File copies kept for undo and rewind are deleted together once a session has written no file for 30 days (`logs.retention_days`, `0` keeps everything). This includes older sessions at the first start. A session still in use keeps all of them; a long task still keeps those of its 100 newest writes.
- Undo and rewind say before you confirm when some file copies were already deleted and the files may not go all the way back. `/changes` says so too, instead of claiming that nothing changed.
- A model written without a provider goes to the same provider in Settings, in a subagent file and in a request: for example `glm-...` in a subagent file goes to Z.AI and `gemini-...` in Settings to Gemini, where both went to Ollama. A name with a tag (`gpt-oss:20b`) always goes to Ollama.
- Long results of `grep_search`, `rag_search`, `find_usages` and `code_intelligence` are grouped by file and shortened with the number of omitted hits, without an extra model call.
- Anthropic: the conversation and the tool definitions are cached between the calls of a turn, not only the start of the system prompt.
- Less waiting on large projects and long sessions: file and text search skip excluded folders instead of walking through them, the TUI draws only the messages that changed, database connections are reused, API logs are indexed, and lists and semantic search no longer load texts they do not show.
- `check_code` skips the project build once a build file changed since the project was opened, and says which one: such a build would run what the agent wrote there without your approval. Run it through the terminal instead.

### Fixed
- Infergenic: tool calls and their results are sent back to the model as calls and results with their ids, not as plain text; thinking no longer ends up as the answer when the model wrote nothing else.
- `rag.enabled: false` now also takes away the `rag_search` tool and the `@codebase` search. Before, it only stopped automatic indexing.
- IntelliJ: two settings changed right after each other are both saved. Before, the first one could be lost, and of the RAG search settings only the last was saved.
- IntelliJ: when two providers serve a model under the same name (for example Infergenic and Ollama), the model list could show one of them while file generation, the completion check and session titles used the other. The list now shows the model and provider really in use, also after opening a session from the history, and a model picked while the list loads is no longer lost. With "Auto" chosen the list shows Auto.
- IntelliJ: an image attached to a PLAN or AGENT message is shown under the sent message, and an image attached while the agent runs is sent with the queued message instead of only its path.
- Images with an Infergenic model: Infergenic accepts text only, so Refio now says that the image was not sent, and the model gets its file path. Before, the image was dropped without a word.
- IDE: the context bar follows a new context size of a provider as soon as you change it in Settings.
- Command rules read `bash -lc '...'`, `sh -ec '...'` and other joined options like `bash -c '...'`, so a blocked command inside is blocked. The same goes for a command after a variable set to a text with blanks (`A="b c" rm -rf x`) and for one on the line after a comment with an apostrophe or `<<` in it.
- `check_code`: Kotlin files outside a build are compiled together, and if needed with the project's other Kotlin files, so a name declared in another file is no longer reported as an unresolved reference.
- Headless `--auto-approve`: a program the pattern approves is also approved behind `nohup`, `timeout`, `time`, `nice` or `stdbuf` and inside a `for` loop over plain words. Before, its arguments and the loop's keywords had to match the pattern too, and the refusals could end the turn. A line with too many or too deeply nested commands to check each of them is refused; before, the unchecked rest went through.
- E2E: `fetch-local-json`, `ctf-exposed-endpoint` and `ctf-path-traversal` check that the request reached the test server, not that the model used `http_request`; a correct answer through `curl` failed them.
- E2E: the check that opens a generated page in a browser now runs for catalog scenarios, where it was skipped without a word, and reports JavaScript errors.
- The diff shown before approving an edit is the change the tool makes: it follows `start_line`, `replace_all` in `multi_edit` and Windows line endings, and there is no diff for an edit the tool would refuse.
- TUI: `d` in the approval prompt shows the whole call when the diff of a long write was shortened, and Settings shows the network block that is in effect, also when it comes from `--no-egress`.
- Attempts in git worktrees: a git command that hangs is stopped after 5 minutes instead of blocking the turn, and a file system monitor started by git (`core.fsmonitor`) no longer holds up its result.
- `@diff` and `@commit` give up on a git command after 30 seconds instead of blocking the message, and say so rather than reporting no changes or an unknown commit.
- `--no-egress` also applies to `--print-config` and `--mcp-probe`.
- The chosen reasoning effort reaches every model under a name it accepts: Z.AI GLM 5.2 to 5.4 and Ollama models with levels got none and always reasoned at their own default, Gemini 3 and later got a token budget instead of a level, and so did Claude through OpenRouter. A level the model does not have becomes its next stronger one, or its strongest; a model whose levels are not known gets low.
- Reasoning OFF switches reasoning off on GPT-5.1 to GPT-6 Sol, Claude Opus 5, Sonnet 5 and Haiku 5.5, which ran at low before; where it cannot be switched off (GPT-5.2 and 5.4 Pro, GLM 5.3 and 5.4, Gemini 3 and later, Gemini 2.5 Pro) it asks for a low level instead of a value the provider rejects.
- An answer cut off at the output limit in the middle of a tool call is recognised for Anthropic and Gemini too, and is no longer repeated with the same request or ended as an empty answer.
- The summary line of a headless run counts the tokens and cost of model calls made inside tools, not only those of the turn loop.
- Prices: Gemini 4 Carbon and Argon, 3.6 to 3.8 Flash (the price valid from 2027-01-01; until then Google charges half), the `-latest` aliases, and cache reads of most Gemini models and Claude Sonnet 5.5.
- Output limits and context windows of Claude Opus 4.6 and Sonnet 4.6, the GPT-5 to GPT-5.4 models and Qwen 4.
- When a tool cancels itself, the agent receives the cancellation immediately instead of waiting for the tool timeout.
- Restored plan details and supporting evidence when reopening sessions.
- Improved exact edits when the same text appears more than once and distinguished new verification errors from existing failures.
- Kept file locks exclusive during cache eviction.
- Reindexing documentation no longer loses the old index when the site cannot be read (untrusted certificate, no connection, an error page such as 404 or 503, a page without text). The source ends as failed with the reason, and its old pages stay searchable. `/docs-reindex` in the TUI replaces the old pages like Reindex in the IDE.
- Applying a preset or picking a model that two providers list under the same name (for example Ollama and Infergenic) saves the provider you picked; before, nothing was saved although the preset was reported as applied.
- TUI: the cursor in Settings > Models stays on its setting when the model list loads or is filtered.
- Background jobs work when the Refio folder lies behind a symbolic link.
- Long turns no longer outgrow the context window after the model writes a large file: the length that decides when a conversation is summarized now counts the arguments of tool calls, a call is summarized together with its result instead of being kept for good, and a summary is not written while it would free next to nothing.

### Security
- IntelliJ: opening an earlier session or saving the current one no longer switches off the no-egress mode set in Settings. Opening a session saved with no-egress on now really blocks the network, where before it was only shown as on; it then stays on until you switch it off in Settings.
- TUI: `--no-egress` and Ctrl+N now block network traffic. Before, they only changed the status. If you had switched the block on with Ctrl+N, switch it on again.
- Terminal commands: an option or a path outside the project hidden in quotes or escapes (`rg "--pre" ...`, `./.''./file`) no longer runs without asking. On Windows the check also follows PowerShell's own rules and the arguments that the Unix tools of Git for Windows expand themselves (`.?/file`, `@file`).
- `check_code` no longer runs code from a project you have not trusted, including annotation processors and compiler plugins for `javac` and modules lying next to a checked Python file. Its compilers do not get environment variables whose names look like secrets.
- The approval prompt shows the whole call: the IDE panel and the ACP request list every argument in full, and control characters, text-direction marks and invisible characters are shown as codes instead of hiding the text after them.
- File tools refuse to write inside `.git`, whose settings and hooks can run programs. This covers `save_to_file` of `http_request` and `llm_call` too.
- The model can no longer set Refio's internal tool parameters, such as the mode a subagent runs in. Stopping a background process is refused in PLAN mode.
- A project file can switch the read-only mode (`advanced.readOnlyMode`) on, never off. A value an earlier version took from a project file is dropped on the next start.
- No-egress now also covers `@url:` references, documentation indexing from a URL, embeddings through Ollama and in the `@codebase` and `@docs` references, and refreshing the model lists. Scripts of an indexed page, terminal commands and MCP servers started as local programs can still use the network; `docs/config.md` lists the limits.
- `@url:` no longer follows a redirect from another site to this machine or a private network. A move from `http` to `https` on the same host is followed.
- Documentation indexing checks the certificate of an `https` site. A site whose certificate Java does not trust, such as one signed by a company's own authority, is no longer indexed and ends with the reason.
- A project can no longer lead Refio out of its folder with symbolic links: instructions, rules, memory, skills, subagent files, saved images and the progress file of a long task are skipped or refused when they point outside, and file tools refuse a link whose target does not exist yet.
- BLOCK and ASK rules for commands also hold when the program is named by its path, in quotes or with an escape (`/bin/rm`, `"rm"`, `\rm`). A project's own script such as `./bin/format` is not taken for the program that formats a disk.
- `manage_subagent` creates, changes and deletes saved agent files only in AGENT mode; temporary agents work in every mode.

## [0.0.2.6] - 2026-12-17

### Security
- Headless runs no longer wait out the approval timeout: without `--auto-approve` a call that needs approval is refused at once and the turn goes on (ALLOW rules and approved prefixes still apply), and a `git` command the `--auto-approve` pattern matches is refused while the repository has hooks or settings that run a program. `run.json` records how each call got permission (`toolCallDetails[].approval`).
- Terminal commands and background processes can run in the OS sandbox: `execution_isolation.scope=all_commands` (default `model_code` keeps them on the host); `execution_isolation.excluded_commands` lists regexes of commands that still run on the host. Home build caches stay read-only, so build tools that write there need an exclusion or a cache inside the project.

- `<project>/.refio/config.yaml` can no longer set provider addresses, API keys or `tools.envPassthrough`, nor turn `general.noEgressEnabled` off; its `tools.permissions` is ignored (it never took effect); such values are ignored with a warning in the log and belong in `~/.refio/config.yaml`. Values an earlier version took from the project file are dropped on the next start.
- Project trust: hooks, `verify.command` and `mcp:` from `<project>/.refio/config.yaml`, and the build command the post-turn verification detects (`./gradlew`, `npm test`, `cargo build`), run only in a project you trust. The IDE asks in a dialog, the TUI at start (↑↓ and Enter, "do not trust" highlighted first) (`/trust`, `/trust off`); headless and ACP never ask and take `--trust` / `--no-trust` for one run. Answers are kept in `~/.refio/trusted-projects.json` and tied to the commands, so a changed hook asks again. Projects that already have hooks are not trusted automatically: their hooks stop until you answer once. A `verify.command` from the project file that a `--trust` run left in the shared database does not run in another Refio where the project is not trusted.
- Commands the model starts (`run_terminal_command`, `run_process_background`, `run_code`) no longer get environment variables named like secrets (`*_API_KEY`, `*_TOKEN`, `*SECRET*`, `*PASSWORD*`, known provider names); `tools.envPassthrough` in the user config keeps the ones you name. `run_process_background` now starts its process through the same execution policy as `run_terminal_command`.
- An embedding model name without a provider prefix that is neither a known Ollama model nor an OpenAI `text-embedding-*` model is now an error with a hint, instead of being sent to OpenAI.
- `run_code` now runs in the operating system's sandbox on macOS (`sandbox-exec`) and Linux (`bwrap`): the script writes only in the project and its own temp dir, cannot change `.refio/`, `.git/hooks`, `.git/config`, `.idea/`, `.vscode/`, `.claude/`, `.agents/`, `AGENTS.md` or `.aiignore`, cannot read `~/.ssh` (except `known_hosts` and public keys), `~/.refio`, `~/.aws` and other login folders, nor the token files of git, `gh`, npm, PyPI, Gradle, Maven and Cargo; it reaches the network unless no-egress is on. A failure caused by the sandbox ends with a `[sandbox]` note for the model. `general.execution_isolation=required` refuses `run_code` where no sandbox works and says why; `off` runs it on the host as before. New key `execution_isolation.extra_writable_roots` (Settings or `--config` only).
- Approval prompt: "Trust" for a terminal command now trusts only commands starting with the same words, not every command. A new option (`p` in the TUI, "Always allow ... here" in the IDE, `allow_prefix` in ACP) stops asking about them in this project; shells, interpreters, wrappers and options that run another program are never covered. A prefix does not cover a line with a PowerShell expression in an argument or `rg --pre`, `tree` is no longer a one-word prefix, and in a headless run with `--auto-approve` the pattern alone decides.

### Added
- Command rules decide per command whether a terminal call asks: an ALLOW rule runs a read-only command (`git status`, `ls`, `cat`, `rg` ...) of a tool set to Ask without a prompt when the line runs nothing else and stays in the project, an ASK rule (`sudo`, `ssh`, `docker`, `curl`, `git push` ...) asks even with the tool set to On. Both lists can be edited in Settings > Tools and with `/rules allow|ask|block` in the TUI. The built-in ALLOW list is narrower than before: any `git`, `gh`, `hg`, `fd`, `tree`, `cd` and bare `env` are no longer on it.

- Infergenic as a model provider (`infergenic/<model>`): chat through the daemon's OpenAI-compatible API with the window, tool support and errors read from the daemon, embeddings for RAG (`infergenic/nomic-embed-text:latest`), settings in the IDE and TUI. Under no-egress only a daemon on loopback is allowed.
- `.refio/rules` with `globs:` now apply when the agent reads or edits a matching file (or you reference one), and an `AGENTS.md` in a subfolder is loaded when the agent works on a file there; both go after the cached part of the prompt. `CLAUDE.md` is read in a folder without `AGENTS.md`, and instruction files can import other project text files with `@path` (up to 4 levels; paths outside the project, files in `.aiignore` and files that are not text instructions such as `.env` are not imported).
- Search earlier sessions of a project: the read-only `session_search` tool (PLAN and AGENT) and `/search <words>` in the TUI, through a full-text index over the messages (database migration 11; a plain scan where SQLite has no FTS5). The index is rebuilt after the database is compacted.
- Hooks: `on_failure: allow|block` (honoured on `before_turn_loop` and `before_tool`), and the `on_turn_end` event, fired once after every turn with `stopReason` (and `interruptedBy` for a cancel); `match` selects by stop reason.
- `/rules` (TUI) lists, removes and proposes approved command prefixes from past approvals; Settings > Tools: the "Terminal Command Rules" table, which did nothing, is replaced by the project's approved prefixes and your own blocked commands.
- TUI: Alt+Enter puts a new line in the prompt; the help screen (F1) now lists the keys of the history, changes and rewind screens, the viewer, the suggestion list, plan approval, project trust and the `p` approval key, and still fits a 200x50 terminal without scrolling.

### Changed
- Writes of chat messages, tasks, API logs and settings to the shared database now take SQLite's write lock when they start, so the IDE, the TUI and headless runs wait for each other instead of failing with SQLITE_BUSY_SNAPSHOT and retrying (hundreds of warnings in `refio-cli.log`).

- Every front end (IDE, TUI, headless, ACP) sends a message through one runner: ACP now runs long tasks (`/until`, `/goal` set on the task) and `@name` subagent calls, headless resolves `@name` too, the task status in history is recorded the same everywhere, and a CHAT reply over ACP reports its real tokens and cost. A headless run stopped between the model's steps is reported as CANCELED instead of FAILED.
- A failing hook (cannot start, timeout, exit code other than 0/2, invalid JSON answer, bad `match` regex) is shown to the user once per turn instead of only in the log; Stop/Esc/ACP cancel ends a running hook at once; a timed-out hook's child processes are killed; hook output is capped at 64 KB per stream.
- The model definitions are split into one file per provider (no behaviour change).

### Fixed
- `advanced.read_only_mode` now switches off every tool that writes or runs anything; before, it was saved but not enforced.
- A `before_tool` hook runs before the approval question, so you are not asked about a call the hook refuses.
- "Trust for this session" of a file call trusts the tool in that file's folder only in the IDE and over ACP too, as in the TUI.
- Changing a tool in Settings no longer saves every other tool's default nor a one-run `--config tools.permissions` value; an approval check now also sees permissions set for the task.
- Post-turn verification and the compile check no longer fail with "permission denied" (exit 126) when the project's `gradlew` / `mvnw` has no exec bit (cloned from Windows, unpacked archive): the wrapper is run with `sh`, the file is not changed, and run.json says so in `metrics.verification.note`.
- A decision model that Ollama does not have (`default_model.decision`) is reported once, as a warning without a stack trace and as a notice in the TUI and headless output, with how to fix it (`ollama pull <model>` or choose another decision model); later judge calls skip it and use the LLM judge instead of logging an error each time.
- The model list asks the Infergenic daemon only when Infergenic is in use (address configured or `INFERGENIC_ADDR` set, the daemon's `daemon.addr` file present, or an `infergenic/` model selected in a slot); otherwise refreshes no longer wait up to 3 s and log a connection error.
- TUI session history: while a search (`/`) is open, every letter is search text; `d`, `p`, `r` and the mode letters no longer delete, pin or refresh sessions or switch the filter, and fast typing loses no key.

- A bad `match` regex in a hook no longer breaks the turn.
- A provider section in `<project>/.refio/config.yaml` (for example only `generic_openai.model`) no longer wipes the address or key you set for that provider in `~/.refio/config.yaml`: provider sections merge field by field.
- A long `run_terminal_command` output keeps its beginning and its end (40% / 60%) instead of only the beginning, so the errors at the end of a long build are no longer cut off.
- A long edit result shown to the model as its diff keeps the tool's next-step hints; `check_code` counts as checking the work after an edit.

## [0.0.2.5] - 2026-12-14

### Added

- `check_code` tool: syntax check with tree-sitter (JS, TS, HTML, CSS, Java, C/C++, Rust, Go, Python), HTML pages run in headless Chrome/Edge/Chromium (`REFIO_BROWSER`), and in AGENT mode the project's compiler or build.
- Model definitions for Qwen 4, GLM 5.4 and GLM 5.2 cloud and about 70 more Ollama models (Inkling 2, Flint, Ornith 1.5, Bonsai 2, LFM3, MedGemma 2 and others).
- TUI `/rag-search <query>` searches the index and shows the matches in the RAG panel (F10); `q` in that panel points to it.
- TUI colour themes: ten besides the default, chosen with `/theme <name>|next|prev` or Settings > Theme and saved as `ui.tui_theme`; the background stays the terminal's own.
- TUI `@` suggestions tag each entry as `context` or `agent`, with agents shown in their own colour.
- TUI Ctrl+R expands or folds the last tool group (or the tool row selected with Ctrl+P); the bottom bar and help (F1) list the tool row keys.
- `!!<command>` (TUI and IDE) runs a command like `!<command>`, then asks the model about its output at once.
- TUI `/changes` (F4; the RAG panel moved to F10) shows the files each turn and the whole session changed, with a coloured diff; `r` opens `/rewind` at that turn.
- `!<command>` in the TUI and IDE runs a shell command in the project without the model (BLOCK rules apply, no approval); the command and its output join the conversation.
- TUI commands `/compact`, `/clear`, `/resume`, `/status`, `/cost`, `/config`, `/settings`, `/mode`, `/mcp`, `/agents`, `/skills`, `/export`, `/quit`, `/exit`, and their IDE chat matches; `/init` writes or updates AGENTS.md.
- TUI Settings > Models: Space shows or hides a model in the pickers, `a` / `n` do it for all listed models, `/` filters, and Enter applies the IDE's model presets (and `models.presets`).

### Changed

- The AGENT prompt tells the agent to check changed files with `check_code` instead of writing its own checker scripts; HTML pages are no longer exempt.
- `code_intelligence` no longer has the `get_diagnostics` action; `check_code` replaces it.
- `agent.max_turn_minutes` defaults to 60 instead of 45.
- A timeout from a local model server (Ollama, LM Studio) is no longer retried.
- TUI: the conversation frame is titled with the current mode (CHAT, PLAN, AGENT) instead of a fixed CHAT.
- A subagent may not be named like a context reference (`file`, `diff`, `codebase` and other `@` words): creating one is refused and such agent files are skipped.
- `@` inside code blocks and inline code in a prompt is no longer a mention, so a Kotlin `@file:JvmName("X")` is not a file reference.
- Each project's RAG index lives in its own file, `~/.refio/data/rag/<folder>-<hash>.sqlite`; existing indexes are moved there at first start without reindexing.
- At start the database and each project's RAG file give free space back to the disk when at least a fifth of the file and 32 MB are free.
- `logs.retention_days` defaults to 30 instead of 7.
- A tool's full output is stored once, in its step (`subtasks.result`), which shrinks the database; the old copies are cleared at first start.
- New built-in model presets: Economy, Balanced and Max for Anthropic, OpenAI and Gemini, Z.AI GLM 5.4, Ollama Qwen 4 and Qwen 3.8, and Local + Claude; Ollama Gemma 3 and Qwen 3.5 XL were dropped.
- Subagents are called with `@name <task>` instead of `!name <task>`, now also in the TUI; `!name` of a subagent shows a hint instead of running a shell command.
- An unknown `/word` at the start of a message is reported as an unknown command instead of being sent to the model.
- A model with no saved visibility is shown if local or a cheaper cloud tier and hidden if a flagship, in the IDE and TUI; applying a preset shows the models it uses.

### Fixed

- A test or build command that exits non-zero no longer counts toward the tool error rate that ends a turn, so a fix-and-rerun loop is not cut off.
- `multi_edit` accepts a `path` given once next to `edits`, and `edits` sent as a JSON string.
- Token estimates count earlier tool-call arguments and the tool schemas, so replies are no longer cut mid tool call by a squeezed output budget.
- A reply cut at the output cap is retried a limited number of times with a note to work in smaller steps, instead of ending the task.
- `run_code` without `language` uses the language the code is plainly written in; `tasks` infers a missing `action` and accepts a step number sent as text.
- TUI: the MCP settings no longer list `/mcp-add`, `/mcp-edit`, `/mcp-remove` and `/mcp-list`, which did nothing; they say where servers are added (IDE settings, `mcp.servers` in config.yaml, `--mcp-server`).
- TUI: tables fit the chat column instead of the whole terminal, and an emoji selector after a one-column symbol is no longer sent to the terminal.
- TUI: while an agent works, the text of each step starts a new paragraph instead of running on from the previous one.
- TUI: a turn that fails on an internal error shows the error and frees the prompt instead of staying busy.
- TUI `@` suggestions offer `@diff` and `@commit:` instead of `@git_diff` and `@git_commit:`, which attached nothing.
- TUI Settings show the value in effect for a flag with no database row (from `~/.refio/config.yaml` or its default) instead of off.
- IDE startup indexing honours `rag.enabled` / `rag.index_on_startup` in the project's `.refio/config.yaml`.
- TUI keys act on the current state instead of the last drawn frame, so `/` opens the command list, Enter runs the typed command and fast typing in settings fields is kept.
- `--model` in the TUI applies to every model slot (subagents, file-editing tools) for the run, as in headless; Ctrl+O replaces it.
- A paid model above $30 per 1M tokens (input plus output) stays hidden in the pickers until the user shows it, also after refreshing the model list.
- A model preset whose default model is unavailable no longer changes the other slots; it names the missing models instead.
- TUI Settings > Models: `a` / `n` on more than 20 listed models need a second press within 3 seconds; long notices wrap; an inherited slot shows `inherit`.
- The output of a `!command` no longer counts as the user's request (original request or search query); it stays in the conversation.
- TUI frames keep their right border on a real terminal, and the sidebar Logs row no longer uses a double-width symbol that shifted the frame.
- TUI: a code block under a numbered list item keeps its indentation, and a list split by code blocks is numbered correctly.
- Enter on a command in the TUI `/` list runs it at once when it needs no argument; `/mode` still goes into the prompt.

### Security

- `check_code` runs the compiler only in AGENT mode (set by the executor, not the model's arguments), and a checked page cannot reach this machine or a private network.

## [0.0.2.4] - 2026-11-30

### Added

- Session undo: `/undo` (TUI; Undo in the IDE) takes back the last turn that changed files; `/rewind` (Timeline in the IDE) returns files, conversation or both to before a chosen turn.
- Memory across sessions: `.refio/memory.md` and `~/.refio/memory.md` go into every prompt, kept by the new `project_memory` tool and shown with `/memory`.
- Hooks can block: exit code 2 or `{"decision": "block"}` stops a tool, a user message or the end of a turn (new `before_turn_end` event), and `notify` now reaches the user.
- Skills: `<name>/SKILL.md` folders in `.refio/skills`, `.claude/skills`, `.agents/skills` and `~/.refio/skills`, read with the `skill` tool and inserted with `/<skill-name>`.
- Sessions: `--resume <taskId>` for any task of the project, `--continue` for the last session, `--fork <taskId>` (and `/fork`) to copy a conversation, `--new` for a new TUI session.
- ACP: `session/load` replays an earlier task, prompts may carry images, and `run_terminal_command` runs in the IDE's terminal when the IDE offers one.
- Images in the conversation: `@image:<path>` and pasting from the clipboard (IDE; TUI with Ctrl+V, Alt+V or `/paste-image`), saved to `.refio/images/`; a model without vision gets the path.
- `batch` tool: up to 10 tool calls in one step, `${N}` refers to step N's result; `tools.batch_enabled` switches it off.
- Several attempts per task: `attempts.count`, `--attempts N` or `/attempts`, each in its own git worktree or one after another, and the best result is applied.
- Long tasks keep a ledger of tried and ruled-out approaches in `.refio/progress.md`, a failure repeated for `long_task.repeat_warning_rounds` rounds asks for a new approach, and the goal judge is stricter.
- Standalone CLI: `./gradlew :cli:refioArchive` builds an archive with its own Java runtime, `tools/install/install.sh` / `install.ps1` install it, and `refio --version` prints the version.

### Changed

- Rewinding a conversation removes the messages, steps, snapshots and API logs from the chosen turn on, instead of the whole task's.

### Fixed

- A long-task check failure is named by its `FAIL:` or exception line instead of the last output line, so the repeat warning tells different failures apart.
- Project instructions (`AGENTS.md`, `.refio/agent.md`, rules) get their own context budget and are no longer left out of the first prompt of a session.

## [0.0.2.3] - 2026-11-27

### Added

- `refio --acp` runs Refio as an Agent Client Protocol agent in JetBrains AI Assistant and Zed; **Tools > Register Refio in AI Assistant** adds it to `~/.jetbrains/acp.json`.
- New models from models.dev: GPT-6.2 Astra and Sol, GPT-6.1 Terra, Claude Fable 5.2 and 5.1, Claude Haiku 5.5, Gemini 4 Neon, Hydrogen, Carbon and Argon, Gemini 3.8/3.7/3.6 Flash, 3.5 Flash Lite, GLM-4.6V Flash.
- 33 new e2e scenarios (wave 6) for security and operations work: reconnaissance, vulnerability triage, red-team exploitation, hardening, decompilation, debugging and benchmark-style tasks.
- 24 new e2e scenarios (wave 7) in the Terminal-Bench style: log and config forensics, PKI drills, git history sanitisation, defensive triage and server-side security fixes.
- More e2e scenarios (382 in total), including checks of how the agent plans longer tasks, and better scenario selection and reporting in the e2e harness.

### Fixed

- A provider refusal (finish reason `refusal`) ends the turn with stop reason `MODEL_REFUSED` instead of being retried as an empty reply; over ACP the IDE gets `refusal`.
- Fixed e2e scenarios that failed correct solutions.
- A tool name with spaces around it is trimmed instead of being rejected as an unknown tool.
- In `run.json` a tool call that parsed but then failed is now `ok: false` with the error text.
- The CLI no longer picks up the plugin's logging setup, which wrote to stdout; it logs to its file only.
- When Refio stops a model looping on checks after an edit, it runs the project's check first and reports success only when it passes or there is none.
- On Windows, files the agent writes through the terminal (`>`, `Out-File`, `Set-Content`) are UTF-8 instead of UTF-16.
- Claude Fable 5, Gemini 3.5 Flash, Gemini 3.1 Pro Preview, Gemini 3.1 Flash Lite and Gemini 3 Flash Preview now show up in the model picker.
- `--config tools.permissions=<json>` now overrides stored permissions for the run, and a malformed value stops the run.
- On Windows, double quotes in terminal commands reach PowerShell intact.
- The post-turn check uses the same shell as the agent's terminal and kills the processes it started instead of hanging on a leftover background process.
- With more than ten pinned memory notes, the earliest task step's note is pushed out first instead of a random one.
- The context preview in the TUI and IDE panels no longer calls MCP tools on each refresh; it shows what the last turn fetched.

## [0.0.2.2] - 2026-11-09

### Added

- `agent.prompt_layout` (`trailing` by default, `system`): `trailing` moves per-iteration work state into a final `<system-reminder>` message so a local prompt cache re-reads only the tail; subagents use `system`.
- Long tasks: one message runs in rounds of AGENT turns until a command exits 0 (`/until <cmd>`, `--until "<cmd>"`) or the judge finds a goal met (`/goal <condition>` plus `/long on`, `--goal "<condition>"`).
- Limits `long_task.max_rounds` (12), `long_task.max_minutes` (240), `long_task.max_no_progress_rounds` (3), `long_task.check_timeout_seconds` (600); `/long rounds N`, `/long hours H`, `/long off`, `/until off`.
- `--resume <taskId>` continues a stopped long task; `.refio/progress.md` (`long_task.progress_file`) shows rounds, plan and next step, and `run.json` lists each round under `longTask`.
- Handoff note: a turn stopped by its time or iteration limit or a guardrail stores what is done, left and next, and the next turn starts from it (`agent.handoff_note`, `agent.handoff_note_timeout_seconds`).
- `general.judge_backend` (`llm` by default, `decision`, `hybrid`) lets `default_model.decision` act as completion judge, tuned by `general.judge_decision_threshold` and `general.judge_hybrid_band_low` / `_high`.
- Ollama models with the `decision` capability get their own slot in Settings -> Models (IDE) and the Models tab (CLI).
- `--multi-agent` YAML run limits: `on_failure` (`skip` by default, `stop`, `continue`), `max_minutes`, `max_cost`, `max_parallel`, and per agent `profile`, `max_iterations`, `max_minutes`.
- A dependent agent gets each dependency's status, changed files and report; `run.json` carries each agent's status, files and conversation, and subagent details under `agents`.
- The model sees its turn budget (iterations and minutes used and left), with warnings as the nearer limit approaches.
- `logs.retention_days` (7, `0` keeps everything) deletes old API logs, agent events and rolled CLI logs at start and every 12 hours; Debug-panel token and cost stats cover that period only.
- `llm.retry_max_seconds` (300, `0` disables) retries the agent's model call after transient failures (connection refused, 5xx, 429) with growing pauses; Stop interrupts the wait.
- Tasks left by a process that stopped mid-work are repaired at start: the task becomes INCOMPLETE (a long task INTERRUPTED, resumable) and running steps CANCELED.
- Notes written by the memory tool are pinned: kept in a separate pool, not aged out, and displaced only by newer notes of the model.
- New e2e scenarios `long-12-stubs` and `multi-agent-handoff`.

### Changed

- Rebuilt terminal UI with a width-adaptive layout (sidebar, chat and STEPS/CONTEXT column from 180 columns, down to one pane at 80); F2-F8 open the panels, F9 the settings.
- TUI approvals show the diff in the chat: `y` once, `a` allow this tool in this folder for the session, `d` full diff, `n` say what to change; Ctrl+P / Ctrl+B select messages and tool calls.
- TUI commands `/continue`, `/summarize`, `/context`, `/plan`, `/model`, `/new`, `/effort`, `/help`; a truncated answer offers continue, split, raise limit or switch model; `NO_COLOR=1`, `REFIO_ASCII=1`.
- The Context panel splits window fill into conversation, project analysis and overhead, and warns while the window is only the provider's default.
- Each agent run builds its prompt from its own steps; the parent sees subagent work only through the `invoke_subagent` result (migration adds `subtasks.agent_instance_id`).
- `invoke_subagent` answers in a fixed shape (outcome, changed files, open questions, report); a subagent stopped on a limit still hands over its work.
- Subagents from one reply run in parallel only when useful: in AGENT mode one with a write tool waits, and on Ollama they run sequentially unless `providers.ollama_max_concurrent` is above 1.
- Harness steering messages (nudges, verification feedback, rejections, handoff note) reach the model as user messages prefixed `[harness]` instead of system rows that providers dropped.
- The tool-error guardrail counts replies in which no call worked, not single calls; a call denied by policy or the user is not a tool error.
- The main agent's plan (`tasks`) is stored with the task and survives the process.
- PLAN and AGENT system prompts require every reply to make a useful tool call or deliver the complete final result.

### Fixed

- Conversation summaries are rolling and keep the opening request and every user message verbatim, never separating a tool call from its result; the summary output budget was raised.
- Tokens and cost of a subagent or a `delegate_to_strong_model` call were counted twice in the task totals.
- A tool result shown whole no longer carries a hint to fetch the rest.
- The long-task end check and the build check kill the whole process tree on timeout or cancel and keep only the end of the output in memory.
- `grep_search` no longer loses declarations when usages exceed the limit; both get separate pools capped at `max_results`.
- An MCP server that forgot its session (HTTP 404 with `Mcp-Session-Id`) is re-initialized once and the request repeated.
- The MCP connection test in settings reads event-stream framed answers and, for SSE servers, the answer arriving over the stream.
- A legacy SSE MCP server connects in about half a second instead of two.
- GLM models on Z.AI kept reasoning with thinking off; Z.AI now always receives `thinking.type` (`disabled` or `enabled`).
- A response cut off by the output cap before any tool call is reported as truncated and fails the turn instead of ending it as finished.
- `run_code` no longer hangs when a script leaves a child process running; a timeout kills the process tree and returns partial output.
- An empty tool result is kept in history, so providers no longer reject the unanswered tool call.
- "invalid tool call arguments" from llama-server is recognised as a broken native tool template, so the turn falls back to the text format.

## [0.0.2.1] - 2026-10-11

### Added

- The run document records what the turn loop did: iterations against the cap, a named stop reason, guardrail counts, context budget use, files written and native tool channel fallback.
- `general.execution_isolation` (`auto` by default, `required`, `off`) controls running model-authored code, also for the terminal tool and MCP child processes; no sandbox backend ships, so `auto` behaves as before.
- `agent.max_format_nudges` (default 2) sets how many format reminders a turn spends on a model answering in the wrong shape.
- Native tool support is asked from Ollama once per model and cached, so locally built models outside the registry get function calling under `auto`.
- The Debug screen shows the model the session last actually used.
- Scenario harness: per-scenario config overrides (command line still wins), assertions that a text does NOT appear or a file was NOT created; iterations come from the run document.
- The MCP client follows the transport spec: `text/event-stream` responses, the SSE `endpoint` event and `Mcp-Session-Id`; spec-compliant servers now connect, Refio-dialect servers as before.
- `metrics.verification` in the run document adds `exitCode`, `timedOut`, `baseline`, `attributionUncertain` and `notRunReason`.
- The scenario harness writes a `manifest.jsonl` per batch (commit, scenario hashes, model and digest, context window, hardware, masked config), linked from results via `batch`.
- `assert.preserved_except` checks that a file or JSON document is unchanged outside allowed regions or paths; used by `large-file-edit` and `add-build-script`.
- Deliberately wrong solutions under `test_data/e2e/negative/<id>/` must each be rejected by the validator.
- Six new multi-file e2e scenarios aimed at local models; two scenarios keep MCP calls covered in the Refio dialect.
- `modelRanBuildCmd` in harness results counts terminal commands where the model itself ran the build command, apart from `self_verified`.
- New models: GPT-6 (Astra, Sol, Luna) and GPT-6.1 Sol, Claude Opus 5.5, Opus 5 and Sonnet 5.5, and Opus 5.5 plus Gemini 3.8 Flash on OpenRouter.
- Z.AI models `glm-5.3`, `glm-5.3-flash`, `glm-5.3-flashx` and `glm-4.6v-flashx`, each with its own context window, output cap and prices.
- The benchmark sweep pins Refio's reasoning level with `--thinking-level low|medium|high` (a run-scope `general.reasoning_effort` override).
- The benchmark viewer has an Overview page: pass rate, scores, cost and time per model, per task and as a model-by-task matrix.
- The leaderboard has a Refio Score: one 0-1 figure per model blending human and judge scores, scaled by stability across attempts.
- A header switch shows the Refio Score as is or relative to the best result per task, with the leader at 100%.
- A second header switch limits every page to locally run models.
- The benchmark viewer is available in English and Polish.
- The leaderboard opens on the three quality scores, with other columns behind a view switch; view, language and switches are remembered in the browser.
- `npm run judge` takes `--concurrency <n>` and `--re-judge-since <ISO date>` to resume an interrupted re-judge.

### Changed

- The CLI log rolls (50 MB per file, 7 days, 500 MB total) and appends on start.
- The reminder budget for a malformed answer doubles while the turn has produced nothing.
- A turn abandoned because the model kept repeating itself is reported as incomplete, not successful.
- The agent execution view subscribes once to a stream that replays stored history and continues live.
- A verification command failing before and after the turn is reported as failed with `attributionUncertain` and starts no repair round; one that cannot start is skipped with a reason.
- A repetition abort on a read-only tool now tells the model to change the query or act.
- When the approval gate refuses deleting a project file, the refusal suggests rewriting it with `advance_code_editing`.
- The `multi-file-notes-api-hidden-tests` scenario describes its tests as visible, protected acceptance tests (id kept).
- Claude models from Opus 4.7 on and the Claude 5 family are sent a reasoning effort instead of a thinking token budget (also Bedrock-prefixed ids).
- Models that reason by default (Opus 5.5, Opus 5, Sonnet 5.5, Gemini 3.8 Flash, Kimi K3) run at lowest effort when reasoning is OFF on Anthropic and OpenRouter.
- Reasoning models reached through OpenRouter accept the thinking toggle.
- An Anthropic cache write is billed at 1.25x the input rate.
- Benchmark criteria are scored on one 0-6 scale; existing scores were rescaled and the pass threshold moved from 70% to 50%.
- Every benchmark task carries `judgeInstructions` for the LLM judge, editable in the task editor and hidden from the tested model; the judge gives a reason per score.
- The benchmark result editor shows scores and notes first, then the artifact and judges' scores, with run details folded; scores read as number and meaning.
- A benchmark model records its weights (quantization, dense or MoE, context, capabilities, license, size, digest), shown under its name on the leaderboard.
- Each benchmark attempt on a local model records what Ollama served: digest, server version, sampling defaults, memory, GPU share and loaded context.
- A benchmark model also records release date, knowledge cutoff and list prices per million input and output tokens.
- Editing a benchmark result no longer runs the artifact on open; it starts after "Run artifact" is pressed.

### Fixed

- The benchmark harness can measure an external coding agent: Windows deliverable paths are parsed correctly and the run deadline takes down the whole process tree.
- A timed-out external agent is asked to stop before being killed, keeping its output, and host-session settings no longer leak into a sweep launched from another agent.
- Agent events no longer appear twice in the execution view.
- A tool-template error from Ollama is no longer retried, so the text-channel fallback is immediate.
- Context accounting reported by a run is reset per turn.
- The SSE stream of an MCP server is read as it arrives instead of waiting for the whole body.
- More wordings of Ollama tool-template errors are recognised (e.g. `parse ... call ... malformed ... parameter`) instead of being retried as an ordinary 500.
- A streamed call's cost uses the provider-reported charge when there is one, not the local price table.
- Agent turn prompts keep the cacheable system prefix boundary, so instructions and tool schemas are no longer billed at the full input rate every iteration.
- Gemini through OpenRouter no longer fails on turns that used a tool; the last message is handed over as a user turn.
- The deterministic judge samples the whole canvas, so a correctly drawn artifact is no longer read as blank.
- A hidden benchmark task no longer reappears in results after being regenerated from a changed catalog case (`hidden` flag).
- The judge's evidence directory has a neutral name, so the judge can no longer see which model it scores.
- Back-to-back identical console lines are kept once in the judge's evidence.
- Saving `results.json` on Windows retries briefly while the file is locked by the dev server or a browser.

## [0.0.2.0] - 2026-09-07

### Added

- Closing a project window releases everything Refio held for it (HTTP clients, caches, background scopes, MCP child processes).
- Stop now aborts the LLM call in flight, including a non-streamed one.
- `EmbeddingProvider` is `AutoCloseable` so its HTTP engine can be released.
- `view_diff` refuses a file larger than `FileLimits.maxFileSize`.

### Changed

- Cancelling a turn is reported as a stop, not a failure, so Stop no longer shows an error toast or marks a cancelled tool's subtask FAILED.
- The completion verifier can no longer fail a finished turn; a fenced answer is unwrapped through `JsonExtractor`.
- The project analysis cache is no longer invalidated by the agent's own edits.
- The turn's history-size label is counted in SQL (`countByTaskId`) instead of loading the whole conversation each iteration.
- The Marketplace description and known limitations, `README.md` and `docs/ROADMAP.md` were rewritten to match the product.

### Fixed

- HTTP engines are no longer leaked on every model-list refresh, RAG query and docs search.
- A router replaced at startup is closed instead of left alive with its clients and scopes.
- API logging no longer opens a SQLite transaction per line to check that `api_logs` exists.
- `DualLogger.trace` and `debug` no longer build and redact messages nobody receives.
- `SecureLogger.redactAndTruncate` no longer redacts the whole payload for a short preview.
- `FileLockManager` could hand two callers a lock on the same file after an eviction.
- A cancelled or failed turn no longer leaves subagent stream collectors that re-rendered old subagent bubbles in the next turn.

## [0.0.1.16] - 2026-08-19

### Added

- Per-provider concurrent-request ceiling `providers.max_concurrent` (default 4) keeps parallel subagents under cloud rate limits; Ollama keeps its own per-endpoint gate.
- `read_file` tool bubbles gained an expandable "Read content" panel with the full text as it entered the conversation (not persisted).
- A vertical navigation rail replaces the horizontal tab strip: one icon per screen, `Alt+1..8` kept, an accent dot on a background screen with new content.
- A "Now running" bar above the transcript shows the current step, tool, elapsed time and Stop; the spinner stops while waiting for permission or the user.
- Plan summary header above the step list: steps passed or failed and where the time went, as a verdict line plus progress bar.
- Embeddings from any OpenAI-compatible server: `models.embedding_model: openai_compatible/<model>` with `providers.embeddings.embeddings_base_url` (+ optional `embeddings_api_key`).
- `providers.generic_openai.generic_openai_context_size` (default 32768) declares the context window of an OpenAI-compatible server that does not report one.
- `providers.generic_openai.generic_openai_raw_request` sends the chat request without our sampling parameters (`temperature`, `max_tokens`, `request_id`), for servers that pin them.
- Settings -> Providers (and the TUI settings) gained a Context Size dropdown per local provider, the raw-request toggle and a Model field for the OpenAI-compatible provider.
- Responsive layout: in a narrow dock the rail shrinks, the status bar collapses and composer buttons go icon-only, removing the horizontal scrollbar.
- After two consecutive `manage_subagent` create/update calls with no `invoke_subagent`, the turn gets a one-time note naming the agents already defined.
- Per-turn budgets `agent.max_turn_tokens` (default 1200000) and `agent.max_turn_minutes` (default 45) stop a turn that keeps spending without converging; 0 disables either.
- Every tool call runs under a timeout (2 min in PLAN, 5 min in AGENT, 3 min for network tools) enforced with a real thread interrupt.
- Agent file changes can be rolled back from per-edit snapshots (`planRestore` previews, `restoreSnapshot` performs); file creation cannot be undone and a restore is not atomic across files.
- `rename_symbol` refuses a rename spanning more than 20 files unless `confirm_wide_rename` is set.
- The approval prompt shows the command about to run (up to 300 characters).

### Changed

- Tool calls in the transcript are compact single rows instead of cards, expanding on click into an IDE diff or the raw output.
- The execution screen shows one compact row per step instead of cards; a selected failed step explains itself in a lower pane.
- Session history is a flat two-line list (about a dozen sessions per screen); row actions moved to the toolbar and context menu, filters to one popup button.
- The status bar shows only engine state, context fill, requests, tokens and cost, with details in a tooltip.
- Settings panels were rebuilt on the Kotlin UI DSL (values still save on change); the category column is an icon-only strip with tooltips.
- Every settings page shrinks to fit a docked tool window; table columns have small minimums and show the full value on hover.
- `ModelWindow` uses the window from the provider's model listing before the global fallback; `general.max_context_size`, when set, acts as a ceiling.
- `ChatService` no longer caps the window by `general.max_context_size` a second time, which shrank a declared provider window back to the default.
- The session list is stacked while docked and single-line when wide, with the title length following the row width.
- The status bar shows context fill in tokens next to the percentage (`47K/128K  38%`).
- The settings titled border uses a tighter horizontal inset (`LCATheme.createSettingsBorder`).
- GPT-5.1 and GPT-5.2 Codex variants were removed from the OpenAI direct-API whitelist; they stay available via OpenRouter, and Codex 5.3+ still works directly.
- The streaming assistant bubble shows a live char counter (`Generating... · N chars`).
- Next-speaker-judge re-entry is capped at one nudge once a text deliverable of 100+ chars exists, removing duplicate regeneration on text-only turns.
- Subagents always have `think`, `tasks` and `memory`, even under a `tools:` whitelist that omits them; egress tools and the shell still need an explicit entry.
- A read-only subagent or top-level AGENT turn that produced a substantial prose report is accepted as done instead of being re-entered or finalized INCOMPLETE.
- The completion judge reads the whole reply (head+tail above 4096 chars) instead of the first 2000 chars.
- `manage_subagent(action="create")` is idempotent: the same definition is a no-op, a different one applies an update; builtin names stay protected.
- `manage_subagent`, `memory` and `tasks` name their valid actions when `action` is missing.
- Directory listings (`read_directory`, `file_search`) are grouped per directory with counts instead of summarized by the weak model; the full listing stays available via `memory(action="get_subtask_output")`.
- The chat transcript is single-column at every width; the wide-panel side timeline was removed.
- The turn iteration cap moved from 100 to 200 and its warning from 80 to 50.
- A project's `.refio/config.yaml` now takes effect for the nine keys with a YAML accessor (e.g. `general.no_egress_enabled`), which seeded database rows used to outrank.
- `tools.permissions` in `config.yaml` is read back, so "Reload from YAML" no longer ignores per-tool permissions.
- An MCP server in CONTEXT mode no longer calls every tool it exposes on every turn, bypassing permissions; `contextToolName` is now honored.
- The next-speaker judge no longer treats a short reply as proof that the user speaks next.
- The intent-announcement heuristic ("I will now do X") was removed from the completion judge.

### Fixed
- Opening or refreshing the Context panel no longer compacts the conversation (it spent a weak-model call and wrote a summary row).
- A failed compaction no longer drops the project context from the prompt; the turn continues on the uncompacted history.
- A failed multi-agent run now records why in the run.json error list.
- `run_terminal_command` reports the exit code of a failed command instead of its raw output (which could reach the agent as a bare `Error: 0`).
- A locally served model is no longer rejected client-side as "context too large" regardless of the configured window; `TokenEstimator` now uses `ModelWindow.resolve`.
- `general.no_egress_enabled` no longer blocks a self-hosted embedding endpoint, so fully local RAG works; tools reaching the public internet keep the strict gate.
- A turn that wrote its file and then repeated its sign-off is no longer reported as failed by the text-repetition guard.
- A finished turn is no longer reported as failed when the model returns an empty envelope after judge re-entry; the held answer is persisted once.
- The "now running" bar no longer stays up after the agent stops.
- Settings category icons no longer jump sideways on hover.
- A settings page in a narrow dock no longer loses its right-hand side; it follows the viewport width down to 320 px, then scrolls horizontally.
- Settings tables no longer clip trailing columns at dock width (Tools Plan/Agent selectors, API-log status).
- The Docs settings actions no longer overflow a docked window; the destructive action moved to its own row.
- The `[SLOW_TOOL]` warning no longer fires on `invoke_subagent` / `delegate_to_strong_model`.
- After `advance_code_editing` finished, the "Generated content" panel showed the `edit_description` parameters instead of the code.
- The ACE "Show content" collapsible did not paint until the window was resized.
- The `edit_description` parameter is no longer shown under a "Generated content" label; a params block is titled by its key.
- `delegate_to_strong_model` with `allow_tools=true` no longer aborts with a false "Subagent recursion detected for 'strong-model'".
- Read-only subagents re-reading a file are no longer killed by the identical-output loop guard; read-only tools now use a threshold of 4.
- The tool-error-rate guard aborts a turn only when the most recent tool call also failed.
- A turn that keeps calling profile-blocked tools is aborted (INCOMPLETE) after two consecutive blocked calls instead of looping until cancelled.
- A streamed assistant report no longer vanishes on Stop or the iteration limit; the last substantial prose is persisted.
- The context-overflow guard no longer warns `[CTX] overflow` on prompts the provider accepted; it now uses `ModelWindow.resolve`.
- Provider ids are lowercased when parsing `provider/model`, so "Openrouter/..." and "openrouter/..." no longer split metrics, api-log filters and logs.
- The Agents Graph no longer shows finished sessions and subagents as `[RUNNING]` forever, including subagents that threw or were killed by a guardrail.
- Parallel subagents no longer crash on a UNIQUE-constraint violation (`subtasks.task_id, order_index`).
- A subagent now sees only its own plan in `<agent_plans>`, not every other agent's.
- After judge re-entry, an empty model reply ends the turn at once with the held answer instead of burning two iterations on format nudges.
- Subtask kinds now cover every registered tool instead of the generic `PLAN_STEP`, so the subtask list is readable and working memory keeps them after a restart.
- `advance_code_editing` no longer silently truncates a file at the first nested code fence while reporting success.
- A mid-stream OpenRouter error is no longer swallowed with the truncated answer returned as a success; it now reaches the retry path.
- `multi_edit` replaced the first occurrence of a non-unique string instead of refusing like `code_editing`.
- BLOCK command rules could be bypassed with a prefix (`env rm -rf X`), downgrading a hard prohibition to an ordinary prompt.
- Session trust rules now end with the session.
- `general.no_egress_enabled` could be defeated by a hostname such as `http://10.attacker.example.com:11434` and blocked legitimate LAN names; one shared classifier now serves every egress gate.
- A tool set to OFF was not enforced on the streaming path, which `advance_code_editing` and `multi_line_editor` take in the plugin and TUI.
- A failed MCP connection leaked its process or HTTP clients for the application's lifetime and showed DISCONNECTED instead of ERROR.
- `MCPManager.shutdown()` did nothing in the CLI.
- Recreating a project's router dropped all its MCP tools while still reporting a non-zero tool count.
- Two concurrent `connectServer` calls for the same server could start two processes and orphan one.
- Concurrent `send()` on the MCP stdio transport corrupted JSON-RPC framing, leaving both callers waiting out a 30 s timeout.
- `advance_code_editing` and `multi_line_editor` no longer rewrite CRLF line endings to LF.
- A large edit could crash the process (endangering the IDE) with an out-of-memory error after the file was written, while building the change summary.
- A failure to connect to the LLM is now retried, including a connect timeout against a still-loading model.
- The embeddings circuit breaker counted every HTTP failure twice, opening after three errors instead of the configured five.
- A RAG reindex could leave a file permanently with a fresh checksum and no chunks; the file-analysis and documentation indexers had the same flaw.
- RAG search no longer materializes every chunk above the score threshold, only the top K.
- A repeated-text abort no longer discards the deliverable in PLAN and in subagents.
- `working_memory.max_facts` had no effect (always 20), and per-task entries were released only when the IDE closed.
- A queued approval dialog could expire before it was shown.
- Disconnecting an MCP server left pending requests hanging for 30 s with a misleading "request timed out", and cancelling a turn left the request registered.
- Self-daemonizing background processes no longer survive application shutdown; the process manager tracks descendants.
- Session cost totals showed $0.00 for cheap models (truncated to whole cents instead of rounded).
- The build verifier could hand the model a truncated build-error list.
- Incremental tool-call streaming from Ollama dropped every call but the last.
- Token estimates, including the system prompt, ran about 9% low for unrecognized dense local models; cloud tokenizers are now named explicitly and everything else is assumed dense.
- The chars-per-token calibrator no longer learns from possibly truncated requests, which inflated its ratio and blinded the overflow guard.
- An approval-policy denial no longer ends the whole turn; it returns to the model as a failed tool result, while a human rejection still ends the turn.

### Removed

- The per-turn token ceiling `agent.max_turn_tokens`; `agent.max_turn_minutes` stays with its default lowered from 45 to 30 minutes. A leftover `config.yaml` entry is ignored.
- `agent.max_iterations`, which was never read (the real cap is 200 per mode), so `--config agent.max_iterations=80` did nothing; a leftover entry is ignored.
- Eleven `TurnLoopConfig` fields that no code read (e.g. `enableVerification`, `enablePromptCaching`); each setting is owned elsewhere. No behavior change.

## [0.0.1.14] - 2026-07-22

### Added

- `find_usages` tool - lists every use of a symbol (`file:line`, snippet, count, capped by `max_results`).
- `rename_symbol` tool - project-wide rename from a `file`/`line` anchor; IntelliJ PSI in the IDE, identifier-aware text in the CLI or when PSI can't resolve the symbol.
- Post-turn verification: after a write the project's build/test runs and failures go back to the model for up to `verify.max_repair_rounds`, else the turn ends `VERIFICATION_FAILED` (`verify.enabled`, `verify.command`).
- `verify.command` is autodetected when unset (Gradle, npm, Cargo), and a build that already failed before the write isn't blamed on the agent.
- Diff preview on approval: write tools attach a `ProposedChange`, and the IntelliJ approval panel has a "Show diff" button.
- Extended next-speaker-judge re-entry (up to 2 early in a turn), toggled by `general.judge_extended_reentry_enabled`.
- LLM errors with fix hints: `LLMConnectionFailed`, `LLMModelNotFound`, `LLMContextOverflow`.
- Headless CLI always writes `run.json`, even when a turn throws before the normal export (task forced `FAILED`, error included).
- `run.json` carries verification metrics (`metrics.verification`) and a `VERIFICATION_FAILED` marker.
- E2e gates: `e2e-gate.sh` (pass-rate table over N runs), `validate-scenarios.sh` / `validate-analysis-scenarios.sh` (no LLM), `tui-smoke.py` (CLI in a pty).
- E2e suite extended with 27 scenarios and their prompts, fixture trees and golden outputs.
- TUI Settings Tools tab (per-tool ON/ASK/OFF) with reset-all, export and reload-config actions.
- Cached-token cost accounting: fresh, cache-read and cache-write input tokens are billed at their own rates (cache-read prices for OpenAI, Anthropic, Gemini).
- `cached_tokens` session counter, shown with a `💾` indicator in the TUI status line and the IntelliJ StatusBar.
- `general.reasoning_effort` (OFF/LOW/MEDIUM/HIGH) replaces `general.thinking_enabled`, mapped to each provider's native setting; selectors in TUI and plugin settings.
- Subagent steps no longer leak into the parent thread or inflate its token budget (each subagent turn gets its own agent-instance id).
- Multi-agent debug export (`SessionDebugExporter.exportMultiAgent`) with per-agent snapshots, aggregate status and token totals.
- Two orchestration e2e scenarios (`subagent-locate-and-fix`, `subagent-two-file-fix`) checking the parent stays on task after delegation.
- `TransientErrorClassifier` marks bare HTTP 500, Cloudflare 520 and Anthropic 529 as retryable for `LLMRetryHandler` and `advance_code_editing` (2 retries, only before output streamed).
- `advance_code_editing` writes and flags a near-complete file (2 KB+) when the generation is cut off before its closing fence.
- Nudge toward a targeted edit after one path is regenerated whole 3 times in a turn (`advance_code_editing` / `create_new_file`).
- The plugin Debug panel shows the native-vs-JSON tool-routing decision (`ProjectContextResponse.nativeToolsDecision`).
- Stop records `TaskStatus.CANCELED` instead of `FAILED`.

### Changed

- Default models `qwen2.5:7b` -> `qwen3.5:9b` (chat/plan/agent/weak).
- A turn that ends with empty content after a write already landed finalizes as `SUCCESS` instead of `FAILED`.
- The turn decision LLM call goes through `LLMRetryHandler`, so a zero-byte stream abort on the first call is retried.
- LLM error mapping follows the cause chain, recognizes Ollama context-overflow messages, maps 404 to model-not-found and names the endpoint.
- OpenAI-compatible SSE parses each chunk once into typed JSON (Ollama, OpenRouter, others).
- `find_usages` is preferred over `grep_search` for rename impact, and `rename_symbol` over grep plus per-file edits.
- Hooks run on the IO dispatcher, so a blocking hook no longer stalls the turn.
- Agent-event queries load only the newest events (cap 5000); API-log fetch takes a limit (default 500).
- RAG and doc/file indexing are cheaper on large indexes (faster missing-embedding lookup, keyset pagination, batched inserts).
- `.aiignore` matcher cached per project root, invalidated by mtime.
- IntelliJ minimum IDE raised to 2024.2 (`sinceBuild` 242).
- IntelliJ chat rendering collects the message `StateFlow` directly with a 300 ms trailing throttle (`uiUpdateThrottleMs`), so the last streaming update isn't lost; resize debounced (300 ms).
- ChatView collectors moved to `Dispatchers.IO`, so a long tool stream no longer starves the UI.
- `kotlinx-coroutines-core` excluded from the plugin runtime classpath (the IDE provides it), which fixes silently stalled `StateFlow` collectors.
- A tool bubble is live from creation, and `MessageDispatcher.reconcileMessages` treats an `EXECUTING` tool call as live.
- Tool-call bubbles are deduplicated by `toolCallId` on reload, so earlier turns of a repeatedly invoked subagent stay visible.
- Streaming deltas that don't grow the text no longer rebuild the message list.
- Stop cancels the running turn `Job`, so the in-flight LLM HTTP call is cancelled too.
- `advance_code_editing` requests the model's full output budget; an explicit `maxTokens` is honored up to the model limit, with `limits.max_output_size` as default and fallback ceiling.
- `RepetitionDetector` threshold raised from 4 to 32 identical adjacent blocks.
- The model chosen in the dropdown is saved to APP-scope `ui.selected_model` and used by new sessions, including the CODING slot (`advance_code_editing`).
- `system-agent.md`: writing a static file finishes it - no re-reading, parsing its inline scripts or self-made grep checkers.
- CLI/TUI numeric formatting uses `Locale.US`.
- Hot-path regexes precompiled (`JsonExtractor`, `TokenEstimator`, `ToolResultCompression`, `ToolCallParser`); JSON extraction is single-pass.

### Fixed

- Chat bubbles appeared only after resizing the tool window or dragging the splitter.
- The live char counter in `advance_code_editing` didn't move during generation.
- One tool call rendered as two bubbles after a mid-turn reload.
- Stop hung on OpenAI-compatible streaming (Z.AI/GLM, LM Studio, OpenRouter, generic OpenAI) until the stream was read to the end.
- A bare upstream `HTTP 500` / `520` / `529` killed a whole session instead of being retried.
- JSON-in-text tool calls with params as siblings of `tool` (seen on gemma4:31b) no longer fail with "Missing required parameter".
- A turn that already wrote its file no longer burns extra iterations narrating "let me verify...".
- `run_terminal_command` no longer hangs on a backgrounded child (`python app.py &`); it kills the whole process tree (`orphan_reaped` in metadata).
- `ProcessManager` kills the whole descendant tree on stop, reaps children on JVM shutdown and keeps output drained.
- Code-intelligence/refactor child processes no longer deadlock; they are force-destroyed on timeout.
- Concurrent LLM completions no longer lose metric updates.
- `MultiAgentRunner` completes even when agent setup fails, so dependents don't wait forever.
- Verification still failing after all repair rounds ends the turn as a real failure, not a fake success.
- Cached context was overbilled: cache-read hits were charged at the full input rate (Anthropic was 10x over).
- Corrected OpenAI list prices used for cost estimates (`gpt-5.4-nano`, `gpt-5.4-mini`, `gpt-5.5`).
- OpenRouter matches the most specific model prefix, so `openai/gpt-5.1*` keeps its 400k context window and own pricing.

---

## [0.0.1.12] - 2026-07-02

### Added

- Headless CLI flags: `--output json` + `--output-file`, `--debug-level`, `--config`/`--config-file`, `--print-config`, `--max-cost`, `--auto-approve "<regex>"`, `--no-egress`; `-v` streams live tokens.
- Every failed tool-call extraction attempt logs its reason, so a model returning prose no longer ends the turn silently.
- Native function calling on OpenAI-compatible adapters (OpenRouter, Z.AI, Generic OpenAI, LM Studio) and Gemini.
- Native-tools fallback persists across restarts (`models.native_tools_fallbacks`), so failed probes aren't re-run.
- Per-provider tool-schema normalization, so one schema works on every provider.
- `tools.native_tools` config (`auto`|`always`|`never`) with a settings dropdown.
- Live tool-call indicator (name + args) in chat and TUI while a call streams.
- E2e regression harness (`e2e-run.sh` + Windows version) runs JSON scenarios headless; `--self-test` checks the assertion engine offline.
- Compressed tool results carry a pointer to fetch the full output via the memory tool.
- HTTP responses over 64 KB are saved to a `.refio_http_*.txt` file with a `read_file` pointer instead of filling the context.
- "Change approach" nudge after 2+ failed edits of one file or 2+ back-to-back `run_code`/`run_terminal_command` failures.
- New models: Anthropic `claude-sonnet-5`, `claude-mythos-5`; Ollama cloud `minimax-m3`, `ornith`, `glm-5.2`, `kimi-k2.7-code`, `deepseek-v4-pro`/`-flash`, `step-3.7-flash`, `nemotron-3-ultra`/`-nano-omni`, `mimo-v2.5-pro`.
- E2e stabilization gate (`cli --gate`): pass rate over N runs per scenario, baselines, trend history, `metrics.failureMarker` in `run.json`.
- Per-model/per-tool benchmark stats (`e2e-stats.sh`): model leaderboard, scenario-by-model matrix, tool-use histogram.
- App-build and CTF e2e scenarios, gated by a real `build_cmd` (or Playwright smoke test) or by a flag string.
- CI runs full Gradle `check` on every PR, plus Plugin Verifier, nightly and tag-triggered release workflows.
- "Generate missing embeddings" button in the RAG panel (shown only when embeddings are missing).

### Changed

- Legacy plan/step path removed: PLAN, AGENT and headless all run through `AgentTurnLoop` (headless now executes tools and writes files).
- Headless turns stream, so slow or cold local models (`qwen3.5:4b/9b`) are no longer killed at the socket-idle timeout.
- Stream idle-timeout ceiling raised from 300 s to 600 s.
- Small qwen3.5 models (`0.8b`/`2b`/`4b`/`9b`) use native tool-calling in `auto` mode, falling back to JSON if unsupported.
- Truncated-response detection unified into the extraction layer.
- High-frequency internal logs moved to trace for a readable "Debug Logs" view.
- Agentic search is the default and vector RAG opt-in (`rag.index_on_startup: false`); `grep_search` ranks declarations above usages.
- `invoke_subagent` refuses a call past depth 3 before spawning a child turn.
- Native tools are dropped only after two consecutive JSON-in-text slips; one slip retries on JSON for that turn only.
- RAG indexing/embedding runs on a dedicated bounded pool instead of `Dispatchers.IO`.
- `llm_call` description clarifies it is the way to run an LLM step, not OpenAI/Anthropic HTTP from `run_code`.
- Guardian re-entry budget is per stall episode: 3+ new tool calls after a re-entry restore it.
- Headless `--model X` applies to every slot (turn, editing, plan, subagents) via `ui.selected_model`; explicit `--config ui.selected_model` still wins.
- Internal split of the turn executor, project analyzer and context service, with no behavior change.
- Chat input and panels use IDE icons and scale-aware sizing instead of emoji and fixed pixels (HiDPI-correct).
- Diagnostic/settings panels reworked: sortable Debug tables, incremental and paginated logs, lazy tabs, standard IDE toolbars for Prompts/Subagents.

### Fixed

- Ollama streaming no longer discards a captured tool call when the `done:true` sentinel is missing.
- Native tool schemas count toward the context budget, so AGENT prompts don't overflow `num_ctx` on Ollama.
- API-log `source`/`taskId` reflect the actual request (PLAN vs AGENT now distinct).
- Tool batches emitted as bracket-labeled text (`[TOOL] read_file: ...`) are recovered, not dropped.
- Near-duplicate paraphrased intent sentences now trip the repetition abort.
- Stray tool-call JSON no longer leaks into chat bubbles for non-native models.
- Stalled turns on weak native-tool models retry on the JSON-in-text path.
- Mid-turn reload no longer drops unpersisted bubbles or makes the prompt/streaming bubbles blink out.
- Answers returned only in `reasoning_content` (some GLM/Z.AI/DeepSeek) no longer produce a blank reply.
- `run_terminal_command`/`run_code` decode output as UTF-8, so non-ASCII output isn't garbled.
- A plain-prose answer in JSON-envelope mode is shown and marked INCOMPLETE instead of lost as FAILED.
- `llm_call` returning empty is an error, not a silently saved empty file.
- OpenAI-compatible adapter cost comes from the pricing table instead of a hardcoded zero.
- Context panels render HTML lazily and capped, so large tool results no longer freeze the UI.
- `advance_code_editing` accepts only a fenced block; a fence-less reply goes through edit-repair, then fails loud with the file untouched.
- `multi_edit` validates all edits before writing, so a later failure doesn't leave earlier files half-written.
- A streamed call isn't retried once chunks reached the UI, so a mid-stream failure doesn't replay onto the partial output.
- Embeddings cache could be poisoned under concurrency (shared `MessageDigest`).
- A turn resumed after a tool-approval pause yields the SQLite write lock to RAG indexing, like a normal turn.
- Single non-streaming write tools (`write_file`, `multi_edit`, overwrites) are snapshotted before execution for rollback.
- Legit output starting with `Error:` is no longer counted as a tool failure.
- Execution step cards keep natural height with a status stripe; "Delete All" moved to the toolbar's right edge.
- Session History uses toggle-button filters and compact token counts (2.4M/16.4K) with the exact value in the tooltip.
- RAG file paths ellipsize in the middle (filename kept), with the full path in the tooltip.
- Assistant bubbles strip echoed tool-result markers (`[Tool result: ...]`, "File created successfully:").
- File names with `<` or `&` are HTML-escaped, no longer corrupting bubble rendering.
- Tool-bubble status comes from the result flag, not a " failed"/"error:" substring, so no false red status.
- Large tool-call parameter values shown in an expandable panel instead of a 60-char truncated label.
- RAG "Search Test" results are clickable file paths (collapsed by default) instead of a debug dump.

### Security

- Command sandbox: a line with a chaining, substitution or redirection operator (`;`, `&`, `|`, backtick, `$(...)`, `>`, `<`, newline) drops from `ALLOW` to `ASK`; `BLOCK` still wins.
- No-egress gate no longer fails open: a config read error falls back to the last good value, else fails closed.
- SSRF guard validates every resolved DNS record, blocking mixed public/private rebinding.
- `run_process_background` defaults to `OFF` in PLAN and `ASK` in AGENT (was `ON`).
- `http_request`/`fetch_webpage` re-check SSRF/network policy on every redirect hop.
- `git clean` force flag blocked in any order or grouping (`-xfd`, `-d -x -f`, `--force`).


## [0.0.1.11] - 2026-05-31

### Added

- `INCOMPLETE` task status for turns that stop without delivering (guardian gives up, no-op-write / read-spree abort), with its own TUI colour and a `◐ Incomplete` History badge.
- Read-spree consolidation nudge - after many reads with no write, a SYSTEM nudge to persist to memory or deliver (top-level AGENT).
- No-op-write streak abort - a WRITE changing nothing 3x on the same target aborts the turn as `INCOMPLETE`.
- `ConsecutiveTextRepetitionTracker` aborts on byte-identical final text repeated with no tool call.
- MCP `GLOBAL`/`TOOLS` servers register `mcp_<server>_*` tools into every registry (context7 preset switched to `TOOLS`); WARN when a server exposes none.
- `ModelWindow` single context-window resolver (replaces four that disagreed); `claude-opus-4-8` added.

### Changed

- Next-speaker judge runs in PLAN too and passes the tool-use count (not just distinct names); recovers a stashed answer on an empty native reply.
- Loop detectors exempt pure-symbol runs (ASCII diagrams, `────`/`====` rules).
- LLM stream idle-timeout clamped to 300 s, independent of the total timeout, so a dead stream fails fast.
- Ollama `num_predict` clamped so input + output fits `num_ctx` (overflow warning); a streaming watchdog makes Stop respond immediately.
- RAG: duplicate/contained chunks dropped at chunk time and in `rag_search`; line bounds clamped; inserts batched and the turn yields the WAL writer-lock.
- Context-panel auto-refresh fires only on session change (was every ~1.5 s); sections refresh on demand. Removed unused `TurnLoopConfig.loop*` fields.

### Fixed

- Output-repetition abort was defeated by the loop nudge's varying `subtask_id`; `loopSignature` now feeds the tracker raw output.
- Rejected-tool bubble flips to "✗ Failed" immediately, not after the post-turn DB reload.
- Guardian re-entry nudges render as a gentle "Agent guidance" note instead of a raw "STOP" wall.

## [0.0.1.10] - 2026-05-27

### Added

- `/goal <condition>` command sets a completion condition the judge re-enters the loop until met; TUI + IntelliJ chat, persists across restarts.
- LLM "next speaker" judge in AGENT: after a tool-call-free reply a weak-model call decides finished vs stopped, re-entering with a nudge (max 3). Toggle `general.next_speaker_judge_enabled`; fails to "pass".
- Content-chanting loop detection aborts on the same word n-gram repeated 10+ times consecutively.
- Anthropic prompt-prefix caching (stable/volatile split, 5-min TTL); cache tokens folded into reported `inputTokens`.
- Multi-agent A2A messaging: per-agent queues; `send_message` enqueues to a peer, `answer_message` replies to a specific message.
- Native function calling: per-provider test suites lock the wire format; tool-call extraction robustness fixes.
- Universal `<tool_use_enforcement>` block in the system prompts (replaces `ModelFamilyClassifier` injection); new `<task_planning>` block.
- PLAN iteration cap raised 50 -> 100 (warning at 30), matching AGENT.
- `EmbeddingCircuitBreaker` for embedding-provider failures.
- `CodeIntelligenceTool`, `GrepSearchTool`, `ReadFileTool`, `ReadDirectoryTool` - expanded actions, better formatting and token budgeting.
- `WebSearchTool`, `FetchWebpageTool`, `HttpRequestTool` - refined error handling and network-policy integration.

### Changed

- `TurnGuardrails` simplified to objectively-broken triggers only (empty envelope, native-text tool call, malformed JSON, output-hash repeat); prose-pattern detectors removed.
- Format-retry fires only on objectively broken output, not on legitimate plain-text answers in native-tools mode.
- `ModelFamilyClassifier` removed (replaced by the universal `<tool_use_enforcement>` block).

### Fixed

- `MultiAgentRunner` agent-instance-ID propagation edge cases.
- `ChatService`/`ContextService` refactors and fixes.
- `SubtaskTracker` lifecycle accuracy.

---

## [0.0.1.9] - 2026-05-05

### Added

- `DiffCompressor` elides tool-result diff bodies (recovery hint embeds `subtask_id`), saving ~8-14K tokens after a write.
- Centralized LLM stats in `LLMClient` - tokens/cost auto-incremented on `task`/`subtask` rows, not per call-site.
- Persistent native-tools fallback (`models.native_tools_fallbacks`) so the probe cost isn't paid every fresh process.
- Native function calling for OpenAI-compatible providers (OpenRouter, Z.AI, Generic OpenAI, LM Studio).
- Sub-LLM cost surfaced in tool-call bubbles (`advance_code_editing`, `multi_line_editor`, `fetch_webpage`, ...).
- `maxContextWindow` cached as a `StateFlow`, off the EDT/SQLite path.

### Changed

- AGENT task status transitions `NEW -> RUNNING -> SUCCESS/FAILED` (was stuck at `NEW`).
- Token-only session refresh skips 5 redundant `ConfigRepository` writes per turn.
- `SessionStatsCalculator` prefers the `task` row over per-message summing, fixing header/footer drift.
- `MessageDispatcher` re-attaches tokens from dropped messages to the last visible message.

### Fixed

- `OpenAIAdapter` no longer drops `prompt_tokens`/`completion_tokens` from the final usage block.
- Removed dead `SubtaskRepository.updateLlmMetrics` (kept the additive `incrementLlmMetrics`).
- Header/footer token drift after auto-name or thinking-only turns.

---

## [0.0.1.8] - 2026-04-27

### Added

- **Native function calling** - structured `tools` API instead of JSON-in-text; opt-in via `tools.native_tools: auto|always|never` (default `auto`). Covers OpenAI (Chat + Responses), Anthropic, and Gemini with per-provider schema sanitization.
- `ToolSchemaSanitizer` - provider-aware JSON Schema normalization (OpenAI strict, Anthropic keyword stripping, Gemini coercion).
- `NativeToolsFallbackTracker` - on a 400 "tools not supported", the model skips native tools for the rest of the process.
- `NativeToolsResolver` central decision logic (precedence: fallback cache -> NEVER -> ALWAYS -> `supportsFunctionCalling`).
- `ToolCallParser` XML-tag fallback recovers `<tool_name><arg>...</arg></tool_name>` pseudo-tags from weak local models.
- New models: GPT-5.5, GPT-5.4 Nano, Qwen 3.6 35B/27B, Qwen 3-next 80B, gpt-oss-safeguard 20B/120B, OpenRouter `qwen/*`.
- `claude-sonnet-4-6` added to `SupportedModels`.
- Per-iteration token/cost persisted to the task row for running totals without aggregation.

### Changed

- `AgentTurnLoop` auto-falls back to JSON-in-text on `ToolsNotSupportedException`, rebuilding the prompt.
- With native tools active, the `json_object` response-format override is suppressed.
- `TurnLLMCaller` forwards `nativeToolSchemas`; retry handler propagates `thinking`, `reasoningEffort`, `noEgressEnabled`.
- Subagent profiles filter the native `tools` array to their `<available_tools>` list.
- `ToolCallParser` `startsWith("{")` pre-guard removed (handles prose before the envelope); failed-parse log downgraded to `DEBUG`.

### Fixed

- Anthropic tool results mapped to `role: "user"` (was `"assistant"`), fixing HTTP 400 on claude-opus-4-6+.
- `temperature` no longer sent to models that deprecated it (`claude-opus-4-7`/`-4-6`, `gpt-5.5`, `gpt-5.4-nano`).
- Anthropic streaming captures the `tool_use` call `id` alongside the name.

---

## [0.0.1.7] - 2025-04-17

### Added

- New agent tools: `sleep`, `ask_user`, `web_search`, `fetch_webpage`, `run_process_background` + `monitor_process`, `code_intelligence`.
- Subagent overrides - customize built-in subagents locally without forking.
- Example `config.yaml` shipped under `core/src/main/resources/config/`.

### Changed

- Execution mode, thinking, and no-egress toggles moved to Settings -> General.
- `thinkingEnabled`/`noEgressEnabled`/`executionMode` moved from `ui:` to `general:` (old `ui:` values ignored).
- "Slash Commands" renamed "Prompts" (`/name` syntax unchanged, entries migrated).
- Terminal command rules unified into a single regex-based `ALLOW`/`BLOCK`/`ASK` ruleset.
- Models tab no longer stalls on open (discovery runs only via Refresh).
- Local provider listing timeouts tightened (Ollama/LM Studio: 3 s, was 15 s).
- Tools settings tab is responsive; YAML config is now typed (unknown keys raise errors).
- Session layer shared between plugin and CLI; Settings panels rebuilt on the typed config model.
- Built-in `system-agent` prompt refreshed.

### Removed

- "Enable No-Egress by default" checkbox removed (duplicated the General toggle).
- Multi-agent orchestration UI and strategies removed (main agent delegates via `invoke_subagent`).
- Various internal backcompat shims.

### Fixed

- UI no longer freezes while persisting session state.
- Silent fallbacks removed from OpenAI parsing, terminal-rule compilation, and `http_request`.
- Duplicate agent-turn dispatch wiring consolidated.

---

## [0.0.1.6] - 2025-04-12

### Added

- Tool approvals with `ASK` permission and session trust; clearer prompts in IntelliJ and CLI.
- Follow-up messages can be queued while the agent is still working.
- Terminal command rules (per-pattern `ALLOW` / `BLOCK` / `ASK`).
- `delegate_to_strong_model` tool + optional `STRONG` model slot for heavy tasks.
- Compact prompt mode for smaller-context models.
- Multimodal pipeline (image-aware prompts) and broader MCP support (prompts, resources, cached metadata).
- Early multi-agent runtime: parallel orchestration, graph/timeline panels, nested-run visibility.
- Onboarding guide in `docs/onboarding.md` and broader automated coverage.

### Changed

- Tool permissions fully support `ON` / `ASK` / `OFF`; terminal in AGENT defaults to confirm.
- Agent turns recover better from rejections, transient HTTP issues, and repetitive tool loops.
- `run_terminal_command`, `run_code`, `http_request` more reliable around timeouts and retries.
- Read-before-write / verify-after-write enforced more strictly in prompts and tool guidance.
- RAG, context budgeting, and working-memory decay retuned; system-agent prompt condensed.
- RECENT_WORK is budget-driven (FULL -> DETAILED -> SUMMARY) and includes failed tool calls.

### Fixed

- `http_request` egress checks, regex safety, approval/trust race conditions.
- Subagent recursion tracking, `CoreApiRouter` shutdown cleanup, file-write locking.
- Image/PDF handling in `read_file` and multimodal provider payloads.
- Chat message ordering when streaming and tool output interleave.
- Weak models silently ending a turn without the JSON envelope are nudged back to format.

---

## [0.0.1.5] - 2025-04-02

### Added

- **Standalone CLI** with full TUI (Mordant + JLine3): tabs, autocomplete, session history.
- **Multi-agent architecture**: parallel orchestration, event bus, YAML task definitions.
- New tools: `http_request` (with `save_to_file`) and `run_code` (Python, JS, Kotlin Script).
- 7 standalone context providers for CLI mode.
- File-based prompt registry (project/user/built-in) with Markdown definitions.
- Turn-state inspector: prompt snapshots, context traces, token usage.

### Changed

- Gradle split into `:core`, `:intellij-plugin`, `:cli`. Core no longer depends on IntelliJ at compile time.
- `ContextService` split into formatter/pruner; conversation compaction uses structured summaries.
- Working memory decays stale entries; tool-result persistence keeps up to 16 KB before summarizing.
- `PromptsService` / `SubagentRegistry` moved onto the shared layered registry.

### Fixed

- TUI: `Ctrl+D` crash, duplicate streaming messages, JLine dumb-terminal warnings.
- `PathSandbox` symlink resolution on macOS; MCP disabled/stale/auth-required state tracking.
- Plan bubbles show real tool calls; conversation compaction preserves structured summaries.

### Removed

- Compose Desktop GUI (replaced by TUI).

---

## [0.0.1.4] - 2025-03-22

### Added

- Project instructions via `.refio/agent.md`, `AGENTS.md`, and `.refio/rules/*.md`.
- Richer project analysis for CSS, TypeScript, HTML, C++, and dependency ecosystems.
- Typed config access via `ConfigKeys` + `getTyped()` / `setTyped()`.
- HTTP API server exposing `CoreApiRouter` over JSON and SSE.

### Changed

- Terminal command policies relaxed for normal dev workflows; destructive actions stay guarded.
- Command timeouts and output limits increased for longer builds and tests.
- Subagent execution aligned with the newer turn-loop and JSON planning flow.

### Fixed

- Nested JSON model responses unwrapped more reliably.
- Chat tool bubbles stable after streaming; subagent responses show clearer attribution.

### Removed

- Legacy multi-step subagent execution path (replaced by the current turn loop).

---

## [0.0.1.3] - 2025-03-18

### Added

- Dedicated `providers.custom_openai` support (OpenAI-compatible backends) and standalone Z.AI provider with its own Settings card.
- `security.allow_symlinks` opt-in for symlink access in `PathSandbox`.
- `PRIVACY.md` describing local storage, cloud behavior, no-egress mode, and secret handling.

### Changed

- Model discovery uses single-flight caching; token estimation no longer fetches provider model lists on the hot path.
- Tool-call bubbles preserve assistant narrative alongside tool metadata.
- RAG: configurable memory controls, semantic chunking, paginated embedding scans, result caching for `@codebase`.
- Embedding generation batched for OpenAI and Ollama.

### Fixed

- `ChatView` row-layout fix for regular chat bubbles.
- PLAN/AGENT now forward `thinking` and `noEgressEnabled` to `LLMClient.complete()`.
- `PathSandbox` rejects symlinks by default (incl. parent dirs); `advance_code_editing` enforces excluded extensions.
- Streaming placeholders no longer leak raw `{"actions":...}` JSON during an active turn.
- Provider failures normalized into typed Refio LLM errors (timeout, auth, rate-limit, upstream).
- Ollama requests gated per endpoint to reduce contention.

---

## [0.0.1.2] - 2025-03-07

### Added

- Built-in slash command `/implementation-analysis`.

### Fixed

- Longer allowed AGENT/PLAN runs; deeper read-only analysis before nudging toward writes.
- Empty structured responses (`{}`, `""`) retry instead of ending the turn prematurely.
- Local providers (Ollama/LM Studio) no longer receive forced `json_object` response format.
- Deterministic fallback when the weak model returns an empty summary.
- AGENT prompt trimmed; `thinking` is optional, JSON contract kept explicit.

---

## [0.0.1.1] - 2025-03-03

### Fixed

- Terminal warning on IntelliJ check.

---

## [0.0.1] - 2025-03-02

Initial release - a local-first AI coding assistant for IntelliJ IDEA.

Highlights:

- **Three execution modes** - CHAT (conversational), PLAN (read-only analysis), AGENT (full read/write), all backed by a Codex-style `AgentTurnLoop` with subtask tracking and safety limits.
- **10 tools** (5 read-only, 5 write) including `multi_line_editor` and `advance_code_editing`; `run_terminal_command` disabled by default.
- **18 context providers** via `@file`, `@folder`, `@current`, `@codebase`, `@grep`, `@commit`, `@docs`, `@url`, and more.
- **RAG with local embeddings** (Ollama + OpenAI), hybrid semantic+keyword search, incremental indexing.
- **6 LLM providers** - Ollama, OpenAI, Anthropic, Gemini, OpenRouter, LM Studio.
- **MCP protocol** support (stdio + HTTP/SSE) with 16 built-in server presets.
- **Subagents** with YAML frontmatter (Claude Code compatible), built-in `security-reviewer` and `code-reviewer`.
- **Security layers** - `PathSandbox`, `FileLimits`, `CommandDenylist`, per-mode tool permissions, no-egress mode, secret redaction.
- **Config hierarchy** - DB (Settings UI) > project `.refio/config.yaml` > user `~/.refio/config.yaml` > built-in defaults.
- **SQLite persistence** via Exposed ORM (sessions, chat history, snapshots, API logs, RAG index).
- Native IntelliJ Swing UI with chat view, `@` autocomplete, context panel, and 12+ settings panels.

See `docs/` for full architecture details.
