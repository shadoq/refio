# Privacy Policy

Refio runs as an IntelliJ plugin, an interactive terminal application, a headless CLI or an ACP agent. These interfaces share local storage by default. Refio has no vendor telemetry or cloud sync.

## What Stays Local

| Data | Default location |
|---|---|
| Sessions, messages, tasks, snapshots and API logs | `~/.refio/data/database.sqlite` shared across projects |
| Semantic search index | `~/.refio/data/rag/<folder>-<hash>.sqlite` per project |
| Background job records and patches | `~/.refio/jobs/v1/<project hash>/` |
| User settings, trust decisions and memory | `~/.refio/config.yaml`, `~/.refio/trusted-projects.json` and `~/.refio/memory.md` |
| Project settings, memory, attached images and long-task progress | `.refio/` inside the project |
| CLI diagnostics and reports | `~/.refio/refio-cli.log` and the path chosen with `--output-file` |

The CLI accepts `--refio-home` to change its storage root. Check project-local files before committing them. Review logs, exported sessions and reports before sharing them.

## When Data Can Leave Your Machine

The configured model endpoint receives the prompt and included context, which may contain source code, tool results and images. Indexing can send project chunks to a separate embedding endpoint. A local provider running on another computer receives the request over the network. Web tools, MCP servers, hooks and commands can also communicate with external services. An ACP client receives session updates and can request history replay.

## No-Egress Mode

Enable `--no-egress` or `general.noEgressEnabled` to restrict Refio's provider, embedding, web tool and MCP HTTP traffic. Infergenic must use loopback. Ollama and LM Studio can also use permitted local network addresses.

Host commands, local MCP programs and scripts loaded by documentation pages can still access the network. For strict offline use, enforce outbound restrictions at the operating system or network level. See [configuration](docs/config.md) for project trust and process isolation.

## Telemetry And Tracking

- RefIo does **not** collect telemetry or usage analytics.
- RefIo does **not** track prompts, file contents, or IDE activity for vendor analytics.

## Secrets And Credentials

- API keys and provider credentials are configured locally.
- RefIo masks secrets in logs where supported by the codebase.
- Avoid placing credentials in prompts, project memory, command output or files included in context. Log masking cannot cover arbitrary content.

## MCP Connections

- MCP servers are used only when you explicitly configure or enable them.
- Each MCP connection can expose external resources or tools according to its own configuration and the server you connect to.

## How To Verify

- RefIo is open source under the MIT license.
- You can inspect the code, configuration flow, network behavior, and storage format directly in this repository.
