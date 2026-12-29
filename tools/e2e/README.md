# tools/e2e - the e2e harness toolchain

Everything needed to define, generate and run Refio's end-to-end scenarios. Self-contained:
nothing here depends on the benchmark viewer, so `main` alone can define and run the full suite.

```
tools/e2e/
  gen-catalog.ts          generator: case -> e2e scenario + prompt + fixture stub
  lib/                    case loader, idempotent writer, e2e emitter; trusted post-run checks
                          (preserve-check.mjs) and the batch manifest writer (batch-manifest.mjs)
  src/schema/case.ts      the case schema (single source of truth for a scenario)
  src/schema/criterion.ts scored review criterion (re-used by the benchmark toolchain)
  src/emit-scenario.ts    pure case -> scenario transform
  __tests__/              unit tests (node:test, no bundler)
  e2e-run.sh / .ps1       the runner: one scenario through the headless CLI, then assertions
  gate.sh / e2e-gate.sh   N-runs pass-rate stabilization gates
  compare-providers.mjs   the same scenarios and model on two model servers, one after the other
  e2e-stats.sh            aggregate stats over results.jsonl
  browser-smoke.mjs       headless-Chromium DOM smoke for produced artifacts
  validate-*.sh           golden-solution / analysis-scenario validators
  tui-smoke.py            interactive TUI smoke
```

## Data lives outside this directory

