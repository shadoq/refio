# Refio quickstart

Choose one interface below. The examples use Ollama. With Ollama running, use `ollama pull qwen3.5:9b` and confirm the model name with `ollama list`. You can also choose another [configured provider](docs/config.md). Start Infergenic separately if you use it. On its Responses API, the TUI and IntelliJ display thinking separately from the answer.

Use **CHAT** to ask about attached context without tools, **PLAN** to explore with read-only tools and **AGENT** to let Refio change files. For a first edit, use a disposable checkout and inspect changes before keeping them.

## IntelliJ IDEA

Build from the repository root with JDK 21. The plugin targets IntelliJ builds 242 through 263.*. On Windows use `.\gradlew.bat` in place of `./gradlew`.

```sh
./gradlew :intellij-plugin:runIde
```

This starts a sandbox IDE. For an existing installation, run `./gradlew :intellij-plugin:buildPlugin` and select the ZIP under `intellij-plugin/build/distributions/` in **Settings > Plugins > Install Plugin from Disk**.

1. Open a project and **View > Tool Windows > RefIo**. Check **Settings > Providers** and choose a model.
2. Select code and press Ctrl+Alt+Shift+R to add it to the current session or Ctrl+Alt+Shift+N for a new one. On macOS use Command in place of Ctrl.
3. In CHAT ask "What assumptions does this function make?" For a failing test, use **Explain with Refio** or **Fix with Refio** and review the draft before sending it.
4. For an AGENT edit, optionally enable **Settings > General > Interface > Accept or reject agent edits one by one** first. Review the saved edits under the last answer when the turn ends. Rejecting an edit invalidates the previous check. Run the relevant tests again.
5. Turn on **Advanced View** in General settings for Context, RAG, Logs, Debug and API views.

## Interactive terminal

Install the [standalone CLI](README.md#terminal-install-the-standalone-cli-no-java-needed) or build it from source. From the checkout, run `./gradlew :cli:installDist`, then use `./refio` on macOS/Linux or `.\refio.bat` in PowerShell instead of the installed `refio` command. Rebuild after changes to `:cli` or `:core`.

```sh
refio -p . --mode PLAN --model ollama/qwen3.5:9b --no-egress
```

- Ask "Where does this application start?" Follow the steps with F2 and inspect context with F3. F1 opens help, F9 settings and Ctrl+O the model picker.
- Use `/mode agent` for edits. F4 shows changes by turn and session. `/undo` reverses the last turn that changed files. `/rewind` selects an earlier point.
- Use `/search <words>` to find earlier conversations, `/resume` to open history or `/fork` to continue in a copy. To start fresh next time use `refio -p . --new`.
- For a separate patch, start `refio -p . --jobs work --model ollama/qwen3.5:9b --no-egress` in another terminal. In the TUI enter `/bg <request>`, then `/jobs` and `/jobs diff <id>`. The worker starts from the queued Git commit, excluding uncommitted changes. Check verification results before [applying the patch](docs/overview.md#background-jobs).

## Run a scripted request

Run from the target project directory. Put the request in `request.md` and choose a fresh report filename.

```sh
refio -p . --print-config
refio -p . --headless --mode PLAN --model ollama/qwen3.5:9b --no-egress --prompt-file request.md --output json --output-file run.json
```

`--print-config` inspects settings without calling a model. The second command writes progress to stderr and results to `run.json`. Inspect the status, iterations, token use and tool calls before relying on the answer. Use `--debug-level full` for a detailed report. Treat reports and logs as project data.

- Continue with `--resume <taskId> --prompt "..."`, `--continue --prompt "..."` for the latest session, or `--fork <taskId> --prompt "..."` for a copy. Use one selector at a time.
- In AGENT, `--until "npm test"` repeats rounds until the command succeeds or a limit stops the run. `--goal "..."` uses the completion judge. Bound the work with `--max-rounds`, `--max-hours` and `--max-cost` (USD).
- Without an interactive user, calls that still require approval are refused. `--auto-approve "^git status"` restricts approvals to matching commands. Refio checks each command in a chain from its program name. Additional Git safety checks can still refuse a match.
- Review [project trust](docs/config.md#project-trust) before allowing project hooks, verification commands or MCP servers. `--trust` applies to one run and cannot override an explicit distrust decision. `--no-egress` restricts provider and web requests. [Host processes](PRIVACY.md#no-egress-mode) need separate controls.

## Use an ACP client

For JetBrains AI Assistant, install the CLI and choose **Tools > Register Refio in AI Assistant** in the Refio plugin. Select the CLI launcher. The action updates `~/.jetbrains/acp.json`. For Zed, configure the launcher with `--acp`. See [client configuration](docs/config.md).

The client starts Refio over standard input and output and supplies the project directory, messages and approvals. Do not combine `--acp` with `--headless` or `--prompt`. Sessions can be reopened and images attached. Choose the model with `--model` at launch. Slash commands sent through ACP reach the model as text.

## Optional semantic search

File and text search work without an index. For local embeddings, run `ollama pull nomic-embed-text` and set `models.defaults.embedding` to `ollama/nomic-embed-text` in `~/.refio/config.yaml`.

In IntelliJ, open **Settings > Context > RAG**. Check **Enable RAG**, then use **Tools > Reindex RAG Database** for a manual build. **Index project on startup** and **Index files while building context** are separate and off by default. In the TUI, open F10 or use `/rag-search <query>`. Check `.aiignore` if a file is missing.

## Troubleshooting

| Symptom | Check |
|---|---|
| No model appears | Confirm the provider is running and its address matches Settings. Refresh the model list. |
| A background request stays queued | Start a worker in the same project with the same Refio home. Set model and network options on the worker. |
| A build check was skipped | Inspect the trust decision and detected build command. Background verification also needs OS isolation. |
| A session is running out of context | Inspect F3 in the TUI, use `/compact` or start a new session. Check the provider's context window in [configuration](docs/config.md). |