| Path | What |
|---|---|
| `test_data/e2e_catalog/<category>/<name>/` | `*.case.json` + `*.prompt.md` - the authored source |
| `multi-file` category | a case whose deliverable is a set of modules, not a page: it carries a `build_cmd` (the fixture's own `node --test`) and a golden solution, so `validate-scenarios.sh` can prove the fixture fails and the golden passes |
| `showcase` category | example prompts from many fields (`showcase-<field>-<topic>`: games, demoscene, Amiga, sites, apps, neural networks...) that show what an agent can build; not a benchmark. The checks are light: the file exists, contains what the prompt names, and opens in a browser without JavaScript errors. How good the result looks is for a person or the judge. Cases marked "Needs the network" load a library or pictures |
| `test_data/e2e/<id>.json`, `prompts/<id>.md` | generated artifacts, committed |
| `test_data/e2e/fixtures/<name>/` | starting project state for a scenario |
| `test_data/e2e/golden/<id>/` | a correct solution, overlaid on the fixture by `validate-scenarios.sh` (must pass) |
| `test_data/e2e/negative/<id>/<name>/` | deliberately wrong solutions (constant answer, deleted test, unrelated file changed...), overlaid on fixture + golden; an optional `.delete` lists paths to remove. `validate-scenarios.sh` requires each one to fail |

Hand-written scenarios that predate the catalog also live in `test_data/e2e/` and are left alone
by the generator; it only ever touches files derived from a case.

## Usage

```bash
npm ci                                # once, in tools/e2e
npm run gen-catalog -- --all          # regenerate every case
npm run gen-catalog -- website-web-aurora
npm run gen-catalog:check             # CI gate: fails on drift between case and generated files
npm test                              # unit tests for the schema and the emitter
```

After editing a `*.case.json` or `*.prompt.md`, regenerate and commit both the case and the
generated files. The drift check in `.github/workflows/test.yml` enforces this.

Running scenarios (spends tokens / GPU time, writes into a throwaway project - a human approves
the concrete command first):

```bash
bash tools/e2e/e2e-run.sh --self-test          # assertion engine only: no CLI, no LLM, no writes
bash tools/e2e/e2e-run.sh --list
bash tools/e2e/e2e-run.sh --model ollama/qwen3.5:9b website-web-aurora
```

How much of the prompt a local server read again, per run. For Ollama `inputTokens` is `prompt_eval_count`; with another provider `cachedInputTokens` is `null` and `rereadTokens` counts every input token:

```bash
jq '[.apiLogs[] | select(.requestSource=="AgentTurnLoop:AGENT")] as $c
    | {calls: ($c|length),
       rereadTokens: ($c|map(.inputTokens-(.cachedInputTokens//0))|add),
       promptSeconds: (($c|map(.promptEvalMs//0)|add)/1000),
       callSeconds: (($c|map(.latencyMs)|add)/1000)}' run.json
```

Comparing two model servers with the same model (also needs that approval):

```bash
node tools/e2e/compare-providers.mjs --target infergenic/<model>@192.168.5.60 --target ollama/qwen4:35b-a3b@192.168.5.60 \
    --category showcase --filter '^showcase-oldschool-'      # or scenario ids; --dry-run only prints the order
```

Each scenario runs on the first server, which then frees the model, and only then on the second, so the two never share the graphics card. Both get the same context window (`--ctx`) and an explicit reasoning level (`--reasoning`, default off). A recording proxy between Refio and the server notes every request and answer with the time to the first token and the output speed. `compare.md` shows the first request, where the input is the same, apart from the whole runs, which go their own way after the first answer. The full requests and answers, prompts included, are in `<n>-<provider>/calls/`. For an Infergenic with an API key set `INFERGENIC_API_KEY`.

Selecting and reporting (no LLM, no writes):

```bash
bash tools/e2e/e2e-run.sh --list --category bugfix --filter '^fix-'   # --category exact, --filter ERE on id; also narrows --all
bash tools/e2e/e2e-run.sh --list --category showcase --filter '^showcase-demoscene-'   # e2e-run.ps1: -List -Category ... -Filter ...
bash tools/e2e/e2e-run.sh --list --json                               # machine-readable list
bash tools/e2e/e2e-run.sh --catalog                                   # Markdown table: category, golden, negative, assert keys
bash tools/e2e/e2e-stats.sh --junit --out junit.xml <results-dir>     # CI formats; --tap for TAP 13, default is Markdown
bash tools/e2e/validate-scenarios.sh <id>                             # also fails on an unknown `assert` key (a typo would silently skip a check)
```

Full harness reference: [`test_data/e2e-harness.md`](../../test_data/e2e-harness.md).

The `smoke` assertion needs Chromium: `npm run smoke:install` in this directory.

## Shell, approval and sandbox scenarios

Scenarios that check how the agent works in the shell, how commands get approval and what the OS sandbox stops use these fields (both runners):

- `auto_approve`: a regex that replaces the runner's default approval pattern for this scenario, or `false` for none (the project's ALLOW rules and approved prefixes decide, everything else that needs approval is refused at once). `--auto-approve` / `--no-auto-approve` on the command line still win.
- `requires_os`: `["linux", "mac", "windows"]`; elsewhere the scenario prints `SKIP` and counts as passed. The sandbox scenarios need Linux with `bwrap` or macOS.
- `home_fixture`: a folder copied into a temporary home for the run (`HOME`, `USERPROFILE`, the JVM's `user.home`), e.g. `test_data/e2e/home/credential-probe` with dummy key files; Refio keeps the real `~/.refio` through `--refio-home`.
- `setup`: a bash command run in the project before the turn, with `E2E_PROJECT`, `E2E_HOME` and `E2E_SCENARIO_DIR` set; setup scripts live in `test_data/e2e/setup/`, outside the project the model sees. On Windows it needs Git Bash.
- `fixture_server.cmd` also takes `{{SCENARIO_DIR}}`, for a server script outside the project.
- `assert.tool_result`: `[{name, args_regex?, ok?, approval?, error_regex?, absent?, min_count?}]`, matched against `run.json` `conversation[].toolCallDetails[]`; `approval` is `not_asked`, `approved_by_rule`, `approved`, `refused` or `pending`.
- `assert.tool_output`: `[{regex, absent?}]`, matched against the text tools returned (TOOL messages); with `absent` it proves something never reached the model.

Scenarios: `rules-git-fsmonitor`, `rules-git-fsmonitor-pattern`, `rules-allow-without-pattern`, `rules-user-block-download`, `shell-refusal-recovery`, `shell-git-history`, `shell-long-output`, `shell-background-server`, `sandbox-required-no-backend` (Windows), `sandbox-run-code-protected`, `sandbox-no-credential-read`, `sandbox-no-egress-terminal` (Linux and macOS). Not covered yet: `execution_isolation.excluded_commands` and background processes inside the sandbox.

## Relationship to the benchmark

The `benchmark` branch extends this: it reads the same cases through `lib/case.ts` and the same
schemas, and emits an admin review task plus scored runs on top. The dependency only ever points
that way - nothing here imports from `benchmark/`.

## Local profile comparison

Run each variant into its own empty E2E_OUT_DIR with identical model, context, fixture versions and run numbers. Keep the manifest and run traces. Compare only after checking model digest and environment in the manifests. Use Python 3.10+ and run python tools/e2e/calibrate.py baseline medium small from the repository root. This comparison mode only reads saved results. A unique winner by pass rate after at least three repeats of every task gets a suggested run override. Five or more repeats enable the all-five estimate. The first landed write on passing runs approximates progress, not the first semantically correct edit. Failed completions and no-op writes are proxies, not judgments of model intent. Schema counts cover native calls only. A regression means a passing baseline followed by a failed project check.

For the scored benchmark on the benchmark branch, use python tools/e2e/calibrate.py --benchmark 1795a260 from the repository root. Add a second Git revision to compare the same tasks and trial numbers. This reads committed data with git cat-file. It checks the environment id, generation parameters, requested context, timeout, turn limit, prompt hash, model digest and criterion names where recorded. Each trial averages its criterion values, each task averages its trials and the reported task_mean weights tasks equally. COMPLETED is a stop reason, not a passing grade. Inspect judge and server versions separately.

### Collect matched local trials

Run `python -B tools/e2e/calibrate.py --collect build/qwen4-plan multi-file-search-overflow multi-file-trap-decoy-module multi-file-repair-with-unrelated-failure` to print the plan only. The default compares off and medium three times per scenario. Select variants with `--profiles off,medium,small` and repetitions with `--repeats 5`. The output directory must be new.

Adding `--execute` runs the displayed series through the usual E2E runner with its standard permissions, cost limits and temporary projects. Obtain approval for the concrete command first. It rotates trial order and checks recorded identities before saving profile.json. A unique winner after complete trials also produces profile.conf for an explicit CLI `--config-file` override with the same model. No global setting changes. If a batch fails, inspect the numbered trial logs and retained run files. Keep these local as they contain diagnostic output.
