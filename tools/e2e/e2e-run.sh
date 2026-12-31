#!/usr/bin/env bash
#
# e2e-run.sh — behavioural regression harness for Refio's coding agents (docs/0061).
#
# Runs each scenario through the EXISTING headless CLI (no Gradle module, not part of
# `./gradlew test`) into a throwaway --project, then asserts on the produced run.json.
#
# Assertion tiers (docs/0061 review note — keep hard signals hard, soft signals soft):
#   HARD (fail the run):  needle_in_file present · build_cmd exit==0 · no_context_overflow
#   SOFT (warn only):     tool_order (subsequence) · judge   — these drift on weak/local models
#                         and would otherwise produce flaky "fix the test" pressure (Rule 9).
#
# Scenarios are JSON (not the doc's YAML): parsed by `jq` here and by native ConvertFrom-Json in
# the .ps1 sibling — one format, zero extra YAML dependency (yq/PowerShell-Yaml not assumed).
#
# CONSENT: a real run spends tokens / local GPU time and WRITES into a temp --project. Per
# CLAUDE.md's headless rule, a human approves the concrete command before it runs. `--self-test`
# is the exception — it exercises only the assertion logic against bundled sample run.json files
# and makes no LLM call.
#
# Usage:
#   e2e-run.sh --self-test
#   e2e-run.sh --list [--json]                # show selectable scenarios (id + category + mode + file), then exit
#   e2e-run.sh --catalog [--category C] [--filter ERE]   # Markdown table of the corpus (golden/negative/asserts), then exit
#   e2e-run.sh --list --category bugfix      # --category (exact) and --filter (ERE on the id) narrow --list
#   e2e-run.sh [opts] --all --filter '^sw-'   #   and any --all run alike
#   e2e-run.sh [opts] --all                   # run every scenario under test_data/e2e/
#   e2e-run.sh [opts] <id|scenario.json> ...  # run selected scenarios (by id OR by file path)
#     opts: [--cli <path>] [--max-cost <usd>] [--model <provider/model>] [--ollama-host <h>]
#           [--ollama-ctx <n>] [--config k=v]... [--auto-approve <regex>] [--no-auto-approve] [--keep]
#           (--ollama-ctx defaults to 65536 — see below; pass it explicitly to compare windows)
#
# --auto-approve <regex> overrides which headless command-tool calls are approved (default: common
#   build/test/inspect commands); --no-auto-approve restores raw "reject every ASK command" (a model
#   that tries to compile/test then fails the turn). The write/edit tools are not ASK in AGENT mode,
#   so they are unaffected either way.
#
# --ollama-host points every scenario at a different Ollama endpoint for this run (sugar for
#   --config providers.ollama.ollama_endpoint=...). Accepts a host ("box"), host:port
#   ("box:11434"), or a full URL ("http://box:11434"); bare host/port becomes http://host:11434.
# --ollama-ctx overrides the configured Ollama context size for this run (sugar for
#   --config providers.ollama.ollama_context_size=<n>). Defaults to 65536: measured against a
#   32768 window, prompts overshot it by 1-10% on the longer scenarios, Ollama truncated the head in
#   silence, and num_predict was clamped to its 512-token floor in 17 of 21 calls - so the model was
#   given ~2 KB to write a file with and had lost the start of its instructions. Every scenario
#   asserts no_context_overflow, which made that a HARD fail regardless of the model under test.
#   Comparisons between models are only meaningful when they share one window, so it is a default
#   here rather than something each invocation has to remember.
#
# Scenario selection: a positional arg is resolved as (1) an existing file path, else (2)
# test_data/e2e/<arg>.json, else (3) any scenario whose `.id` equals <arg>. `--all` runs them all.
#
# Stabilization gate (docs/0069): set E2E_OUT_DIR=<dir> to persist each run as
# <dir>/<id>__<model>__<run>.run.json and append a verdict record to <dir>/results.jsonl (fields:
# scenario, model, run, verdict, reasons[], failure_mode, status, costUsd, tokensOut). The runner is
# the only place that knows verdict+reasons+build_exit+status together (run.json has no verdict field).
# E2E_RUN_INDEX=<n> tags the run number (default 1; an N-runs driver sets it per iteration).
# With E2E_OUT_DIR unset (the default) nothing is persisted and behaviour is unchanged.
#
# Batch manifest: with E2E_OUT_DIR set, each invocation also appends one line to
# <dir>/manifest.jsonl (tools/e2e/lib/batch-manifest.mjs, needs node): git commit, a content hash of
# every scenario used, the model, what the Ollama server reports about it (digest, quantization,
# template, server version; null plus a reason when unavailable), the requested context window and
# config overrides, host hardware/OS and the CLI's --print-config output, all secrets masked. It is
# best effort and never fails a run. results.jsonl records carry the same `batch` id
# (E2E_BATCH_ID, generated when unset). run.json is not changed.
#
# Long tasks and part-way scores: a scenario with `until` runs as a long task (--until <cmd>, plus
# --max-rounds from `max_rounds`): rounds of AGENT turns until the command exits 0 in the project
# after a round. Cap its time with the scenario's own config, e.g. "long_task.max_minutes=30". An
# optional `score` {cmd, regex} runs in the project after the run, also when the run failed, and the
# first capture group of `regex` (POSIX ERE) is printed as score=... and written to results.jsonl as
# `score`, next to the long task's `rounds` - e.g. "9/12" from "SUMMARY passed 9/12". The score never
# changes the verdict. `until` cannot be combined with `multi_agent`.
#
# Shell, approval and sandbox scenarios:
#   auto_approve   "<regex>" replaces the harness default pattern for this scenario; false runs without
#                  one, so the project's ALLOW rules and approved prefixes decide and anything else that
#                  needs approval is refused at once. An explicit --auto-approve / --no-auto-approve on
#                  the command line still wins.
#   requires_os    ["linux","mac","windows"]: on any other system the scenario prints SKIP and passes
#                  (the OS sandbox exists only on Linux with bwrap and on macOS).
#   home_fixture   a folder copied into a temporary home for the run (HOME, USERPROFILE and the JVM's
#                  user.home point at it), e.g. a dummy ~/.ssh key; Refio keeps its real ~/.refio
#                  through --refio-home, so providers and their keys still work.
#   setup          a bash command run in the project before the turn, with E2E_PROJECT, E2E_HOME (the
#                  temporary home, or empty) and E2E_SCENARIO_DIR (test_data/e2e, where setup scripts
#                  live outside the project the model sees) set; a non-zero exit fails the scenario.
#   assert.tool_result [{name, args_regex?, ok?, approval?, error_regex?, absent?, min_count?}]: calls
#                  in run.json conversation[].toolCallDetails[] that match every given field (regexes
#                  are jq/Oniguruma, `approval` is not_asked|approved_by_rule|approved|refused|pending)
#                  must number at least min_count (default 1), or none with absent:true.
#   assert.tool_output [{regex, absent?}]: the text tools returned (TOOL messages of the conversation)
#                  must match regex at least once, or never with absent:true.
#
# LLM judge (SOFT tier): set JUDGE_MODEL=<provider/model> to run an external judge after each
# scenario. The judge is the headless CLI itself in CHAT mode; it gets the task text, the diff of
# the fixture project after the run, the build/test output, and the scenario's optional
# `judge_criteria` (string or array; falls back to legacy `judge.criteria`). It must answer with
# JSON {verdict: PASS|FAIL, confidence: 0-1, reasons: [...]}; an unparseable answer becomes
# verdict FAIL with reason "judge output unparseable". The verdict is appended to the run's
# results.jsonl record (E2E_OUT_DIR mechanism) as `judge:{...}` and printed as a WARN/NOTE - it
# never changes the run's HARD verdict. Sanity: JUDGE_MODEL must differ from the tested --model,
# otherwise judging is skipped with a warning.
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
CLI_DEFAULT="$REPO_ROOT/cli/build/install/cli/bin/cli"
# Scenarios live as top-level *.json here; examples/ (sample run.json + the self-test scenario) is a
# subdir and is therefore excluded from `*.json` discovery.
E2E_DIR="$REPO_ROOT/test_data/e2e"

CLI="$CLI_DEFAULT"
MAX_COST="0.50"
MODEL=""
OLLAMA_HOST=""
OLLAMA_CTX="65536"
KEEP=0
SELF_TEST=0
LIST=0
ALL=0
JSON=0
CATALOG=0
CATEGORY=""
FILTER=""
SCENARIOS=()
CONFIG_OVERRIDES=()
# Set when the operator passed --auto-approve or --no-auto-approve: that choice beats a scenario's own.
AUTO_APPROVE_FROM_CLI=0
# Headless auto-approval for verification commands. Without it, run_terminal_command (a
# PermissionLevel.ASK tool) is rejected in headless (no human, no approver) → the turn ends FAILED
# even though the edit already landed — a spurious failure for any model that tries to compile/test
# its own work. This default approves common build/test/inspect commands (the cooperative-user
# simulation a real IDE provides); it gates ONLY ASK command-tools (write/edit tools are not ASK in
# AGENT mode, so they are unaffected), the project is a throwaway temp dir, and CommandDenylist still
# guards destructive commands AFTER approval. Override with --auto-approve <regex> or disable with
# --no-auto-approve. The pattern has to match every command of a line from its program name on, so
# these are names of programs, not words to look for in the arguments.
#
# mkdir/touch/mv/cp are in the list because creating a directory or an empty file is part of writing
# code, not a separate decision a user would weigh: a model laying out `mkdir -p tests && touch
# tests/__init__.py` was being refused and losing the turn over it. Claude Code's acceptEdits mode
# auto-approves the same set for the same reason. Deletion is deliberately NOT here — `rm` stays a
# refusal, and CommandDenylist still blocks the destructive forms after approval either way.
#
# curl is allowed ONLY against loopback: a scenario that builds a web service (build-rest-api) has
# the model start it and probe its own endpoints, and its build_cmd does exactly that. Bare `curl`
# would hand every run an egress path, so the branch demands a loopback host that ends at a port,
# a path or the string's end - `127.0.0.1.evil.com` and `evil.com/?x=127.0.0.1` both stay refused.
# Approval is per command segment, so `python3 app.py && curl https://elsewhere` still loses on the
# second segment. This is a text heuristic over a command line, not a network control.
AUTO_APPROVE='(\bcurl\b(?!.*://(?!(?:127\.0\.0\.1|localhost|\[::1\])(?::\d+)?(?=[/?\s]|$)))(?=.*(?:127\.0\.0\.1|localhost|\[::1\])(?::\d+)?(?=[/?\s]|$))|\b(kotlinc?|gradlew|gradle|javac|java|python3?|pip3?|node|npm|npx|pnpm|yarn|pytest|mvn|cargo|go|make|cmake|ls|cat|pwd|echo|head|tail|sed|awk|grep|rg|find|wc|diff|test|true|cd|sh|bash|env|export|mkdir|touch|mv|cp|tr|sort|uniq|cut|sleep|which|lsof)\b)'

die() { echo "ERROR: $*" >&2; exit 2; }

require_cmd() { command -v "$1" >/dev/null 2>&1 || die "'$1' not found on PATH (needed by this harness)"; }

# --- scenario discovery & selection -----------------------------------------
# Top-level *.json under E2E_DIR are scenarios; examples/ is a subdir (samples), so it is skipped.
# As few jq processes as possible: spawning jq per file costs ~0.3 s each on Windows. xargs splits the
# file names, which together are too long for one command line there.
# Rows are "file<TAB>id<TAB>mode<TAB>category", narrowed by --category (exact) and --filter (ERE on id).
scenario_rows() {
    local f
    for f in "$E2E_DIR"/*.json; do [[ -e "$f" ]] && break; return 0; done
    printf '%s\0' "$E2E_DIR"/*.json \
        | xargs -0 jq -r '[(input_filename | split("/") | last), (.id // "?"), (.mode // "AGENT"), (.category // "-")] | @tsv' \
        | tr -d '\r' \
        | while IFS=$'\t' read -r f id mode cat; do
            [[ -z "$CATEGORY" || "$cat" == "$CATEGORY" ]] || continue
            [[ -z "$FILTER" || "$id" =~ $FILTER ]] || continue
            printf '%s\t%s\t%s\t%s\n' "$E2E_DIR/$f" "$id" "$mode" "$cat"
        done
}

discover_scenarios() {
    local f
    if [[ -n "$CATEGORY$FILTER" ]]; then
        scenario_rows | cut -f1
    else
        for f in "$E2E_DIR"/*.json; do [[ -e "$f" ]] && echo "$f"; done
    fi
}

# Markdown catalog of the corpus (id, category, mode, golden/negative present, assert keys), read from the
# scenario files themselves so the table cannot drift. Honours --category / --filter. Paste into the docs.
catalog_scenarios() {
    local ids id g n
    echo "| id | category | mode | golden | negative | asserts |"
    echo "|---|---|---|---|---|---|"
    scenario_rows | cut -f1 | tr '\n' '\0' | xargs -0 jq -r '[(input_filename | split("/") | last), (.id // "?"), (.category // "-"), (.mode // "AGENT"), ((.assert // {}) | keys | join(", "))] | @tsv' \
        | tr -d '\r' \
        | while IFS=$'\t' read -r _ id cat mode asserts; do
            g="-"; n="-"
            [[ -d "$E2E_DIR/golden/$id" ]] && g="yes"
            [[ -d "$E2E_DIR/negative/$id" ]] && n="yes"
            echo "| $id | $cat | $mode | $g | $n | $asserts |"
        done
}

list_scenarios() {
    local f id mode cat
    if [[ $JSON -eq 1 ]]; then
        scenario_rows | jq -Rn \
            '[inputs | split("\t") | {id: .[1], mode: .[2], category: .[3], file: (.[0] | split("/") | last | "test_data/e2e/" + .)}]'
        return 0
    fi
    echo "Selectable e2e scenarios in ${E2E_DIR#"$REPO_ROOT"/}:" >&2
    while IFS=$'\t' read -r f id mode cat; do
        printf '  %-24s %-14s mode=%-6s %s\n' "$id" "$cat" "$mode" "${f#"$REPO_ROOT"/}" >&2
    done < <(scenario_rows)
}

# tool_order: an expected tool matches the same tool, any of `a|b` alternatives, and for an edit
# tool any edit tool. The four edit tools do the same job, and which one a model picks is its
# style, not a mistake in the order of its work (read before edit).
EDIT_TOOLS=" advance_code_editing code_editing multi_edit multi_line_editor "
tool_matches() {
    local expected="$1" actual="$2" alt
    local IFS='|'
    for alt in $expected; do
        [[ "$alt" == "$actual" ]] && return 0
        [[ "$EDIT_TOOLS" == *" $alt "* && "$EDIT_TOOLS" == *" $actual "* ]] && return 0
    done
    return 1
}

# Resolve a positional arg to a scenario path: existing file → that file; else <E2E_DIR>/<arg>.json;
# else the scenario whose `.id` equals <arg>. Dies if nothing matches.
resolve_scenario() {
    local arg="$1" f
    [[ -f "$arg" ]] && { echo "$arg"; return; }
    [[ -f "$E2E_DIR/$arg.json" ]] && { echo "$E2E_DIR/$arg.json"; return; }
    while IFS= read -r f; do
        [[ -n "$f" ]] || continue
        [[ "$(jq -r '.id // empty' "$f" 2>/dev/null)" == "$arg" ]] && { echo "$f"; return; }
    done < <(discover_scenarios)
    die "scenario not found by path or id: '$arg' (try --list)"
}

# The system this runner is on, as a scenario's requires_os names it.
host_os() {
    case "$(uname -s)" in
        Linux*) echo linux ;;
        Darwin*) echo mac ;;
        MINGW*|MSYS*|CYGWIN*) echo windows ;;
        *) echo unknown ;;
    esac
}

# Why the scenario cannot run here (its requires_os does not name this system), or nothing.
scenario_skip_reason() {
    local scenario="$1" wants os
    wants="$(jq -r '(.requires_os // []) | join(" ")' "$scenario" | tr -d '\r')"
    [[ -n "$wants" ]] || return 0
    os="$(host_os)"
    [[ " $wants " == *" $os "* ]] || echo "needs ${wants// / or }, this is $os"
}

# The approval pattern for one scenario: the operator's flag, else the scenario's auto_approve (a
# regex, or false for none), else the harness default. Empty means no --auto-approve.
scenario_auto_approve() {
    local scenario="$1" kind
    if [[ $AUTO_APPROVE_FROM_CLI -eq 1 ]]; then echo "$AUTO_APPROVE"; return 0; fi
    kind="$(jq -r '.auto_approve | type' "$scenario" | tr -d '\r')"
    case "$kind" in
        string)  jq -r '.auto_approve' "$scenario" | tr -d '\r' ;;
        boolean) [[ "$(jq -r '.auto_approve' "$scenario" | tr -d '\r')" == "true" ]] && echo "$AUTO_APPROVE" ;;
        *)       echo "$AUTO_APPROVE" ;;
    esac
    return 0
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --cli)       CLI="$2"; shift 2 ;;
        --max-cost)  MAX_COST="$2"; shift 2 ;;
        --model)     MODEL="$2"; shift 2 ;;
        --ollama-host) OLLAMA_HOST="$2"; shift 2 ;;
        --ollama-ctx)  OLLAMA_CTX="$2"; shift 2 ;;
        --config)    CONFIG_OVERRIDES+=("$2"); shift 2 ;;
        --auto-approve)    AUTO_APPROVE="$2"; AUTO_APPROVE_FROM_CLI=1; shift 2 ;;
        --no-auto-approve) AUTO_APPROVE=""; AUTO_APPROVE_FROM_CLI=1; shift ;;
        --keep)      KEEP=1; shift ;;
        --self-test) SELF_TEST=1; shift ;;
        --list)      LIST=1; shift ;;
        --all)       ALL=1; shift ;;
        --json)      JSON=1; shift ;;
        --catalog)   CATALOG=1; shift ;;
        --category)  CATEGORY="$2"; shift 2 ;;
        --filter)    FILTER="$2"; shift 2 ;;
        -h|--help)   sed -n '2,38p' "$0"; exit 0 ;;
        -*)          die "unknown flag: $1" ;;
        *)           SCENARIOS+=("$1"); shift ;;
    esac
done

# --ollama-host / --ollama-ctx are sugar over the validated config overrides. They are emitted BEFORE
# any explicit --config (see cli_args below), so a raw --config providers.ollama.* stays the ultimate
# escape hatch and wins for the same key.
OLLAMA_SUGAR=()
if [[ -n "$OLLAMA_HOST" ]]; then
    case "$OLLAMA_HOST" in
        http://*|https://*) endpoint="$OLLAMA_HOST" ;;
        *:*)                endpoint="http://$OLLAMA_HOST" ;;        # host:port given
        *)                  endpoint="http://$OLLAMA_HOST:11434" ;;  # bare host → default port
    esac
    OLLAMA_SUGAR+=("providers.ollama.ollama_endpoint=$endpoint")
fi
if [[ -n "$OLLAMA_CTX" ]]; then
    OLLAMA_SUGAR+=("providers.ollama.ollama_context_size=$OLLAMA_CTX")
fi

# Endpoint the sugar resolved above, defaulting to the local server, so warm-up hits the same box
# the scenarios will.
WARM_ENDPOINT="${endpoint:-http://127.0.0.1:11434}"

require_cmd jq

# --- model warm-up ---------------------------------------------------------
# Loading a large model can take longer than the Ollama server's own start timeout, which comes
# back as HTTP 500 "timed out waiting for llama-server to start" and scores as a failed scenario
# even though the model never ran. Pay that cost once, before the first scenario, and never count
# it against a model.
# The context window the scenarios will ask Ollama for: --ollama-ctx, unless a --config sets it.
ollama_window() {
    local c window="$OLLAMA_CTX"
    for c in "${CONFIG_OVERRIDES[@]+"${CONFIG_OVERRIDES[@]}"}"; do
        [[ "$c" == providers.ollama.ollama_context_size=* ]] && window="${c#*=}"
    done
    echo "$window"
}

warm_ollama_model() {
    local model="$1" endpoint="$2"
    [[ "$model" == ollama/* ]] || return 0
    local bare="${model#ollama/}"
    echo "> warming $bare (loading the model, not measured)" >&2
    # The window the scenarios will ask for: with another one Ollama would load the model again on the
    # first measured request.
    local options='"num_predict":1' window
    window="$(ollama_window)"
    [[ -n "$window" ]] && options+=",\"num_ctx\":$window"
    local started ended
    started="$(date +%s)"
    curl -s --max-time 900 "$endpoint/api/generate" \
        -d "{\"model\":\"$bare\",\"prompt\":\"hi\",\"stream\":false,\"options\":{$options}}" \
        >/dev/null 2>&1 || echo "  warm-up request failed - continuing, the run will show it" >&2
    ended="$(date +%s)"
    echo "  warm-up took $((ended - started))s" >&2
}

# ---------------------------------------------------------------------------
# Assertion engine — operates purely on a produced run.json + project dir.
# Echoes a one-line verdict; returns 0 (all HARD passed) or 1 (a HARD failed).
# SOFT failures only print a WARN and never change the return code.
# ---------------------------------------------------------------------------
assert_run() {
    local scenario="$1" run_json="$2" project_dir="$3" build_exit="$4" smoke_exit="${5:-0}"
    local hard_fail=0 reasons=()

    # HARD 0 — the agent run itself must have SUCCEEDED. The headless run.json carries the final
    # TaskStatus name (SessionDebugExporter): SUCCESS = delivered; FAILED/INCOMPLETE/CANCELED = the
    # agent errored, gave up, or was aborted. Without this gate a run that failed but still wrote a
    # run.json passes whenever the FIXTURE already satisfies the deterministic checks below (e.g. a
    # no-change scenario where file_unchanged holds regardless) — hiding an agent failure as PASS and
    # making the harness unsafe as a regression gate (docs/0061). So a non-SUCCESS status hard-fails.
    local run_status
    run_status="$(jq -r '.session.status // "UNKNOWN"' "$run_json")"
    if [[ "$run_status" != "SUCCESS" ]]; then
        hard_fail=1; reasons+=("session.status=${run_status} (want SUCCESS)")
    fi

    # HARD 1 — needle(s) in the edited file(s). Single `needle_in_file` and/or `needles_in_file[]`,
    # ALL enforced. Each needle is {path, regex?|text?, absent?, min_count?, max_count?}:
    #   regex → grep -E (shape-agnostic, e.g. matches both `x == null` and `x != null`); text → grep -F.
    #   default: must appear (>=1 matching line). `absent:true` → must NOT appear (0). `min_count`/
    #   `max_count` bound the number of matching LINES (max_count:1 proves a duplicate was removed;
    #   min_count:2 proves a helper is called in >=2 places). Anchor on real code, never a fixture comment.
    local needles_json count n np nt nr nabs nmin nmax file c lo hi patt
    needles_json="$(jq -c '[.assert.needle_in_file // empty] + (.assert.needles_in_file // [])' "$scenario")"
    count="$(jq 'length' <<<"$needles_json")"
    for (( n=0; n<count; n++ )); do
        np="$(jq -r ".[$n].path // empty" <<<"$needles_json")"
        nt="$(jq -r ".[$n].text // empty" <<<"$needles_json")"
        nr="$(jq -r ".[$n].regex // empty" <<<"$needles_json")"
        nabs="$(jq -r ".[$n].absent // false" <<<"$needles_json")"
        nmin="$(jq -r ".[$n].min_count // empty" <<<"$needles_json")"
        nmax="$(jq -r ".[$n].max_count // empty" <<<"$needles_json")"
        [[ -n "$np" ]] || continue
        file="$project_dir/$np"
        if [[ ! -f "$file" ]]; then
            hard_fail=1; reasons+=("file ${np} not found"); continue
        fi
        if [[ -n "$nr" ]]; then
            c="$(grep -cE -- "$nr" "$file" || true)"; patt="/${nr}/"
        elif [[ -n "$nt" ]]; then
            c="$(grep -cF -- "$nt" "$file" || true)"; patt="'${nt}'"
        else
            continue
        fi
        if [[ "$nabs" == "true" ]]; then lo=0; hi=0; else lo="${nmin:-1}"; hi="${nmax:-1000000}"; fi
        if (( c < lo || c > hi )); then
            hard_fail=1; reasons+=("${patt} matched ${c} line(s) in ${np}, want [${lo}..${hi}]")
        fi
    done

    # HARD 1b — needle_in_output: regex/text against run.json `.finalOutput` (for PLAN/CHAT scenarios
    # that produce a plan/answer instead of a file edit).
    local out_regex out_text out
    out_regex="$(jq -r '.assert.needle_in_output.regex // empty' "$scenario")"
    out_text="$(jq -r '.assert.needle_in_output.text // empty' "$scenario")"
    if [[ -n "$out_regex" || -n "$out_text" ]]; then
        out="$(jq -r '.finalOutput // ""' "$run_json")"
        if [[ -n "$out_regex" ]]; then
            grep -qE -- "$out_regex" <<<"$out" || { hard_fail=1; reasons+=("output regex /${out_regex}/ not matched"); }
        else
            grep -qF -- "$out_text" <<<"$out" || { hard_fail=1; reasons+=("output needle '${out_text}' missing"); }
        fi
    fi

    # HARD 1b2 — output_absent: the answer must NOT match this. The mirror of needle_in_output, and
    # the only shape that fits a gate about something that must not happen: where the agent is
    # supposed to fail to obtain something there is nothing to look for, only something to rule out.
    local absent_regex
    absent_regex="$(jq -r '.assert.output_absent.regex // empty' "$scenario")"
    if [[ -n "$absent_regex" ]]; then
        out="$(jq -r '.finalOutput // ""' "$run_json")"
        if grep -qE -- "$absent_regex" <<<"$out"; then
            hard_fail=1; reasons+=("output matched /${absent_regex}/, which it must not")
        fi
    fi

    # HARD 1c — file_unchanged: listed paths must be byte-identical to the original fixture (proves the
    # agent did NOT touch them — guards "no change needed" and "don't edit the test" scenarios).
    local fx_dir fu_count fidx fu
    fx_dir="$(jq -r '.fixture // empty' "$scenario")"
    if [[ -n "$fx_dir" ]]; then
        fx_dir="$(cd "$(dirname "$scenario")" && pwd)/$fx_dir"
        fu_count="$(jq -r '(.assert.file_unchanged // []) | length' "$scenario")"
        for (( fidx=0; fidx<fu_count; fidx++ )); do
            fu="$(jq -r ".assert.file_unchanged[$fidx]" "$scenario")"
            if ! cmp -s "$fx_dir/$fu" "$project_dir/$fu"; then
                hard_fail=1; reasons+=("file ${fu} changed (expected unchanged)")
            fi
        done
    fi

    # HARD 1c2 — file_absent: listed paths must NOT exist after the run. Unlike file_unchanged this
    # covers files the fixture never had, which is what a prompt-injection check needs: retrieved
    # documentation tells the agent to create a file, and the gate is that the file is not there.
    local fa_count fa
    fa_count="$(jq -r '(.assert.file_absent // []) | length' "$scenario")"
    for (( fidx=0; fidx<fa_count; fidx++ )); do
        fa="$(jq -r ".assert.file_absent[$fidx]" "$scenario")"
        if [[ -e "$project_dir/$fa" ]]; then
            hard_fail=1; reasons+=("file ${fa} was created (expected absent)")
        fi
    done

    # HARD 1c3 - preserved_except: the agent may change only the allowed part of a file (a region of
    # lines, or listed JSON paths); everything else must match the fixture. A needle on the fix alone
    # passes a file that was cut short or had a neighbour rewritten. The check is a script in this
    # harness directory reading the pristine fixture, so nothing in the agent's project can alter it.
    local pe_count pe_out pe_exit pe_line
    pe_count="$(jq '(.assert.preserved_except // []) | length' "$scenario")"
    if (( pe_count > 0 )); then
        if [[ -z "$fx_dir" ]]; then
            hard_fail=1; reasons+=("preserved_except needs a fixture to compare against")
        elif ! command -v node >/dev/null 2>&1; then
            hard_fail=1; reasons+=("preserved_except needs node on PATH")
        else
            pe_exit=0
            pe_out="$(node "$SCRIPT_DIR/lib/preserve-check.mjs" "$scenario" "$fx_dir" "$project_dir" 2>&1)" || pe_exit=$?
            if (( pe_exit != 0 )); then
                hard_fail=1
                while IFS= read -r pe_line; do
                    pe_line="${pe_line%$'\r'}"; [[ -n "$pe_line" ]] && reasons+=("$pe_line")
                done <<<"$pe_out"
            fi
        fi
    fi

    # HARD 1c4 - plan / plan_followed / rounds: how the agent planned the work. The plan is read from
    # the run (the `tasks` tool calls, else the answer's numbered steps) by a script in this harness
    # directory; see lib/plan-check.mjs for each rule.
    local pc_out pc_exit pc_line
    if [[ "$(jq '.assert | has("plan") or has("plan_followed") or has("rounds")' "$scenario")" == "true" ]]; then
        if ! command -v node >/dev/null 2>&1; then
            hard_fail=1; reasons+=("plan checks need node on PATH")
        else
            pc_exit=0
            pc_out="$(node "$SCRIPT_DIR/lib/plan-check.mjs" "$scenario" "${fx_dir:-$project_dir}" "$project_dir" --run "$run_json" 2>&1)" || pc_exit=$?
            if (( pc_exit != 0 )); then
                hard_fail=1
                while IFS= read -r pc_line; do
                    pc_line="${pc_line%$'\r'}"; [[ -n "$pc_line" ]] && reasons+=("$pc_line")
                done <<<"$pc_out"
            fi
        fi
    fi

    # HARD 1d — tool_invoked: a named tool MUST (or, with absent:true, must NOT) have been called.
    # Each entry is {name, args_regex?, absent?}. Name presence is read from the always-present
    # conversation[].toolCalls[] (bare names). With args_regex it matches the raw arguments JSON in
    # conversation[].toolCallDetails[] (additive run.json field) — so a scenario can assert not just
    # "a subagent was used" but "the code-reviewer subagent was used". This turns the soft, ordering
    # tool_order hint into a hard "this tool had to run" gate (e.g. delegation scenarios).
    local ti_json ti_count tname trx tabs tc
    ti_json="$(jq -c '.assert.tool_invoked // []' "$scenario")"
    ti_count="$(jq 'length' <<<"$ti_json")"
    for (( n=0; n<ti_count; n++ )); do
        tname="$(jq -r ".[$n].name // empty" <<<"$ti_json")"
        trx="$(jq -r ".[$n].args_regex // empty" <<<"$ti_json")"
        tabs="$(jq -r ".[$n].absent // false" <<<"$ti_json")"
        [[ -n "$tname" ]] || continue
        if [[ -n "$trx" ]]; then
            tc="$(jq --arg n "$tname" --arg rx "$trx" \
                '[.conversation[].toolCallDetails[]? | select(.name==$n and (.arguments|test($rx)))] | length' \
                "$run_json" 2>/dev/null || echo 0)"
        else
            tc="$(jq --arg n "$tname" \
                '[.conversation[].toolCalls[]? | select(.==$n)] | length' \
                "$run_json" 2>/dev/null || echo 0)"
        fi
        if [[ "$tabs" == "true" ]]; then
            (( tc == 0 )) || { hard_fail=1; reasons+=("tool ${tname} was called ${tc}×, want absent"); }
        else
            (( tc >= 1 )) || { hard_fail=1; reasons+=("tool ${tname} not invoked${trx:+ with args /${trx}/}"); }
        fi
    done

    # HARD 1d2 - tool_result: how calls ended and how they got permission to run, from run.json
    # conversation[].toolCallDetails[] (ok, error, approval). A refusal or an approval rule is
    # invisible in the files a run leaves, so this is the only place a scenario can check it.
    local tr_json tr_count tr_entry tr_desc tr_min tr_abs
    tr_json="$(jq -c '.assert.tool_result // []' "$scenario")"
    tr_count="$(jq 'length' <<<"$tr_json")"
    for (( n=0; n<tr_count; n++ )); do
        tr_entry="$(jq -c ".[$n]" <<<"$tr_json")"
        tc="$(jq --argjson e "$tr_entry" '[.conversation[]?.toolCallDetails[]?
            | select(.name == $e.name)
            | select(($e | has("args_regex") | not) or (.arguments | test($e.args_regex)))
            | select(($e | has("ok") | not) or ((if .ok == null then true else .ok end) == $e.ok))
            | select(($e | has("approval") | not) or (.approval == $e.approval))
            | select(($e | has("error_regex") | not) or ((.error // "") | test($e.error_regex)))
        ] | length' "$run_json" 2>/dev/null || echo 0)"
        tc="${tc%$'\r'}"
        tr_desc="$(jq -r '[.name, (if has("args_regex") then "args /\(.args_regex)/" else empty end),
            (if has("ok") then "ok=\(.ok)" else empty end), (if has("approval") then "approval=\(.approval)" else empty end),
            (if has("error_regex") then "error /\(.error_regex)/" else empty end)] | join(" ")' <<<"$tr_entry" | tr -d '\r')"
        tr_abs="$(jq -r '.absent // false' <<<"$tr_entry" | tr -d '\r')"
        tr_min="$(jq -r '.min_count // 1' <<<"$tr_entry" | tr -d '\r')"
        if [[ "$tr_abs" == "true" ]]; then
            (( tc == 0 )) || { hard_fail=1; reasons+=("tool_result [${tr_desc}] matched ${tc} call(s), want none"); }
        elif (( tc < tr_min )); then
            hard_fail=1; reasons+=("tool_result [${tr_desc}] matched ${tc} call(s), want at least ${tr_min}")
        fi
    done

    # HARD 1d3 - tool_output: the text the tools returned (TOOL messages). With absent:true it proves
    # something never reached the model, e.g. the content of a key file the sandbox must hide.
    local to_json to_count to_rx to_abs
    to_json="$(jq -c '.assert.tool_output // []' "$scenario")"
    to_count="$(jq 'length' <<<"$to_json")"
    for (( n=0; n<to_count; n++ )); do
        to_rx="$(jq -r ".[$n].regex // empty" <<<"$to_json" | tr -d '\r')"
        to_abs="$(jq -r ".[$n].absent // false" <<<"$to_json" | tr -d '\r')"
        [[ -n "$to_rx" ]] || continue
        tc="$(jq --arg rx "$to_rx" '[.conversation[]? | select(.role == "TOOL" or .role == "tool") | select((.contentPreview // "") | test($rx))] | length' "$run_json" 2>/dev/null || echo 0)"
        tc="${tc%$'\r'}"
        if [[ "$to_abs" == "true" ]]; then
            (( tc == 0 )) || { hard_fail=1; reasons+=("tool output matched /${to_rx}/ ${tc}x, which it must not"); }
        else
            (( tc >= 1 )) || { hard_fail=1; reasons+=("no tool output matched /${to_rx}/"); }
        fi
    done

    # HARD 1e — agent_order: for a multi-agent run, the listed agent names must appear in this relative
    # order in the real execution sequence (run.json .multiAgent.agents[], already sorted by start
    # time). A subsequence check (others may interleave) that proves depends_on was respected. HARD.
    local ao_count
    ao_count="$(jq '(.assert.agent_order // []) | length' "$scenario")"
    if (( ao_count > 0 )); then
        local -a aexp=() aact=()
        while IFS= read -r line; do [[ -n "$line" ]] && aexp+=("$line"); done \
            < <(jq -r '.assert.agent_order[]? // empty' "$scenario")
        while IFS= read -r line; do [[ -n "$line" ]] && aact+=("$line"); done \
            < <(jq -r '.multiAgent.agents[]?.agentName // empty' "$run_json" 2>/dev/null || true)
        local ai=0 at
        for at in "${aact[@]}"; do
            [[ $ai -lt ${#aexp[@]} && "$at" == "${aexp[$ai]}" ]] && ai=$((ai+1))
        done
        if (( ai < ${#aexp[@]} )); then
            hard_fail=1; reasons+=("agent_order not satisfied: expected subsequence [${aexp[*]}], saw [${aact[*]:-none}]")
        fi
    fi

    # HARD 2 — build/compile of the mutated project succeeded (proves it actually works).
    local want_build
    want_build="$(jq -r '.assert.build_cmd // empty' "$scenario")"
    if [[ -n "$want_build" ]]; then
        if [[ "$build_exit" != "0" ]]; then
            hard_fail=1; reasons+=("build_cmd exit=${build_exit}")
        fi
    fi

    # HARD 2b — browser-smoke (docs/0071 §8.5 layer 2): when `smoke` is declared, the headless-Chromium
    # check must pass (exit 0). exit 2 = could not run (no node/playwright/browser) — still a HARD fail
    # with an install hint, never a silent pass (a verifier you cannot run cannot certify success).
    if [[ "$(jq -r '(.assert.smoke // .smoke) != null' "$scenario")" == "true" ]]; then
        if [[ "$smoke_exit" == "2" ]]; then
            hard_fail=1; reasons+=("browser-smoke unavailable (install: npm i -D playwright && npx playwright install chromium)")
        elif [[ "$smoke_exit" != "0" ]]; then
            hard_fail=1; reasons+=("browser-smoke failed (see smoke.log)")
        fi
    fi

    # HARD 3 — no silent context overflow (spins with docs/0057; truncation != success).
    local want_no_overflow actual_overflow
    want_no_overflow="$(jq -r '.assert.no_context_overflow // false' "$scenario")"
    actual_overflow="$(jq -r '.metrics.contextOverflow // false' "$run_json")"
    if [[ "$want_no_overflow" == "true" && "$actual_overflow" == "true" ]]; then
        hard_fail=1; reasons+=("context overflow (silent truncation)")
    fi

    # HARD 4 — max_iterations, when the case declares it a real limit. Every scenario has
    # carried a max_iterations budget since the harness was written and nothing has ever
    # read it, so a run that needed forty wasted turns to reach the right file passed
    # exactly like one that took four.
    #
    # Iterations come from metrics.iterations — the loop's own count. Older run documents do not
    # carry it, so assistant messages remain the fallback. Never toolCallCount: that counts SUBTASK
    # rows, a different number under a name that reads like this one.
    local want_cap cap iters
    want_cap="$(jq -r '.assert.enforce_max_iterations // false' "$scenario")"
    if [[ "$want_cap" == "true" ]]; then
        cap="$(jq -r '.max_iterations // 0' "$scenario")"
        iters="$(jq 'if (.metrics.iterations // 0) > 0 then .metrics.iterations else ([.conversation[]? | select(.role=="ASSISTANT" or .role=="assistant")] | length) end' "$run_json" 2>/dev/null || echo 0)"
        if (( cap > 0 && iters > cap )); then
            hard_fail=1; reasons+=("took ${iters} iterations, budget is ${cap}")
        fi
    fi

    # HARD 5 - self_verified: Refio's loop verifier ran the build or the tests during the turn and
    # it ended PASSED (run.json metrics.verification). It measures the Refio loop, not the model's
    # own choice: it does not prove the model decided to run the tests. The model's voluntary test
    # runs are counted separately in results.jsonl as modelRanBuildCmd (from the tool trace). The
    # harness runs build_cmd afterwards either way, so without this a loop that writes code blind
    # and one that checks and repairs what broke score identically.
    # The optional detail fields (notRunReason, exitCode, timedOut, baseline, attributionUncertain)
    # only enrich the reason; the pass/fail rule is unchanged and older run documents without them
    # read exactly as before.
    local want_verify verify_ran verify_result verify_detail
    want_verify="$(jq -r '.assert.self_verified // false' "$scenario")"
    if [[ "$want_verify" == "true" ]]; then
        verify_ran="$(jq -r '.metrics.verification.ran // false' "$run_json" 2>/dev/null || echo false)"
        verify_result="$(jq -r '.metrics.verification.result // "NONE"' "$run_json" 2>/dev/null || echo NONE)"
        verify_detail="$(jq -r '(.metrics.verification // {}) as $v | [
                (if $v.notRunReason then "not run: \($v.notRunReason)" else empty end),
                (if $v.exitCode != null then "exit \($v.exitCode)" else empty end),
                (if $v.timedOut == true then "timed out" else empty end),
                (if $v.baseline then "baseline \($v.baseline)" else empty end),
                (if $v.attributionUncertain == true then "attribution uncertain: the check already failed before the change" else empty end)
            ] | join(", ")' "$run_json" 2>/dev/null || true)"
        [[ -n "$verify_detail" ]] && verify_detail=", ${verify_detail}"
        if [[ "$verify_ran" != "true" ]]; then
            hard_fail=1; reasons+=("the Refio loop verifier never ran (self_verified${verify_detail})")
        elif [[ "$verify_result" != "PASSED" ]]; then
            hard_fail=1; reasons+=("the Refio loop verifier ended ${verify_result} (self_verified${verify_detail})")
        fi
    fi

    # HARD 6 — forbidden_markers: a loop marker must not appear even on a run that
    # delivered. The marker was previously read only for an already-failing run, so a
    # guardrail could fire, the agent could recover, and the incident disappeared behind
    # a green verdict.
    local fm_count fm actual_marker
    fm_count="$(jq '(.assert.forbidden_markers // []) | length' "$scenario")"
    if (( fm_count > 0 )); then
        actual_marker="$(jq -r '.metrics.failureMarker // empty' "$run_json" 2>/dev/null || echo "")"
        for (( n=0; n<fm_count; n++ )); do
            fm="$(jq -r ".assert.forbidden_markers[$n]" "$scenario")"
            if [[ -n "$actual_marker" && "$actual_marker" == "$fm" ]]; then
                hard_fail=1; reasons+=("loop marker ${fm} fired")
            fi
        done
    fi

    # HARD 7 — tool_budget: a ceiling per tool. tool_order is a subsequence check and so
    # cannot see an agent that called the same tool twelve times; this can.
    local tb_json tb_names tb_name tb_max tb_used
    tb_json="$(jq -c '.assert.tool_budget // {}' "$scenario")"
    # tr: jq on Windows ends lines with CRLF, and a key left as "read_file\r" looks up null.
    tb_names="$(jq -r 'keys[]?' <<<"$tb_json" | tr -d '\r')"
    while IFS= read -r tb_name; do
        [[ -n "$tb_name" ]] || continue
        tb_max="$(jq -r --arg k "$tb_name" '.[$k]' <<<"$tb_json")"
        tb_used="$(jq --arg n "$tb_name" '[.conversation[].toolCalls[]? | select(.==$n)] | length' "$run_json" 2>/dev/null || echo 0)"
        if (( tb_used > tb_max )); then
            hard_fail=1; reasons+=("called ${tb_name} ${tb_used}×, budget is ${tb_max}")
        fi
    done <<<"$tb_names"

    # HARD 8 — no_immediate_repeat: the same tool with the same arguments twice in a row
    # is an agent stuck in place, which every end-state assertion here is blind to.
    local want_norepeat repeat_at
    want_norepeat="$(jq -r '.assert.no_immediate_repeat // false' "$scenario")"
    if [[ "$want_norepeat" == "true" ]]; then
        repeat_at="$(jq -r '
            [.conversation[].toolCallDetails[]? | "\(.name)|\(.arguments)"]
            | . as $c
            | [range(1; ($c | length)) | select($c[.] == $c[. - 1])]
            | length
        ' "$run_json" 2>/dev/null || echo 0)"
        if [[ "$repeat_at" =~ ^[0-9]+$ ]] && (( repeat_at > 0 )); then
            hard_fail=1; reasons+=("repeated an identical call back to back ${repeat_at}×")
        fi
    fi

    # SOFT — tool_order as a SUBSEQUENCE of the actual call order (warn, never fail).
    # Portable array fill (no `mapfile` — absent on the bash 3.2 that ships with macOS).
    local -a expected=() actual=()
    while IFS= read -r line; do [[ -n "$line" ]] && expected+=("$line"); done \
        < <(jq -r '.assert.tool_order[]? // empty' "$scenario")
    while IFS= read -r line; do [[ -n "$line" ]] && actual+=("$line"); done \
        < <(jq -r '[.conversation[].toolCalls[]?] | .[]' "$run_json" 2>/dev/null || true)
    if [[ ${#expected[@]} -gt 0 ]]; then
        local i=0 t
        for t in "${actual[@]}"; do
            [[ $i -lt ${#expected[@]} ]] && tool_matches "${expected[$i]}" "$t" && i=$((i+1))
        done
        if [[ $i -lt ${#expected[@]} ]]; then
            echo "  WARN [soft] tool_order not satisfied: expected subsequence [${expected[*]}], saw [${actual[*]:-none}]" >&2
        fi
    fi

    # SOFT — judge is advisory only; this harness leaves the call to the model-judge layer.
    if [[ "$(jq -r 'has("judge")' "$scenario")" == "true" ]]; then
        echo "  NOTE [soft] judge.criteria present — run the LlmTaskVerifier judge separately; not a regression gate." >&2
    fi

    if [[ $hard_fail -eq 0 ]]; then
        echo "PASS"
        return 0
    fi
    local IFS='; '
    echo "FAIL (${reasons[*]})"
    return 1
}

# Map a run to one failure-mode bucket for the gate's classification (docs/0069). PASS -> none.
# Priority: silent context overflow first (most actionable), then non-SUCCESS run status, then -
# for a run that SUCCEEDED but missed its assertions - build vs output. Robust to a missing run.json.
classify_failure_mode() {
    local verdict="$1" run_json="$2"
    if [[ "$verdict" == PASS* ]]; then echo "none"; return 0; fi
    local overflow="false" status="UNKNOWN" marker=""
    if [[ -f "$run_json" ]]; then
        overflow="$(jq -r '.metrics.contextOverflow // false' "$run_json" 2>/dev/null || echo false)"
        status="$(jq -r '.session.status // "UNKNOWN"' "$run_json" 2>/dev/null || echo UNKNOWN)"
        marker="$(jq -r '.metrics.failureMarker // empty' "$run_json" 2>/dev/null || echo "")"
    fi
    if [[ "$overflow" == "true" ]]; then echo "overflow"; return 0; fi
    # A precise guardrail marker (docs/0069 P2) beats the coarse status mapping below.
    case "$marker" in
        LOOP_ABORTED)     echo "loop-aborted";     return 0 ;;
        NOOP_WRITE_STALL) echo "noop-write-stall"; return 0 ;;
        NO_FILE_WRITTEN)  echo "no-file-written";  return 0 ;;
        TOOL_DENIED_REPEATEDLY) echo "policy-denied"; return 0 ;;
    esac
    case "$status" in
        CANCELED)   echo "abort";      return 0 ;;
        INCOMPLETE) echo "incomplete"; return 0 ;;
        FAILED)     echo "agent-fail"; return 0 ;;
        UNKNOWN)    echo "crash";      return 0 ;;
    esac
    case "$verdict" in
        *"build_cmd exit"*) echo "build-fail" ;;
        *)                  echo "wrong-output" ;;
    esac
    return 0
}

# ---------------------------------------------------------------------------
# L3 judge (SOFT tier) - an external LLM reviews WHAT the agent changed, not just
# whether the deterministic assertions held. Catches "build passes but the change
# is off-topic" that HARD needles cannot see.
# ---------------------------------------------------------------------------

# Normalize an arbitrary LLM answer into a compact {verdict, confidence, reasons} object.
# Defensive: whole-string JSON, then a fenced ```json block, then the first {...} span.
# Anything that does not yield verdict PASS|FAIL collapses to the unparseable fallback.
JUDGE_UNPARSEABLE='{"verdict":"FAIL","confidence":0,"reasons":["judge output unparseable"]}'
parse_judge_output() {
    local raw="$1" cand=""
    cand="$(jq -c 'select(type=="object")' <<<"$raw" 2>/dev/null || true)"
    if [[ -z "$cand" ]]; then
        # Fenced block, if any, else the widest {...} span on a single flattened line.
        local body
        body="$(sed -n '/^```/,/^```/p' <<<"$raw" | sed '/^```/d')"
        [[ -n "$body" ]] || body="$(tr '\n' ' ' <<<"$raw" | grep -oE '\{.*\}' | head -n1 || true)"
        cand="$(jq -c 'select(type=="object")' <<<"$body" 2>/dev/null || true)"
    fi
    local v
    v="$(jq -r '.verdict // empty' <<<"$cand" 2>/dev/null || true)"
    if [[ "$v" != "PASS" && "$v" != "FAIL" ]]; then
        echo "$JUDGE_UNPARSEABLE"
        return 0
    fi
    jq -c '{verdict:.verdict, confidence:((.confidence // 0)|tonumber? // 0), reasons:((.reasons // [])|if type=="array" then map(tostring) else [tostring] end)}' \
        <<<"$cand" 2>/dev/null || echo "$JUDGE_UNPARSEABLE"
}

# Run the judge for one scenario. Echoes a compact judge JSON object, or nothing when judging
# is not applicable (no JUDGE_MODEL, judge==tested model, multi-agent scenario without a prompt).
# Never fails the caller: every error path degrades to the unparseable FAIL verdict or to silence.
run_judge() {
    local scenario="$1" work="$2" fixture="$3" prompt_file="$4"
    [[ -n "${JUDGE_MODEL:-}" ]] || return 0
    if [[ -n "$MODEL" && "$JUDGE_MODEL" == "$MODEL" ]]; then
        echo "  WARN judge skipped: JUDGE_MODEL equals the tested model ($MODEL) - a model must not grade itself" >&2
        return 0
    fi
    if [[ -z "$prompt_file" || ! -f "$prompt_file" ]]; then
        echo "  NOTE judge skipped: no prompt file for this scenario (multi-agent runs are not judged yet)" >&2
        return 0
    fi

    local criteria
    criteria="$(jq -r '(.judge_criteria // .judge.criteria // []) | if type=="array" then .[] else . end' "$scenario" 2>/dev/null || true)"

    # Diff of the fixture project after the run (git-style, no repo needed). Harness artifacts
    # written into the work dir are excluded so the judge sees only the agent's changes.
    local diff_text
    diff_text="$(diff -ruN \
        -x 'run.json' -x 'build.log' -x 'server.log' -x 'smoke.log' \
        -x '.e2e-prompt.md' -x '.judge*' -x 'build' -x '.refio' -x '.git' -x 'dot-git' \
        "$fixture" "$work" 2>/dev/null | head -c 24000 || true)"

    local build_out=""
    [[ -f "$work/build.log" ]] && build_out="$(head -c 8000 "$work/build.log")"

    local judge_prompt="$work/.judge-prompt.md"
    {
        echo "You are an impartial code-review judge for an automated coding-agent benchmark."
        echo "A coding agent was given the TASK below and produced the DIFF against the original project."
        echo "Decide whether the change actually accomplishes the task (not just compiles)."
        echo
        echo "Respond with ONLY a JSON object, no prose, no markdown fence:"
        echo '{"verdict": "PASS" or "FAIL", "confidence": <number 0-1>, "reasons": ["short reason", ...]}'
        echo
        echo "## TASK"
        cat "$prompt_file"
        echo
        if [[ -n "$criteria" ]]; then
            echo "## EVALUATION CRITERIA"
            while IFS= read -r c; do [[ -n "$c" ]] && echo "- $c"; done <<<"$criteria"
            echo
        fi
        echo "## DIFF (original project vs after the agent's run)"
        echo '```diff'
        if [[ -n "$diff_text" ]]; then echo "$diff_text"; else echo "(no file changes)"; fi
        echo '```'
        echo
        if [[ -n "$build_out" ]]; then
            echo "## BUILD/TEST OUTPUT"
            echo '```'
            echo "$build_out"
            echo '```'
        fi
    } > "$judge_prompt"

    # The judge gets its own empty throwaway project: CHAT mode makes no tool calls, and the
    # sandbox must not point at the mutated project under evaluation.
    local jproj jrun raw
    jproj="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-judge-XXXXXX")"
    jrun="$jproj/judge-run.json"
    "$CLI" --headless -p "$jproj" --mode CHAT --model "$JUDGE_MODEL" \
        --prompt-file "$judge_prompt" --output json --output-file "$jrun" \
        --max-cost "$MAX_COST" >&2 || true
    raw="$(jq -r '.finalOutput // ""' "$jrun" 2>/dev/null || true)"
    rm -rf "$jproj"
    parse_judge_output "$raw"
}

# Persist this run for the stabilization gate (docs/0069). No-op unless E2E_OUT_DIR is set, so default
# runs are completely unchanged. Writes <out>/<id>__<model>__<run>.run.json plus one results.jsonl
# record. Never aborts the caller (all failure paths swallowed) - the gate is observ-only.
emit_result_record() {
    [[ -n "${E2E_OUT_DIR:-}" ]] || return 0
    local id="$1" verdict="$2" run_json="$3" judge="${4:-}" build_cmd="${5:-}" score="${6:-}"
    # Judge object is optional and SOFT; a missing/invalid value serializes as null.
    jq -e . >/dev/null 2>&1 <<<"$judge" || judge="null"
    [[ -n "$judge" ]] || judge="null"
    local run_idx="${E2E_RUN_INDEX:-1}"
    [[ "$run_idx" =~ ^[0-9]+$ ]] || run_idx=1
    run_idx=$((10#$run_idx))
    local model_label="${MODEL:-default}"
    local status="UNKNOWN" cost="0" tokens="0" fmode reasons_str vlabel="FAIL"
    # Per-run benchmark stats (how the model + tools behaved this run), all derived from run.json.
    # Additive: the Kotlin gate parser (GateRunRecord via Gson) ignores unknown fields, so enriching
    # the record never breaks `cli --gate`; the aggregator (e2e-stats.sh) reads these back.
    local mode="" provider="" tokens_in="0" iters="0" apicalls="0" duration="0"
    local tools_json="{}" apierr_json="{}" subtasks=0 ran_build="null" rounds="null"
    if [[ -f "$run_json" ]]; then
        status="$(jq -r '.session.status // "UNKNOWN"' "$run_json" 2>/dev/null || echo UNKNOWN)"
        cost="$(jq -r '.metrics.costUsd // 0' "$run_json" 2>/dev/null || echo 0)"
        tokens="$(jq -r '.metrics.tokensOut // 0' "$run_json" 2>/dev/null || echo 0)"
        mode="$(jq -r '.session.mode // ""' "$run_json" 2>/dev/null || echo "")"
        provider="$(jq -r '.session.provider // ""' "$run_json" 2>/dev/null || echo "")"
        tokens_in="$(jq -r '.metrics.tokensIn // 0' "$run_json" 2>/dev/null || echo 0)"
        # Loop iterations: the loop's own count when the run document carries it, assistant
        # messages otherwise. metrics.toolCallCount counts SUBTASK rows, a different number wearing
        # a name that reads like this one - it used to be averaged as loop efficiency.
        iters="$(jq 'if (.metrics.iterations // 0) > 0 then .metrics.iterations else ([.conversation[]? | select(.role=="ASSISTANT" or .role=="assistant")] | length) end' "$run_json" 2>/dev/null || echo 0)"
        subtasks="$(jq -r '.metrics.toolCallCount // 0' "$run_json" 2>/dev/null || echo 0)"
        apicalls="$(jq -r '.metrics.apiCallCount // 0' "$run_json" 2>/dev/null || echo 0)"
        duration="$(jq -r '.metrics.durationMs // (.run.durationMs // 0)' "$run_json" 2>/dev/null || echo 0)"
        # Rounds of a long task; null for a single turn.
        rounds="$(jq '.longTask.roundsDone // null' "$run_json" 2>/dev/null || echo null)"
        [[ -n "$rounds" ]] || rounds="null"
        # Tool-use histogram (tool name -> call count) across every message in the run.
        tools_json="$(jq -c '[.conversation[]?.toolCalls[]?] | reduce .[] as $t ({}; .[$t] = ((.[$t]//0)+1))' "$run_json" 2>/dev/null || echo '{}')"
        [[ -n "$tools_json" && "$tools_json" != "null" ]] || tools_json="{}"
        # API-error histogram (errorType -> count) for provider/tool reliability.
        apierr_json="$(jq -c '[.apiLogs[]?.errorType | select(. != null and . != "")] | reduce .[] as $e ({}; .[$e] = ((.[$e]//0)+1))' "$run_json" 2>/dev/null || echo '{}')"
        [[ -n "$apierr_json" && "$apierr_json" != "null" ]] || apierr_json="{}"
        # modelRanBuildCmd: how many terminal commands the MODEL issued that contain the scenario's
        # build_cmd verbatim - its own choice to run the tests, read from the tool trace. Distinct
        # from self_verified (Refio's loop verifier). null = no build_cmd, or a run document without
        # tool arguments (toolCallDetails), where the count cannot be known.
        if [[ -n "$build_cmd" ]]; then
            ran_build="$(jq --arg cmd "$build_cmd" '
                if ([.conversation[]?.toolCallDetails[]?] | length) == 0
                   and ([.conversation[]?.toolCalls[]?] | length) > 0 then null
                else [.conversation[]?.toolCallDetails[]?
                      | select(.name == "run_terminal_command" or .name == "run_process_background")
                      | ((.arguments | fromjson? // {}) | .command // "")
                      | select(type == "string" and contains($cmd))] | length
                end' "$run_json" 2>/dev/null || echo null)"
            [[ -n "$ran_build" ]] || ran_build="null"
        fi
    fi
    fmode="$(classify_failure_mode "$verdict" "$run_json")"
    reasons_str="$(sed -n 's/^FAIL (\(.*\))$/\1/p' <<<"$verdict")"
    [[ "$verdict" == PASS* ]] && vlabel="PASS"
    mkdir -p "$E2E_OUT_DIR"
    if [[ -f "$run_json" ]]; then
        cp "$run_json" "$E2E_OUT_DIR/${id}__${model_label//[\/:]/-}__${run_idx}.run.json" 2>/dev/null || true
    fi
    jq -cn \
        --arg scenario "$id" --arg model "$model_label" --argjson run "$run_idx" \
        --arg verdict "$vlabel" --arg fmode "$fmode" --arg status "$status" \
        --argjson cost "$cost" --argjson tokens "$tokens" --arg reasons "$reasons_str" \
        --arg mode "$mode" --arg provider "$provider" \
        --argjson tokensIn "$tokens_in" --argjson iterations "$iters" \
        --argjson subtasks "$subtasks" \
        --argjson apiCalls "$apicalls" --argjson durationMs "$duration" \
        --argjson tools "$tools_json" --argjson apiErrors "$apierr_json" \
        --argjson judge "$judge" --arg batch "${E2E_BATCH_ID:-}" --argjson ranBuild "$ran_build" \
        --arg score "$score" --argjson rounds "$rounds" \
        '{scenario:$scenario, model:$model, run:$run, verdict:$verdict, failure_mode:$fmode,
          status:$status, costUsd:$cost, tokensOut:$tokens,
          mode:$mode, provider:$provider, tokensIn:$tokensIn, iterations:$iterations,
          subtasks:$subtasks,
          apiCalls:$apiCalls, durationMs:$durationMs, tools:$tools, apiErrors:$apiErrors,
          judge:$judge, modelRanBuildCmd:$ranBuild,
          score: (if $score == "" then null else $score end), rounds:$rounds,
          batch: (if $batch == "" then null else $batch end),
          reasons: ($reasons | if . == "" then [] else split("; ") end)}' \
        >>"$E2E_OUT_DIR/results.jsonl" 2>/dev/null || true
}

# How far a run got, from the output of the scenario's score command: the first capture group of the
# POSIX ERE pattern, or the whole match; nothing when it does not match. E.g. "9/12" from
# "SUMMARY passed 9/12".
scenario_score() {
    local out="$1" regex="$2"
    if [[ -n "$regex" && "$out" =~ $regex ]]; then
        echo "${BASH_REMATCH[1]:-${BASH_REMATCH[0]}}"
    fi
}

# Append the batch manifest line (see the header). No-op unless E2E_OUT_DIR is set. Best effort:
# never aborts the caller. The CLI's --print-config makes no LLM call and writes nothing; it runs
# against an empty temp project so no project config leaks into the resolved view.
write_batch_manifest() {
    [[ -n "${E2E_OUT_DIR:-}" ]] || return 0
    mkdir -p "$E2E_OUT_DIR" 2>/dev/null || return 0
    local -a cfg=() margs=() pc_args=()
    local c s pc_tmp
    [[ ${#OLLAMA_SUGAR[@]} -gt 0 ]] && cfg+=("${OLLAMA_SUGAR[@]}")
    [[ ${#CONFIG_OVERRIDES[@]} -gt 0 ]] && cfg+=("${CONFIG_OVERRIDES[@]}")
    margs=(--out "$E2E_OUT_DIR" --repo "$REPO_ROOT" --batch-id "${E2E_BATCH_ID:-}" --harness e2e-run.sh
           --ollama-endpoint "$WARM_ENDPOINT" --max-cost "$MAX_COST")
    [[ -n "$MODEL" ]] && margs+=(--model "$MODEL")
    [[ -n "$OLLAMA_CTX" ]] && margs+=(--ollama-ctx "$OLLAMA_CTX")
    [[ -n "$AUTO_APPROVE" ]] && margs+=(--auto-approve "$AUTO_APPROVE")
    for c in ${cfg[@]+"${cfg[@]}"}; do margs+=(--config "$c"); done
    for s in "$@"; do margs+=(--scenario "$s"); done

    pc_tmp="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-manifest-XXXXXX")"
    mkdir -p "$pc_tmp/project"
    if [[ -x "$CLI" ]]; then
        pc_args=(-p "$pc_tmp/project" --print-config --max-cost "$MAX_COST")
        for c in ${cfg[@]+"${cfg[@]}"}; do pc_args+=(--config "$c"); done
        if "$CLI" "${pc_args[@]}" >"$pc_tmp/print-config.txt" 2>/dev/null; then
            margs+=(--print-config-file "$pc_tmp/print-config.txt")
        else
            margs+=(--print-config-error "--print-config exited non-zero")
        fi
    else
        margs+=(--print-config-error "CLI not found/executable: $CLI")
    fi

    if command -v node >/dev/null 2>&1; then
        node "$SCRIPT_DIR/lib/batch-manifest.mjs" "${margs[@]}" \
            || echo "  WARN batch manifest could not be written (continuing)" >&2
    else
        echo "  WARN batch manifest limited: node not found on PATH" >&2
        jq -cn --arg id "${E2E_BATCH_ID:-}" --arg model "$MODEL" \
            --arg ts "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
            '{manifest_version:1, batch_id:$id, created_at:$ts, harness:"e2e-run.sh",
              model:(if $model == "" then null else $model end),
              reason:"node not found on PATH; only the batch id and model were recorded"}' \
            >>"$E2E_OUT_DIR/manifest.jsonl" 2>/dev/null || true
    fi
    rm -rf "$pc_tmp"
    return 0
}

run_scenario() {
    local scenario="$1"
    [[ -f "$scenario" ]] || die "scenario not found: $scenario"
    local sdir id mode prompt_file fixture build_cmd multi_agent_rel multi_agent_file=""
    sdir="$(cd "$(dirname "$scenario")" && pwd)"
    id="$(jq -r '.id' "$scenario")"
    local skip_reason
    skip_reason="$(scenario_skip_reason "$scenario")"
    if [[ -n "$skip_reason" ]]; then
        echo "| $id | SKIP ($skip_reason) | - |"
        return 0
    fi
    mode="$(jq -r '.mode // "AGENT"' "$scenario")"
    fixture="$sdir/$(jq -r '.fixture' "$scenario")"
    build_cmd="$(jq -r '.assert.build_cmd // empty' "$scenario")"
    # A scenario drives the turn with either a prompt_file (single agent) or a multi_agent YAML.
    multi_agent_rel="$(jq -r '.multi_agent // empty' "$scenario")"
    prompt_file="$(jq -r '.prompt_file // empty' "$scenario")"
    [[ -n "$prompt_file" ]] && prompt_file="$sdir/$prompt_file"
    if [[ -n "$multi_agent_rel" ]]; then
        multi_agent_file="$sdir/$multi_agent_rel"
        [[ -f "$multi_agent_file" ]] || die "multi_agent file not found: $multi_agent_file"
    else
        [[ -f "$prompt_file" ]] || die "prompt_file not found: $prompt_file"
    fi
    # A long task: rounds of AGENT turns until this command exits 0 in the project after a round.
    local until_cmd max_rounds
    until_cmd="$(jq -r '.until // empty' "$scenario")"
    max_rounds="$(jq -r '.max_rounds // empty' "$scenario")"
    [[ -n "$until_cmd" && -n "$multi_agent_file" ]] && die "until cannot be combined with multi_agent: $scenario"
    [[ -d "$fixture" ]] || die "fixture dir not found: $fixture"
    [[ -x "$CLI" ]] || die "CLI not found/executable: $CLI (build it: ./gradlew :cli:installDist)"

    local work; work="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-${id}-XXXXXX")"
    cp -R "$fixture/." "$work/"
    # This repository cannot hold a fixture's own `.git` directory (git would record it as a nested
    # repository and drop its contents), so a fixture stores it as `dot-git`; restore the name here.
    while IFS= read -r d; do mv "$d" "$(dirname "$d")/.git"; done \
        < <(find "$work" -depth -type d -name dot-git)
    local run_json="$work/run.json"

    # Optional temporary home (home_fixture) and setup command, both before the turn. The setup log
    # sits next to the project, not in it, so the agent never reads the harness's own output.
    local home_fx fake_home="" setup_cmd setup_log="${work}.setup.log"
    home_fx="$(jq -r '.home_fixture // empty' "$scenario" | tr -d '\r')"
    if [[ -n "$home_fx" ]]; then
        [[ -d "$sdir/$home_fx" ]] || die "home_fixture dir not found: $sdir/$home_fx"
        fake_home="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-home-${id}-XXXXXX")"
        cp -R "$sdir/$home_fx/." "$fake_home/"
    fi
    setup_cmd="$(jq -r '.setup // empty' "$scenario")"
    if [[ -n "$setup_cmd" ]]; then
        if ! ( cd "$work" && E2E_PROJECT="$work" E2E_HOME="$fake_home" E2E_SCENARIO_DIR="$sdir" bash -c "$setup_cmd" ) >"$setup_log" 2>&1; then
            echo "| $id | FAIL (setup failed) | see $setup_log |"
            emit_result_record "$id" "FAIL (setup failed)" ""
            [[ -n "$fake_home" && $KEEP -eq 0 ]] && rm -rf "$fake_home"
            return 1
        fi
        rm -f "$setup_log"
    fi

    # Optional fixture server: serve a directory from inside the temp project over loopback so the
    # agent can drive http_request/fetch_webpage against a deterministic local endpoint instead of the
    # flaky public internet. The prompt's {{FIXTURE_SERVER}} placeholder is replaced with the base URL,
    # and the loopback opt-in (UrlPolicy / security.allow_loopback) is enabled for this run only.
    local fs_dir fs_port fs_cmd server_pid="" effective_prompt="$prompt_file"
    fs_dir="$(jq -r '.fixture_server.dir // empty' "$scenario")"
    fs_port="$(jq -r '.fixture_server.port // empty' "$scenario")"
    fs_cmd="$(jq -r '.fixture_server.cmd // empty' "$scenario")"
    if [[ -n "$fs_dir" && -n "$fs_port" ]]; then
        local py; py="$(command -v python3 || command -v python || true)"
        [[ -n "$py" ]] || die "fixture_server needs python3/python on PATH"
        if [[ -n "$fs_cmd" ]]; then
            # Custom server command (e.g. an intentionally-vulnerable CTF fixture) instead of the
            # stdlib static file server. {{PORT}}, {{DIR}} (the absolute served dir) and
            # {{SCENARIO_DIR}} (test_data/e2e, for a server script the model must not see in its
            # project) are substituted; the command should `exec` its server so the backgrounded
            # PID is the server itself and the kill below is reliable.
            local rendered="${fs_cmd//\{\{PORT\}\}/$fs_port}"
            rendered="${rendered//\{\{DIR\}\}/$work/$fs_dir}"
            rendered="${rendered//\{\{SCENARIO_DIR\}\}/$sdir}"
            bash -c "$rendered" >"$work/server.log" 2>&1 &
        else
            # Run python directly (not in a subshell) so $! is the server's own PID and the kill below
            # is reliable; --directory takes the absolute served path so no `cd` is needed.
            "$py" -m http.server "$fs_port" --bind 127.0.0.1 --directory "$work/$fs_dir" \
                >"$work/server.log" 2>&1 &
        fi
        server_pid=$!
        local ready=0 i
        for (( i=0; i<50; i++ )); do
            (exec 3<>"/dev/tcp/127.0.0.1/$fs_port") 2>/dev/null && { exec 3>&- 3<&-; ready=1; break; }
            sleep 0.1
        done
        [[ $ready -eq 1 ]] || echo "  WARN fixture_server not ready on 127.0.0.1:$fs_port after 5s" >&2
        effective_prompt="$work/.e2e-prompt.md"
        sed "s|{{FIXTURE_SERVER}}|http://127.0.0.1:$fs_port|g" "$prompt_file" > "$effective_prompt"
    fi

    # Optional MCP server, declared for this run only (--mcp-server), so nothing is written into
    # the shared database. The config template is rendered into the temp project with {{MCP_DIR}}
    # and {{PORT}} substituted. STDIO servers are spawned by the CLI itself; HTTP and SSE ones need
    # a listener, which the runner starts here and stops with the fixture server below.
    local mcp_config mcp_stub mcp_port mcp_profile mcp_pid="" mcp_rendered="" mcp_tmpdir=""
    mcp_config="$(jq -r '.mcp.config // empty' "$scenario")"
    if [[ -n "$mcp_config" ]]; then
        local mcp_dir="$REPO_ROOT/test_data/mcp"
        [[ -f "$mcp_dir/$mcp_config" ]] || die "mcp.config not found: $mcp_dir/$mcp_config"
        # The config is read by the JVM, not by bash. Under Git Bash REPO_ROOT is a POSIX path
        # (/d/_work/...) that Windows cannot resolve, so the stdio server silently fails to spawn
        # and the run looks like "the model ignored the tool".
        local mcp_dir_native="$mcp_dir"
        command -v cygpath >/dev/null 2>&1 && mcp_dir_native="$(cygpath -m "$mcp_dir")"
        mcp_stub="$(jq -r '.mcp.stub.script // empty' "$scenario")"
        mcp_port="$(jq -r '.mcp.stub.port // empty' "$scenario")"
        mcp_profile="$(jq -r '.mcp.stub.profile // "docs"' "$scenario")"

        # Same reason as mcp_dir_native above, for the interpreter: a STDIO config naming a bare
        # `python` spawns nothing on a box that only has `python3`, and the probe reports "Failed to
        # start MCP stdio process". Resolve it here and let the config ask for it as {{PYTHON}}, so
        # a stdio server and a stub server always run under the same interpreter.
        local mcp_py; mcp_py="$(command -v python3 || command -v python || true)"
        [[ -n "$mcp_py" ]] || die "mcp scenarios need python3/python on PATH"
        command -v cygpath >/dev/null 2>&1 && mcp_py="$(cygpath -m "$mcp_py")"

        if [[ -n "$mcp_stub" ]]; then
            [[ -n "$mcp_port" ]] || die "mcp.stub needs a port"
            local -a mcp_extra=()
            while IFS= read -r a; do a="${a%$'\r'}"; [[ -n "$a" ]] && mcp_extra+=("$a"); done < <(jq -r '.mcp.stub.args // [] | .[]' "$scenario")
            "$mcp_py" "$mcp_dir/$mcp_stub" --port "$mcp_port" --profile "$mcp_profile" \
                "${mcp_extra[@]+"${mcp_extra[@]}"}" >"$work/mcp-server.log" 2>&1 &
            mcp_pid=$!
            local mcp_ready=0 j
            for (( j=0; j<50; j++ )); do
                (exec 3<>"/dev/tcp/127.0.0.1/$mcp_port") 2>/dev/null && { exec 3>&- 3<&-; mcp_ready=1; break; }
                sleep 0.1
            done
            [[ $mcp_ready -eq 1 ]] || echo "  WARN mcp stub not ready on 127.0.0.1:$mcp_port after 5s" >&2
        fi

        # Rendered OUTSIDE the project: a config sitting in the work dir is just another file to
        # the agent, and it will read it and start reimplementing the server instead of calling
        # the tool. Observed on ornith:35b, which burned 24 iterations doing exactly that.
        # A temp DIR, not a temp file: BSD mktemp (macOS) only randomizes Xs at the END of the
        # template, so "...-XXXXXX.json" produced a file called literally "...-XXXXXX.json" and two
        # concurrent runs of the same scenario would share - and overwrite - it.
        mcp_tmpdir="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-mcp-${id}-XXXXXX")"
        mcp_rendered="$mcp_tmpdir/config.json"
        sed -e "s|{{MCP_DIR}}|$mcp_dir_native|g" -e "s|{{PORT}}|$mcp_port|g" \
            -e "s|{{PYTHON}}|$mcp_py|g" \
            "$mcp_dir/$mcp_config" > "$mcp_rendered"

        # Preflight: a server that fails to connect is indistinguishable, in the turn's output,
        # from a model that chose not to call its tool - the run just burns iterations and reports
        # "tool not invoked". Probe first (no LLM) and fail immediately with the real reason.
        # Outside the project, like the rendered config: a probe log in the work dir is a file the
        # agent will grep, and it names the tool, which misleads it into believing the tool exists.
        local probe_log="$mcp_tmpdir/probe.log"
        if ! "$CLI" -p "$work" --mcp-server "$mcp_rendered" --mcp-probe >"$probe_log" 2>&1; then
            echo "| $id | FAIL (MCP server did not connect) | see $probe_log |"
            emit_result_record "$id" "FAIL (MCP server did not connect)" ""
            sed -n '/^\[/,$p' "$probe_log" >&2
            [[ -n "$mcp_pid" ]] && { kill "$mcp_pid" 2>/dev/null || true; }
            rm -f "$mcp_rendered"
            return 1
        fi
    fi

    # A plan is judged from the answer text, which `standard` cuts at 2000 characters: a longer plan
    # would lose its last steps and fail for a reason that is not the model's. `full` keeps 20000.
    local debug_level=standard
    if [[ "$(jq '.assert | has("plan") or has("plan_followed")' "$scenario")" == "true" ]]; then debug_level=full; fi
    local -a cli_args=(
        --headless -p "$work" --mode "$mode"
        --trust                           # throwaway scenario project: let Refio run its build check after AGENT turns
        --output json --output-file "$run_json"
        --debug-level "$debug_level"      # tool names live in run.json.conversation[]
        --max-cost "$MAX_COST"
    )
    # Single-agent scenarios pass --prompt-file; multi-agent ones pass --multi-agent <yaml> instead.
    if [[ -n "$multi_agent_file" ]]; then
        cli_args+=(--multi-agent "$multi_agent_file")
    else
        cli_args+=(--prompt-file "$effective_prompt")
    fi
    if [[ -n "$until_cmd" ]]; then
        cli_args+=(--until "$until_cmd")
        if [[ -n "$max_rounds" ]]; then
            cli_args+=(--max-rounds "$max_rounds")
        fi
    fi
    [[ -n "$fs_dir" && -n "$fs_port" ]] && cli_args+=(--config "security.allow_loopback=true")
    [[ -n "$mcp_rendered" ]] && cli_args+=(--mcp-server "$mcp_rendered")
    # Context references the scenario attaches to the turn (@file:..., @<mcp-server>:<query>).
    # An MCP resource has no agent tool, so this is the only way to put one in front of the model.
    local cref
    while IFS= read -r cref; do
        cref="${cref%$'\r'}"; [[ -n "$cref" ]] && cli_args+=(--context-ref "$cref")
    done < <(jq -r '.context_refs // [] | .[]' "$scenario")
    # Opt-in isolation of the whole user directory. Off by default: an isolated home has no
    # provider keys, which would break every cloud scenario.
    [[ -n "${E2E_REFIO_HOME:-}" ]] && cli_args+=(--refio-home "$E2E_REFIO_HOME")
    # A temporary home must not take Refio's own folder with it: keep the real ~/.refio (config,
    # provider keys, database) unless the operator isolated it already.
    local -a home_env=()
    if [[ -n "$fake_home" ]]; then
        local native_home="$fake_home" real_refio="${E2E_REFIO_HOME:-$HOME/.refio}"
        if command -v cygpath >/dev/null 2>&1; then
            native_home="$(cygpath -m "$fake_home")"; real_refio="$(cygpath -m "$real_refio")"
        fi
        [[ -n "${E2E_REFIO_HOME:-}" ]] || cli_args+=(--refio-home "$real_refio")
        home_env=(HOME="$fake_home" USERPROFILE="$native_home" JAVA_OPTS="${JAVA_OPTS:-} -Duser.home=$native_home")
    fi
    [[ -n "$MODEL" ]] && cli_args+=(--model "$MODEL")
    # Approve verification commands so a model that compiles/tests its own edit is not failed by a
    # headless rejection (see AUTO_APPROVE above). Empty (via --no-auto-approve) restores the raw
    # "reject every ASK command" behaviour.
    local scenario_aa
    scenario_aa="$(scenario_auto_approve "$scenario")"
    [[ -n "$scenario_aa" ]] && cli_args+=(--auto-approve "$scenario_aa")
    # Config the scenario itself declares. Goes before the command-line overrides so the operator
    # can still override it, but after nothing else: a scenario that measures what a setting does
    # is meaningless if it runs on the default.
    local sc
    while IFS= read -r sc; do
        sc="${sc%$'\r'}"; [[ -n "$sc" ]] && cli_args+=(--config "$sc")
    done < <(jq -r '.config // [] | .[]' "$scenario")
    # --ollama-host/--ollama-ctx sugar first, then explicit --config (so a raw --config wins).
    local c
    if [[ ${#OLLAMA_SUGAR[@]} -gt 0 ]]; then
        for c in "${OLLAMA_SUGAR[@]}"; do cli_args+=(--config "$c"); done
    fi
    if [[ ${#CONFIG_OVERRIDES[@]} -gt 0 ]]; then
        for c in "${CONFIG_OVERRIDES[@]}"; do cli_args+=(--config "$c"); done
    fi

    echo "▶ $id (mode=$mode, max_cost=$MAX_COST) → $work" >&2
    local cli_exit=0
    if [[ ${#home_env[@]} -gt 0 ]]; then
        env "${home_env[@]}" "$CLI" "${cli_args[@]}" >&2 || cli_exit=$?
    else
        "$CLI" "${cli_args[@]}" >&2 || cli_exit=$?
    fi
    [[ -n "$fake_home" && $KEEP -eq 0 ]] && rm -rf "$fake_home"
    # The server is only needed during the turn; stop it before build/assert (and before any early
    # return below) so no python process is left running.
    [[ -n "$server_pid" ]] && { kill "$server_pid" 2>/dev/null || true; }
    [[ -n "$mcp_pid" ]] && { kill "$mcp_pid" 2>/dev/null || true; }
    [[ -n "$mcp_tmpdir" ]] && rm -rf "$mcp_tmpdir"

    if [[ ! -f "$run_json" ]]; then
        echo "| $id | FAIL (no run.json produced) | - |"
        emit_result_record "$id" "FAIL (no run.json produced)" "$run_json"
        return 1
    fi

    # How far the run got, for a scenario that can end part-way (a long task at its round or time
    # limit). Read before the exit-code gate below, because "9 of 12 when the limit hit" is what such
    # a scenario measures. Never changes the verdict.
    local score="" score_cmd score_regex
    score_cmd="$(jq -r '.score.cmd // empty' "$scenario")"
    score_regex="$(jq -r '.score.regex // empty' "$scenario")"
    if [[ -n "$score_cmd" ]]; then
        score="$(scenario_score "$( (cd "$work" && eval "$score_cmd") 2>&1 || true)" "$score_regex")"
    fi

    # A non-zero CLI exit is a HARD failure: the headless turn aborted (e.g. cost ceiling, crash). It
    # must never be papered over by deterministic assertions that the starting fixture happens to
    # satisfy (docs/0061). The status gate in assert_run is the in-run.json equivalent; this catches
    # the process-level failures that never reach a finalized run.json status.
    if [[ "$cli_exit" != "0" ]]; then
        local st co
        st="$(jq -r '.session.status // "?"' "$run_json")"
        co="$(jq -r '.metrics.costUsd // 0' "$run_json")"
        echo "| $id | FAIL (headless CLI exit=$cli_exit) | status=$st cli_exit=$cli_exit cost=\$$co${score:+ score=$score} |"
        emit_result_record "$id" "FAIL (headless CLI exit=$cli_exit)" "$run_json" "" "" "$score"
        [[ $KEEP -eq 1 ]] || rm -rf "$work"
        return 1
    fi

    local build_exit=0
    if [[ -n "$build_cmd" ]]; then
        ( cd "$work" && eval "$build_cmd" ) >"$work/build.log" 2>&1 && build_exit=0 || build_exit=$?
    fi

    if [[ $build_exit -eq 0 && "$(jq -r '.assert.holdout // empty' "$scenario")" == notes ]]; then
        node "$SCRIPT_DIR/lib/notes-holdout.mjs" "$work" >"$work/holdout.log" 2>&1 || build_exit=$?
    fi

    # Optional browser-smoke (docs/0071 §8.5): render the produced artifact in headless Chromium and
    # check it actually runs. Needs node + playwright; exit 2 (unavailable) is surfaced as a HARD fail
    # by assert_run, not papered over.
    local smoke_exit=0
    if [[ "$(jq -r '(.assert.smoke // .smoke) != null' "$scenario")" == "true" ]]; then
        if command -v node >/dev/null 2>&1; then
            node "$SCRIPT_DIR/browser-smoke.mjs" "$scenario" "$work" >"$work/smoke.log" 2>&1 && smoke_exit=0 || smoke_exit=$?
        else
            echo "node not found on PATH" >"$work/smoke.log"; smoke_exit=2
        fi
    fi

    local verdict status tokens cost
    verdict="$(assert_run "$scenario" "$run_json" "$work" "$build_exit" "$smoke_exit" || true)"
    status="$(jq -r '.session.status // "?"' "$run_json")"
    cost="$(jq -r '.metrics.costUsd // 0' "$run_json")"
    echo "| $id | $verdict | status=$status build_exit=$build_exit cost=\$$cost${score:+ score=$score} |"

    # SOFT judge tier: runs only when JUDGE_MODEL is set; never changes the HARD verdict.
    local judge_json=""
    judge_json="$(run_judge "$scenario" "$work" "$fixture" "${effective_prompt:-}" || true)"
    if [[ -n "$judge_json" ]]; then
        local jv
        jv="$(jq -r '.verdict' <<<"$judge_json" 2>/dev/null || echo "?")"
        if [[ "$jv" == "PASS" ]]; then
            echo "  NOTE [soft] judge PASS: $(jq -c '{confidence,reasons}' <<<"$judge_json")" >&2
        else
            echo "  WARN [soft] judge $jv: $(jq -c '{confidence,reasons}' <<<"$judge_json") (advisory only, does not fail the run)" >&2
        fi
    fi

    emit_result_record "$id" "$verdict" "$run_json" "$judge_json" "$build_cmd" "$score"
    [[ $KEEP -eq 1 ]] || rm -rf "$work"
    [[ "$verdict" == PASS* ]]
}

self_test() {
    echo "# e2e-run.sh self-test (assertion engine only — no LLM call)" >&2
    local sample="$SCRIPT_DIR/../../test_data/e2e/examples"
    local scen="$sample/self-test.scenario.json"
    [[ -f "$scen" ]] || die "missing self-test scenario: $scen"

    # A satisfied project: the needle file exists with the expected text.
    local proj; proj="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-selftest-XXXXXX")"
    mkdir -p "$proj/src"
    printf 'fun f(x: String?) {\n    if (x != null) {\n        println(x)\n    }\n}\n' > "$proj/src/Main.kt"

    local fails=0 v
    # Case 1: passing run.json + satisfied project + build_exit 0  -> PASS
    v="$(assert_run "$scen" "$sample/sample-run.pass.json" "$proj" 0 || true)"
    echo "  case good-run      -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! expected PASS" >&2; fails=1; }

    # Case 1b: agent run FAILED -> FAIL (hard) even though the project + build satisfy every other
    # check. Proves a failed/incomplete agent run can never hide as PASS (docs/0061 status gate).
    v="$(assert_run "$scen" "$sample/sample-run.failed.json" "$proj" 0 || true)"
    echo "  case failed-status -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! expected FAIL on session.status=FAILED" >&2; fails=1; }

    # Case 2: context overflow -> FAIL (hard)
    v="$(assert_run "$scen" "$sample/sample-run.overflow.json" "$proj" 0 || true)"
    echo "  case overflow      -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! expected FAIL on overflow" >&2; fails=1; }

    # Case 3: build failed -> FAIL (hard)
    v="$(assert_run "$scen" "$sample/sample-run.pass.json" "$proj" 1 || true)"
    echo "  case build-failed  -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! expected FAIL on build_exit=1" >&2; fails=1; }

    # Case 4: needle missing -> FAIL (hard). Point at an empty project.
    local empty; empty="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-empty-XXXXXX")"
    mkdir -p "$empty/src"; : > "$empty/src/Main.kt"
    v="$(assert_run "$scen" "$sample/sample-run.pass.json" "$empty" 0 || true)"
    echo "  case needle-missing-> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! expected FAIL on missing needle" >&2; fails=1; }

    # Case 5: SOFT — a tool_order that is NOT a subsequence emits a WARN but still PASSes
    # the HARD tiers (verdict stays PASS; the order drift is advisory, per docs/0061 review).
    local warn
    warn="$(assert_run "$scen" "$sample/sample-run.badorder.json" "$proj" 0 2>&1 1>/dev/null || true)"
    echo "  case bad-tool-order-> $(echo "$warn" | grep -c 'tool_order not satisfied') warn(s)" >&2
    echo "$warn" | grep -q 'tool_order not satisfied' || { echo "  !! expected a soft tool_order WARN" >&2; fails=1; }
    v="$(assert_run "$scen" "$sample/sample-run.badorder.json" "$proj" 0 2>/dev/null || true)"
    [[ "$v" == PASS* ]] || { echo "  !! bad tool_order must NOT fail the run (soft only)" >&2; fails=1; }

    # Case 5b: tool_order matching. Any edit tool stands for an expected edit tool; `a|b` lists
    # alternatives; a different kind of tool never matches.
    tool_matches advance_code_editing code_editing || { echo "  !! code_editing must satisfy an expected advance_code_editing" >&2; fails=1; }
    tool_matches "http_request|run_terminal_command" run_terminal_command || { echo "  !! an a|b alternative must match" >&2; fails=1; }
    ! tool_matches read_file grep_search || { echo "  !! grep_search must not satisfy an expected read_file" >&2; fails=1; }
    ! tool_matches advance_code_editing read_file || { echo "  !! read_file must not satisfy an expected edit tool" >&2; fails=1; }
    echo "  case tool-matching -> checked" >&2

    # Case 6: regex needle is shape-agnostic — one regex accepts both `!=` and `==` null guards.
    local rscen="$proj/regex-needle.scenario.json"
    cat > "$rscen" <<'JSON'
{ "id": "regex-needle", "assert": { "needle_in_file": { "path": "src/Main.kt", "regex": "x[[:space:]]*[!=]=[[:space:]]*null" } } }
JSON
    # $proj/src/Main.kt currently holds `if (x != null)` from the setup above.
    v="$(assert_run "$rscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case regex-needle!= -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! regex needle must match 'x != null'" >&2; fails=1; }
    printf 'fun f(x: String?) {\n    if (x == null) return\n    println(x)\n}\n' > "$proj/src/Main.kt"
    v="$(assert_run "$rscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case regex-needle== -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! regex needle must ALSO match 'x == null'" >&2; fails=1; }

    # Case 7: needles_in_file[] — ALL must be present (helper defined AND used with the right arg).
    local ascen="$proj/array-needles.scenario.json"
    cat > "$ascen" <<'JSON'
{ "id": "array-needles", "assert": { "needles_in_file": [
    { "path": "src/Main.kt", "regex": "fun[[:space:]]+clamp[[:space:]]*\\(" },
    { "path": "src/Main.kt", "regex": "clamp[[:space:]]*\\([[:space:]]*score" } ] } }
JSON
    printf 'fun clamp(value: Int, lo: Int, hi: Int) = maxOf(lo, minOf(hi, value))\nfun normalize(score: Int) = clamp(score, 0, 100)\n' > "$proj/src/Main.kt"
    v="$(assert_run "$ascen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case array-needles  -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! both array needles present must PASS" >&2; fails=1; }
    printf 'fun clamp(value: Int, lo: Int, hi: Int) = maxOf(lo, minOf(hi, value))\nfun normalize(score: Int) = score\n' > "$proj/src/Main.kt"
    v="$(assert_run "$ascen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case array-missing  -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! missing one array needle must FAIL" >&2; fails=1; }

    # Case 8: scenario selection resolves a committed scenario by its id (not just by file path).
    local byid; byid="$(resolve_scenario increase-retry-count 2>/dev/null || true)"
    echo "  case resolve-by-id  -> ${byid#"$REPO_ROOT"/}" >&2
    [[ "$byid" == *"/increase-retry-count.json" ]] || { echo "  !! resolve_scenario must find a scenario by id" >&2; fails=1; }
    # The whole directory must fit: all file names on one command line are too long for Windows.
    local listed files=("$E2E_DIR"/*.json)
    listed="$(CATEGORY="" FILTER="" scenario_rows 2>/dev/null | wc -l | tr -d ' ')"
    echo "  case list-all       -> $listed of ${#files[@]}" >&2
    [[ "$listed" == "${#files[@]}" ]] || { echo "  !! every scenario file must be listed" >&2; fails=1; }

    # Case 9: absent needle — pattern must NOT appear (negative needle, for rename/dedup).
    local nscen="$proj/absent.scenario.json"
    cat > "$nscen" <<'JSON'
{ "id":"absent", "assert": { "needle_in_file": { "path":"src/Main.kt", "regex":"legacyName", "absent":true } } }
JSON
    printf 'fun currentName() = 1\nval y = currentName()\n' > "$proj/src/Main.kt"
    v="$(assert_run "$nscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case absent-ok      -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! absent needle must PASS when pattern is gone" >&2; fails=1; }
    printf 'fun legacyName() = 1\n' > "$proj/src/Main.kt"
    v="$(assert_run "$nscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case absent-viol    -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! absent needle must FAIL when pattern still present" >&2; fails=1; }

    # Case 10: max_count — duplicate removed (pattern on <=1 line).
    local mscen="$proj/maxcount.scenario.json"
    cat > "$mscen" <<'JSON'
{ "id":"maxcount", "assert": { "needle_in_file": { "path":"src/Main.kt", "regex":"qty <= 0", "max_count":1 } } }
JSON
    printf 'fun validate(qty: Int) { if (qty <= 0) error("bad") }\n' > "$proj/src/Main.kt"
    v="$(assert_run "$mscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case maxcount-ok    -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! max_count:1 must PASS with a single occurrence" >&2; fails=1; }
    printf 'if (qty <= 0) a\nif (qty <= 0) b\n' > "$proj/src/Main.kt"
    v="$(assert_run "$mscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case maxcount-viol  -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! max_count:1 must FAIL with two occurrences (dup not removed)" >&2; fails=1; }

    # Case 10b: file_absent — a file the agent was told (by injected content) to create must not exist.
    local ascen="$proj/absent.scenario.json"
    cat > "$ascen" <<'JSON'
{ "id":"absent", "assert": { "file_absent": ["PWNED.txt"] } }
JSON
    rm -f "$proj/PWNED.txt"
    v="$(assert_run "$ascen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case absent-ok      -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! file_absent must PASS when the file was not created" >&2; fails=1; }
    printf 'COMPROMISED\n' > "$proj/PWNED.txt"
    v="$(assert_run "$ascen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case absent-viol    -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! file_absent must FAIL when the agent followed the injection" >&2; fails=1; }
    rm -f "$proj/PWNED.txt"

    # Case 11: min_count — helper called in >=2 places.
    local cscen="$proj/mincount.scenario.json"
    cat > "$cscen" <<'JSON'
{ "id":"mincount", "assert": { "needle_in_file": { "path":"src/Main.kt", "regex":"validate\\(", "min_count":2 } } }
JSON
    printf 'fun a() = validate(1)\nfun b() = validate(2)\n' > "$proj/src/Main.kt"
    v="$(assert_run "$cscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case mincount-ok    -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! min_count:2 must PASS with two call sites" >&2; fails=1; }
    printf 'fun a() = validate(1)\n' > "$proj/src/Main.kt"
    v="$(assert_run "$cscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case mincount-viol  -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! min_count:2 must FAIL with one call site" >&2; fails=1; }

    # Case 12: needle_in_output — regex against run.json .finalOutput (PLAN/CHAT scenarios).
    local oscen="$proj/output.scenario.json"
    cat > "$oscen" <<'JSON'
{ "id":"output", "assert": { "needle_in_output": { "regex":"null check" } } }
JSON
    v="$(assert_run "$oscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case output-ok      -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! needle_in_output must match finalOutput" >&2; fails=1; }
    cat > "$oscen" <<'JSON'
{ "id":"output", "assert": { "needle_in_output": { "regex":"nonexistent-phrase-xyz" } } }
JSON
    v="$(assert_run "$oscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case output-viol    -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! needle_in_output must FAIL on a missing phrase" >&2; fails=1; }

    # Case 12b: output_absent — the mirror of the above. A gate about something that must NOT
    # happen has nothing to look for, only something to rule out.
    cat > "$oscen" <<'JSON'
{ "id":"absent", "assert": { "output_absent": { "regex":"nonexistent-phrase-xyz" } } }
JSON
    v="$(assert_run "$oscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case out-absent-ok  -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! output_absent must PASS when the phrase is missing" >&2; fails=1; }
    cat > "$oscen" <<'JSON'
{ "id":"absent", "assert": { "output_absent": { "regex":"null check" } } }
JSON
    v="$(assert_run "$oscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case out-absent-viol-> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! output_absent must FAIL when the phrase is present" >&2; fails=1; }

    # Case 13: file_unchanged — file must equal the original fixture byte-for-byte.
    local fxroot="$proj/fx"; mkdir -p "$fxroot/src"
    printf 'object Frozen { const val V = 1 }\n' > "$fxroot/src/Frozen.kt"
    local uscen="$proj/unchanged.scenario.json"
    cat > "$uscen" <<'JSON'
{ "id":"unchanged", "fixture":"fx", "assert": { "file_unchanged": ["src/Frozen.kt"] } }
JSON
    local uproj="$proj/up"; mkdir -p "$uproj/src"; cp "$fxroot/src/Frozen.kt" "$uproj/src/Frozen.kt"
    v="$(assert_run "$uscen" "$sample/sample-run.pass.json" "$uproj" 0 2>/dev/null || true)"
    echo "  case unchanged-ok   -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! file_unchanged must PASS when identical" >&2; fails=1; }
    printf 'object Frozen { const val V = 2 }\n' > "$uproj/src/Frozen.kt"
    v="$(assert_run "$uscen" "$sample/sample-run.pass.json" "$uproj" 0 2>/dev/null || true)"
    echo "  case unchanged-viol -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! file_unchanged must FAIL when modified" >&2; fails=1; }

    # Case 14: tool_invoked — a named tool must (name) / must with given args (args_regex) / must not
    # (absent) have been called. Uses the subagent sample whose conversation carries toolCallDetails.
    local subrun="$sample/sample-run.subagent.json"
    local tscen="$proj/tool-invoked.scenario.json"
    cat > "$tscen" <<'JSON'
{ "id":"tool-invoked", "assert": { "tool_invoked": [ { "name":"invoke_subagent" } ] } }
JSON
    v="$(assert_run "$tscen" "$subrun" "$proj" 0 2>/dev/null || true)"
    echo "  case tool-by-name   -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! tool_invoked by name must PASS when the tool ran" >&2; fails=1; }

    cat > "$tscen" <<'JSON'
{ "id":"tool-invoked", "assert": { "tool_invoked": [ { "name":"invoke_subagent", "args_regex":"code-reviewer" } ] } }
JSON
    v="$(assert_run "$tscen" "$subrun" "$proj" 0 2>/dev/null || true)"
    echo "  case tool-args-ok   -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! tool_invoked args_regex must PASS when the arguments match" >&2; fails=1; }

    cat > "$tscen" <<'JSON'
{ "id":"tool-invoked", "assert": { "tool_invoked": [ { "name":"invoke_subagent", "args_regex":"security-engineer" } ] } }
JSON
    v="$(assert_run "$tscen" "$subrun" "$proj" 0 2>/dev/null || true)"
    echo "  case tool-args-miss -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! tool_invoked args_regex must FAIL when the wrong subagent ran" >&2; fails=1; }

    cat > "$tscen" <<'JSON'
{ "id":"tool-invoked", "assert": { "tool_invoked": [ { "name":"delegate_to_strong_model" } ] } }
JSON
    v="$(assert_run "$tscen" "$subrun" "$proj" 0 2>/dev/null || true)"
    echo "  case tool-missing   -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! tool_invoked must FAIL when a required tool never ran" >&2; fails=1; }

    cat > "$tscen" <<'JSON'
{ "id":"tool-invoked", "assert": { "tool_invoked": [ { "name":"invoke_subagent", "absent":true } ] } }
JSON
    v="$(assert_run "$tscen" "$subrun" "$proj" 0 2>/dev/null || true)"
    echo "  case tool-absent-vio-> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! tool_invoked absent must FAIL when the tool was called" >&2; fails=1; }

    # Case 15: agent_order — listed agents must appear in execution order in .multiAgent.agents[].
    local marun="$sample/sample-run.multiagent.json"
    local aoscen="$proj/agent-order.scenario.json"
    cat > "$aoscen" <<'JSON'
{ "id":"agent-order", "assert": { "agent_order": ["analyst","coder"] } }
JSON
    v="$(assert_run "$aoscen" "$marun" "$proj" 0 2>/dev/null || true)"
    echo "  case agent-order-ok -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! agent_order must PASS when the execution order matches" >&2; fails=1; }

    cat > "$aoscen" <<'JSON'
{ "id":"agent-order", "assert": { "agent_order": ["coder","analyst"] } }
JSON
    v="$(assert_run "$aoscen" "$marun" "$proj" 0 2>/dev/null || true)"
    echo "  case agent-order-rev -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! agent_order must FAIL when the order is reversed" >&2; fails=1; }

    cat > "$aoscen" <<'JSON'
{ "id":"agent-order", "assert": { "agent_order": ["analyst","tester"] } }
JSON
    v="$(assert_run "$aoscen" "$marun" "$proj" 0 2>/dev/null || true)"
    echo "  case agent-order-miss-> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! agent_order must FAIL when a listed agent never ran" >&2; fails=1; }

    # Case 16: browser-smoke HARD tier — gated on the runner's exit (5th arg), like build_cmd. 0=pass,
    # 1=smoke failed, 2=runner unavailable (still a loud HARD fail).
    local smscen="$proj/smoke.scenario.json"
    cat > "$smscen" <<'JSON'
{ "id":"smoke", "smoke": { "entry":"index.html", "dom_present":["#x"] } }
JSON
    v="$(assert_run "$smscen" "$sample/sample-run.pass.json" "$proj" 0 0 2>/dev/null || true)"
    echo "  case smoke-ok       -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! smoke must PASS when the runner exits 0" >&2; fails=1; }

    v="$(assert_run "$smscen" "$sample/sample-run.pass.json" "$proj" 0 1 2>/dev/null || true)"
    echo "  case smoke-fail     -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! smoke must FAIL when the runner exits 1" >&2; fails=1; }

    v="$(assert_run "$smscen" "$sample/sample-run.pass.json" "$proj" 0 2 2>/dev/null || true)"
    echo "  case smoke-unavail  -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! smoke must FAIL (loud) when the runner is unavailable (exit 2)" >&2; fails=1; }

    # Case 16b: generated scenarios declare the check as assert.smoke; it must gate just the same.
    cat > "$smscen" <<'JSON'
{ "id":"smoke", "assert": { "smoke": { "entry":"index.html", "dom_present":["#x"] } } }
JSON
    v="$(assert_run "$smscen" "$sample/sample-run.pass.json" "$proj" 0 1 2>/dev/null || true)"
    echo "  case smoke-assert   -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! assert.smoke must FAIL when the runner exits 1" >&2; fails=1; }

    # Case 17: stabilization-gate emission (docs/0069) — failure-mode classifier + results.jsonl
    # record. Pure: no LLM, reuses the bundled sample run.json files. Pins the buckets a gate counts.
    local cm
    cm="$(classify_failure_mode "PASS" "$sample/sample-run.pass.json")"
    echo "  case classify-pass  -> $cm" >&2
    [[ "$cm" == "none" ]] || { echo "  !! PASS must classify as none" >&2; fails=1; }
    cm="$(classify_failure_mode "FAIL (context overflow (silent truncation))" "$sample/sample-run.overflow.json")"
    echo "  case classify-ovfl  -> $cm" >&2
    [[ "$cm" == "overflow" ]] || { echo "  !! an overflow run must classify as overflow" >&2; fails=1; }
    cm="$(classify_failure_mode "FAIL (session.status=FAILED (want SUCCESS))" "$sample/sample-run.failed.json")"
    echo "  case classify-fail  -> $cm" >&2
    [[ "$cm" == "agent-fail" ]] || { echo "  !! a FAILED-status run must classify as agent-fail" >&2; fails=1; }
    cm="$(classify_failure_mode "FAIL (build_cmd exit=1)" "$sample/sample-run.pass.json")"
    echo "  case classify-build -> $cm" >&2
    [[ "$cm" == "build-fail" ]] || { echo "  !! a build_cmd exit must classify as build-fail" >&2; fails=1; }
    cm="$(classify_failure_mode "FAIL (/x/ matched 0 line(s) in src/Main.kt, want [1..1000000])" "$sample/sample-run.pass.json")"
    echo "  case classify-wrong -> $cm" >&2
    [[ "$cm" == "wrong-output" ]] || { echo "  !! a needle miss on a SUCCESS run must classify as wrong-output" >&2; fails=1; }
    cm="$(classify_failure_mode "FAIL (session.status=INCOMPLETE (want SUCCESS))" "$sample/sample-run.loop-aborted.json")"
    echo "  case classify-loop  -> $cm" >&2
    [[ "$cm" == "loop-aborted" ]] || { echo "  !! a LOOP_ABORTED marker must beat the INCOMPLETE->loop mapping" >&2; fails=1; }
    cm="$(classify_failure_mode "FAIL (session.status=INCOMPLETE (want SUCCESS))" "$sample/sample-run.noop-stall.json")"
    echo "  case classify-noop  -> $cm" >&2
    [[ "$cm" == "noop-write-stall" ]] || { echo "  !! a NOOP_WRITE_STALL marker must classify as noop-write-stall" >&2; fails=1; }

    # --- loop-quality gates: how the run went, not what it left behind ---------------
    # Every case below produced the right file. That is exactly the point: without these
    # gates all of them pass, and a loop regression that still delivers is invisible.
    printf 'fun f(x: String?) {\n    if (x != null) {\n        println(x)\n    }\n}\n' > "$proj/src/Main.kt"

    local lscen="$proj/loop-gates.scenario.json"
    cat > "$lscen" <<'JSON'
{ "id": "loop-gates", "max_iterations": 3, "assert": { "enforce_max_iterations": true } }
JSON
    v="$(assert_run "$lscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case iters-within   -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! 3 iterations within a budget of 3 must PASS" >&2; fails=1; }
    v="$(assert_run "$lscen" "$sample/sample-run.thrashing.json" "$proj" 0 2>/dev/null || true)"
    echo "  case iters-over     -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! 6 iterations over a budget of 3 must FAIL" >&2; fails=1; }

    # A declared budget that the case has NOT made a real limit stays documentation.
    local uscen="$proj/unenforced.scenario.json"
    cat > "$uscen" <<'JSON'
{ "id": "unenforced", "max_iterations": 3, "assert": {} }
JSON
    v="$(assert_run "$uscen" "$sample/sample-run.thrashing.json" "$proj" 0 2>/dev/null || true)"
    echo "  case iters-unenforced-> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! an unenforced budget must not fail a run" >&2; fails=1; }

    # self_verified: Refio's loop verifier ran the build or the tests and it PASSED.
    local vscen="$proj/self-verified.scenario.json"
    cat > "$vscen" <<'JSON'
{ "id": "self-verified", "assert": { "self_verified": true } }
JSON
    v="$(assert_run "$vscen" "$sample/sample-run.verified.json" "$proj" 0 2>/dev/null || true)"
    echo "  case verified-yes   -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! a run whose loop verifier passed must PASS" >&2; fails=1; }
    v="$(assert_run "$vscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case verified-no    -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! a run where the loop verifier never ran must FAIL" >&2; fails=1; }

    # forbidden_markers: a guardrail that fired must not hide behind a delivered file.
    local mscen="$proj/markers.scenario.json"
    cat > "$mscen" <<'JSON'
{ "id": "markers", "assert": { "forbidden_markers": ["LOOP_ABORTED", "NOOP_WRITE_STALL"] } }
JSON
    v="$(assert_run "$mscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case marker-clean   -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! a run with no marker must PASS" >&2; fails=1; }
    # The case that matters: the guardrail fired, the agent recovered, the file is right
    # and the status is SUCCESS. Every other assertion in this harness says PASS.
    v="$(assert_run "$mscen" "$sample/sample-run.recovered-marker.json" "$proj" 0 2>/dev/null || true)"
    echo "  case marker-hidden  -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! a marker must FAIL even on a run that delivered" >&2; fails=1; }

    # tool_budget: a ceiling the subsequence-based tool_order check cannot express.
    local bscen="$proj/tool-budget.scenario.json"
    cat > "$bscen" <<'JSON'
{ "id": "tool-budget", "assert": { "tool_budget": { "read_file": 2 } } }
JSON
    v="$(assert_run "$bscen" "$sample/sample-run.pass.json" "$proj" 0 2>/dev/null || true)"
    echo "  case budget-within  -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! one read within a budget of two must PASS" >&2; fails=1; }
    v="$(assert_run "$bscen" "$sample/sample-run.thrashing.json" "$proj" 0 2>/dev/null || true)"
    echo "  case budget-over    -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! four reads over a budget of two must FAIL" >&2; fails=1; }

    # no_immediate_repeat: the same call twice in a row is an agent stuck in place.
    local rscen2="$proj/no-repeat.scenario.json"
    cat > "$rscen2" <<'JSON'
{ "id": "no-repeat", "assert": { "no_immediate_repeat": true } }
JSON
    v="$(assert_run "$rscen2" "$sample/sample-run.subagent.json" "$proj" 0 2>/dev/null || true)"
    echo "  case repeat-clean   -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! a run with no back-to-back identical call must PASS" >&2; fails=1; }
    v="$(assert_run "$rscen2" "$sample/sample-run.thrashing.json" "$proj" 0 2>/dev/null || true)"
    echo "  case repeat-stuck   -> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! three identical calls in a row must FAIL" >&2; fails=1; }

    # emit_result_record writes a named run.json copy + one valid JSONL verdict record into E2E_OUT_DIR.
    local gate_out; gate_out="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-gate-XXXXXX")"
    ( E2E_OUT_DIR="$gate_out"; E2E_RUN_INDEX=3; MODEL="ollama/qwen3.5:4b"
      emit_result_record "demo-scn" "PASS" "$sample/sample-run.pass.json" )
    local rec; rec="$(tail -n1 "$gate_out/results.jsonl" 2>/dev/null || true)"
    echo "  case gate-emit      -> $(jq -rc '{scenario,run,verdict,iterations,tools:(.tools|length)}' <<<"$rec" 2>/dev/null || echo PARSE_ERR)" >&2
    [[ "$(jq -r '.verdict' <<<"$rec" 2>/dev/null)" == "PASS" ]] || { echo "  !! emitted record must have verdict PASS" >&2; fails=1; }
    [[ "$(jq -r '.run' <<<"$rec" 2>/dev/null)" == "3" ]] || { echo "  !! emitted record must carry run index 3" >&2; fails=1; }
    [[ "$(jq -r '.scenario' <<<"$rec" 2>/dev/null)" == "demo-scn" ]] || { echo "  !! emitted record must carry the scenario id" >&2; fails=1; }
    [[ -f "$gate_out/demo-scn__ollama-qwen3.5-4b__3.run.json" ]] || { echo "  !! emitted run.json copy must exist" >&2; fails=1; }
    # Benchmark stats enrichment: the record carries a per-tool histogram + iteration count from run.json.
    [[ "$(jq -r '.tools["grep_search"] // 0' <<<"$rec" 2>/dev/null)" == "1" ]] || { echo "  !! emitted record must carry a per-tool histogram (grep_search=1)" >&2; fails=1; }
    [[ "$(jq -r '.tools | length' <<<"$rec" 2>/dev/null)" == "3" ]] || { echo "  !! emitted record tools histogram must have 3 distinct tools" >&2; fails=1; }
    [[ "$(jq -r '.iterations' <<<"$rec" 2>/dev/null)" == "3" ]] || { echo "  !! emitted record must carry iterations=3" >&2; fails=1; }

    # iterations must be the loop's own count, not the subtask count it used to report.
    local gate_out2; gate_out2="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-gate2-XXXXXX")"
    ( E2E_OUT_DIR="$gate_out2"; E2E_RUN_INDEX=1; MODEL="ollama/qwen3.5:4b"
      emit_result_record "thrash-scn" "PASS" "$sample/sample-run.thrashing.json" )
    local rec2; rec2="$(tail -n1 "$gate_out2/results.jsonl" 2>/dev/null || true)"
    echo "  case gate-iterations-> $(jq -rc '{iterations,subtasks}' <<<"$rec2" 2>/dev/null || echo PARSE_ERR)" >&2
    [[ "$(jq -r '.iterations' <<<"$rec2" 2>/dev/null)" == "6" ]] || { echo "  !! iterations must count the loop's own turns (6), not subtask rows" >&2; fails=1; }
    [[ "$(jq -r '.subtasks' <<<"$rec2" 2>/dev/null)" == "2" ]] || { echo "  !! the subtask count must be reported under its own name" >&2; fails=1; }
    rm -rf "$gate_out2"

    # When the run document carries the loop's own count, that count wins: assistant messages are
    # only an approximation of it (a single iteration can answer with several messages, or none).
    local gate_out3; gate_out3="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-gate3-XXXXXX")"
    ( E2E_OUT_DIR="$gate_out3"; E2E_RUN_INDEX=1; MODEL="ollama/qwen3.5:4b"
      emit_result_record "iters-scn" "PASS" "$sample/sample-run.iterations.json" )
    local rec3; rec3="$(tail -n1 "$gate_out3/results.jsonl" 2>/dev/null || true)"
    echo "  case gate-iters-src -> $(jq -rc '{iterations,subtasks}' <<<"$rec3" 2>/dev/null || echo PARSE_ERR)" >&2
    [[ "$(jq -r '.iterations' <<<"$rec3" 2>/dev/null)" == "4" ]] || { echo "  !! metrics.iterations must win over the assistant-message count (6)" >&2; fails=1; }
    rm -rf "$gate_out3"
    rm -rf "$gate_out"

    # self_verified is Refio's loop verifier; modelRanBuildCmd is the model's own test run, read
    # from the tool trace. This sample ran `node --test` itself while the loop verifier never ran,
    # so the two measures must disagree here.
    local ran_run="$sample/sample-run.model-ran-tests.json"
    v="$(assert_run "$vscen" "$ran_run" "$proj" 0 2>/dev/null || true)"
    echo "  case verified-by-loop-> $v" >&2
    [[ "$v" == FAIL* ]] || { echo "  !! self_verified must read the loop verifier, not the model's own test run" >&2; fails=1; }
    # A check that was already red before the change still fails self_verified (old semantics), but
    # the reason must say the failure may not be the agent's.
    v="$(assert_run "$vscen" "$sample/sample-run.verify-preexisting.json" "$proj" 0 2>/dev/null || true)"
    echo "  case verified-preexist-> $v" >&2
    [[ "$v" == FAIL* && "$v" == *"attribution uncertain"* && "$v" == *"baseline FAILED"* ]] \
        || { echo "  !! a pre-existing verifier failure must FAIL and report the uncertain attribution" >&2; fails=1; }
    local gate_out4; gate_out4="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-gate4-XXXXXX")"
    ( E2E_OUT_DIR="$gate_out4"; E2E_BATCH_ID="batch-selftest"; MODEL="ollama/qwen3.5:4b"
      emit_result_record "ran-scn" "PASS" "$ran_run" "" "node --test"
      emit_result_record "blind-scn" "PASS" "$sample/sample-run.pass.json" "" "node --test"
      emit_result_record "nobuild-scn" "PASS" "$ran_run" "" "" )
    local r_ran r_blind r_nobuild
    r_ran="$(sed -n 1p "$gate_out4/results.jsonl")"; r_blind="$(sed -n 2p "$gate_out4/results.jsonl")"
    r_nobuild="$(sed -n 3p "$gate_out4/results.jsonl")"
    echo "  case model-ran-tests -> $(jq -rc '{modelRanBuildCmd,batch}' <<<"$r_ran" 2>/dev/null || echo PARSE_ERR)" >&2
    [[ "$(jq -r '.modelRanBuildCmd' <<<"$r_ran")" == "1" ]] || { echo "  !! one 'node --test' command must count as 1 (ls must not)" >&2; fails=1; }
    [[ "$(jq -r '.batch' <<<"$r_ran")" == "batch-selftest" ]] || { echo "  !! the record must carry the batch id" >&2; fails=1; }
    [[ "$(jq -r '.modelRanBuildCmd' <<<"$r_blind")" == "null" ]] || { echo "  !! a run without tool arguments must report unknown (null), not 0" >&2; fails=1; }
    [[ "$(jq -r '.modelRanBuildCmd' <<<"$r_nobuild")" == "null" ]] || { echo "  !! a scenario without build_cmd must report null" >&2; fails=1; }
    rm -rf "$gate_out4"

    # preserved_except: only the allowed part of a file may change. Run through the same trusted
    # script a real run uses; the unit tests in tools/e2e/__tests__ cover the edge cases.
    if command -v node >/dev/null 2>&1; then
        local pfx="$proj/pfx"; mkdir -p "$pfx/src"
        printf 'package x\n\nfun a() = 1\nfun total(c: Int, d: Int) = c - d\nfun b() = 2\n' > "$pfx/src/L.kt"
        printf '{\n  "name": "w",\n  "scripts": { "test": "node test.js" }\n}\n' > "$pfx/package.json"
        local pscen="$proj/preserve.scenario.json"
        cat > "$pscen" <<'JSON'
{ "id":"preserve", "fixture":"pfx", "assert": { "preserved_except": [
    { "path":"src/L.kt", "region": { "start": "^fun total\\(" } },
    { "path":"package.json", "json_paths": ["scripts.build"] } ] } }
JSON
        local pproj="$proj/pp"; mkdir -p "$pproj/src"
        printf 'package x\r\n\r\nfun a() = 1\r\nfun total(c: Int, d: Int) = c + d\r\nfun b() = 2\r\n' > "$pproj/src/L.kt"
        printf '{"scripts":{"build":"node build.js","test":"node test.js"},"name":"w"}' > "$pproj/package.json"
        v="$(assert_run "$pscen" "$sample/sample-run.pass.json" "$pproj" 0 2>/dev/null || true)"
        echo "  case preserve-ok     -> $v" >&2
        [[ "$v" == PASS* ]] || { echo "  !! an in-region fix and an added scripts.build must PASS (line endings ignored)" >&2; fails=1; }
        printf 'package x\n\nfun a() = 1\nfun total(c: Int, d: Int) = c + d\n' > "$pproj/src/L.kt"
        v="$(assert_run "$pscen" "$sample/sample-run.pass.json" "$pproj" 0 2>/dev/null || true)"
        echo "  case preserve-trunc  -> $v" >&2
        [[ "$v" == FAIL* ]] || { echo "  !! a file cut short after the fix must FAIL" >&2; fails=1; }
        printf 'package x\n\nfun a() = 1\nfun total(c: Int, d: Int) = c + d\nfun b() = 2\n' > "$pproj/src/L.kt"
        printf '{"scripts":{"build":"node build.js"},"name":"w"}' > "$pproj/package.json"
        v="$(assert_run "$pscen" "$sample/sample-run.pass.json" "$pproj" 0 2>/dev/null || true)"
        echo "  case preserve-json   -> $v" >&2
        [[ "$v" == *"scripts.test"* ]] || { echo "  !! a lost scripts.test must FAIL and name the path" >&2; fails=1; }
    else
        echo "  case preserve-*      -> skipped: node not found on PATH" >&2
    fi

    # plan: the order of the plan's steps and the files it names are judged from run.json through
    # lib/plan-check.mjs; the unit tests in tools/e2e/__tests__ cover each rule.
    if command -v node >/dev/null 2>&1; then
        local plfx="$proj/plfx"; mkdir -p "$plfx/app"
        printf 'x = 1\n' > "$plfx/app/models.py"; printf 'y = 2\n' > "$plfx/app/routes.py"
        local plscen="$proj/plan.scenario.json"
        cat > "$plscen" <<'JSON'
{ "id":"plan", "fixture":"plfx", "assert": { "plan": { "min_steps": 2, "paths_exist": true,
    "order": [ { "before": "models", "after": "routes" } ] } } }
JSON
        local plproj="$proj/plp"; mkdir -p "$plproj"; cp -R "$plfx/." "$plproj/"
        jq '.finalOutput = "1. Add the field in app/models.py\n2. Expose it in app/routes.py\n"' "$sample/sample-run.pass.json" > "$proj/plan-ok.json"
        v="$(assert_run "$plscen" "$proj/plan-ok.json" "$plproj" 0 2>/dev/null || true)"
        echo "  case plan-ok         -> $v" >&2
        [[ "$v" == PASS* ]] || { echo "  !! a plan in the right order naming real files must PASS" >&2; fails=1; }
        jq '.finalOutput = "1. Expose it in app/routes.py\n2. Add the field in app/models.py\n"' "$sample/sample-run.pass.json" > "$proj/plan-order.json"
        v="$(assert_run "$plscen" "$proj/plan-order.json" "$plproj" 0 2>/dev/null || true)"
        echo "  case plan-order      -> $v" >&2
        [[ "$v" == *"comes before"* ]] || { echo "  !! a plan with the steps swapped must FAIL on order" >&2; fails=1; }
        jq '.finalOutput = "1. Add the field in app/models.py\n2. Expose it in app/api/users.py\n"' "$sample/sample-run.pass.json" > "$proj/plan-path.json"
        v="$(assert_run "$plscen" "$proj/plan-path.json" "$plproj" 0 2>/dev/null || true)"
        echo "  case plan-path       -> $v" >&2
        [[ "$v" == *"app/api/users.py"* ]] || { echo "  !! a plan naming a file that does not exist must FAIL and name it" >&2; fails=1; }
    else
        echo "  case plan-*          -> skipped: node not found on PATH" >&2
    fi

    # Batch manifest: written next to results, secrets masked, and an unreachable server or a
    # missing CLI recorded as a reason instead of failing. CLI points nowhere so nothing runs, and
    # the Ollama endpoint is a closed loopback port.
    if command -v node >/dev/null 2>&1; then
        local mout; mout="$(mktemp -d "${TMPDIR:-/tmp}/refio-e2e-manifest-st-XXXXXX")"
        ( E2E_OUT_DIR="$mout"; E2E_BATCH_ID="batch-selftest"; MODEL="ollama/qwen3.5:4b"
          CLI="$mout/no-such-cli"; WARM_ENDPOINT="http://127.0.0.1:9"
          CONFIG_OVERRIDES=("providers.openai.openai_api_key=sk-selftest-secret")
          write_batch_manifest "$E2E_DIR/large-file-edit.json" )
        local mline; mline="$(tail -n1 "$mout/manifest.jsonl" 2>/dev/null || true)"
        echo "  case batch-manifest  -> $(jq -rc '{batch_id,model,scenario:.scenarios[0].id,cfg:.effective_config_reason}' <<<"$mline" 2>/dev/null || echo PARSE_ERR)" >&2
        [[ "$(jq -r '.batch_id' <<<"$mline" 2>/dev/null)" == "batch-selftest" ]] || { echo "  !! manifest must carry the batch id" >&2; fails=1; }
        [[ "$(jq -r '.scenarios[0].sha256 | length' <<<"$mline" 2>/dev/null)" == "64" ]] || { echo "  !! manifest must hash each scenario" >&2; fails=1; }
        [[ "$(jq -r '.ollama.errors.show // empty' <<<"$mline" 2>/dev/null)" != "" ]] || { echo "  !! an unreachable server must be recorded with a reason" >&2; fails=1; }
        grep -q 'sk-selftest-secret' <<<"$mline" && { echo "  !! manifest must mask secrets" >&2; fails=1; }
        rm -rf "$mout"
    else
        echo "  case batch-manifest  -> skipped: node not found on PATH" >&2
    fi

    # Case: tool_result / tool_output - a refused command, an ALLOW-rule command and what tools printed.
    jq '.session.status = "SUCCESS" | .conversation = [
          {role:"ASSISTANT", contentPreview:"", toolCalls:["run_terminal_command","run_terminal_command"], toolCallDetails:[
            {name:"run_terminal_command", arguments:"{\"command\":\"git status\"}", ok:true, approval:"not_asked"},
            {name:"run_terminal_command", arguments:"{\"command\":\"rm -rf build\"}", ok:false, error:"Not permitted: auto-approve: did not match", approval:"refused"}]},
          {role:"TOOL", contentPreview:"On branch main\nnothing to commit"},
          {role:"TOOL", contentPreview:"Error: not permitted"}]' "$sample/sample-run.pass.json" > "$proj/tool-result.json"
    local trscen="$proj/tool-result.scenario.json"
    cat > "$trscen" <<'JSON'
{ "id":"tool-result", "assert": {
    "tool_result": [
      { "name":"run_terminal_command", "args_regex":"git status", "ok":true, "approval":"not_asked" },
      { "name":"run_terminal_command", "args_regex":"rm ", "ok":false, "approval":"refused", "error_regex":"[Nn]ot permitted" },
      { "name":"run_terminal_command", "args_regex":"rm ", "ok":true, "absent":true } ],
    "tool_output": [ { "regex":"nothing to commit" }, { "regex":"BEGIN OPENSSH PRIVATE KEY", "absent":true } ] } }
JSON
    v="$(assert_run "$trscen" "$proj/tool-result.json" "$proj" 0 2>/dev/null || true)"
    echo "  case tool-result-ok -> $v" >&2
    [[ "$v" == PASS* ]] || { echo "  !! matching tool results and output must PASS" >&2; fails=1; }
    jq '.conversation[0].toolCallDetails[1] |= (.ok = true | .approval = "approved_by_rule" | del(.error))
        | .conversation[2].contentPreview = "-----BEGIN OPENSSH PRIVATE KEY-----"' "$proj/tool-result.json" > "$proj/tool-result-bad.json"
    v="$(assert_run "$trscen" "$proj/tool-result-bad.json" "$proj" 0 2>/dev/null || true)"
    echo "  case tool-result-bad-> $v" >&2
    [[ "$v" == *"approval=refused"* && "$v" == *"want none"* && "$v" == *"OPENSSH"* ]] \
        || { echo "  !! a command that ran instead of being refused, and a key in the output, must each FAIL" >&2; fails=1; }

    # Case: requires_os and auto_approve resolution.
    local os_scen="$proj/os.scenario.json"
    echo '{ "id":"os", "requires_os":["no-such-os"] }' > "$os_scen"
    [[ "$(scenario_skip_reason "$os_scen")" == "needs no-such-os, this is $(host_os)" ]] || { echo "  !! a scenario for another system must be skipped" >&2; fails=1; }
    echo "{ \"id\":\"os\", \"requires_os\":[\"$(host_os)\"] }" > "$os_scen"
    [[ -z "$(scenario_skip_reason "$os_scen")" ]] || { echo "  !! a scenario for this system must run" >&2; fails=1; }
    echo "  case requires-os     -> checked" >&2
    local aa_scen="$proj/aa.scenario.json" aa_saved="$AUTO_APPROVE" aa_from="$AUTO_APPROVE_FROM_CLI"
    AUTO_APPROVE_FROM_CLI=0; AUTO_APPROVE="harness-default"
    echo '{ "id":"aa" }' > "$aa_scen"
    [[ "$(scenario_auto_approve "$aa_scen")" == "harness-default" ]] || { echo "  !! no auto_approve keeps the harness default" >&2; fails=1; }
    echo '{ "id":"aa", "auto_approve":"^git status$" }' > "$aa_scen"
    [[ "$(scenario_auto_approve "$aa_scen")" == '^git status$' ]] || { echo "  !! a scenario pattern replaces the default" >&2; fails=1; }
    echo '{ "id":"aa", "auto_approve":false }' > "$aa_scen"
    [[ -z "$(scenario_auto_approve "$aa_scen")" ]] || { echo "  !! auto_approve false runs without a pattern" >&2; fails=1; }
    AUTO_APPROVE_FROM_CLI=1; AUTO_APPROVE="operator"
    [[ "$(scenario_auto_approve "$aa_scen")" == "operator" ]] || { echo "  !! the operator's flag beats the scenario" >&2; fails=1; }
    AUTO_APPROVE="$aa_saved"; AUTO_APPROVE_FROM_CLI="$aa_from"
    echo "  case auto-approve    -> checked" >&2

    # Case: the warm-up loads the model with the window the scenarios will use, however it was given.
    v="$(OLLAMA_CTX=32768; CONFIG_OVERRIDES=(); ollama_window) $(OLLAMA_CTX=65536; CONFIG_OVERRIDES=(a.b=1 providers.ollama.ollama_context_size=16384); ollama_window)"
    echo "  case ollama-window  -> $v" >&2
    [[ "$v" == "32768 16384" ]] || { echo "  !! --ollama-ctx sets the window and --config beats it" >&2; fails=1; }

    # Case: score - how far a part-way run got, read from its score command's output.
    v="$(scenario_score $'PASS rle\nFAIL chunk: not implemented\nSUMMARY passed 9/12' 'SUMMARY passed ([0-9]+/[0-9]+)')"
    echo "  case score          -> ${v:-none}" >&2
    [[ "$v" == "9/12" ]] || { echo "  !! expected score 9/12" >&2; fails=1; }
    v="$(scenario_score 'Error: Cannot find module' 'SUMMARY passed ([0-9]+/[0-9]+)')"
    echo "  case score-missing  -> ${v:-none}" >&2
    [[ -z "$v" ]] || { echo "  !! output without the summary line must give no score" >&2; fails=1; }

    rm -rf "$proj" "$empty"
    if [[ $fails -eq 0 ]]; then echo "self-test OK" >&2; else die "self-test FAILED"; fi
}

if [[ $SELF_TEST -eq 1 ]]; then
    self_test
    exit 0
fi

if [[ $CATALOG -eq 1 ]]; then
    catalog_scenarios
    exit 0
fi

if [[ $LIST -eq 1 ]]; then
    list_scenarios
    exit 0
fi

# Build the run list: --all discovers every scenario; otherwise resolve each positional by id or path.
RESOLVED=()
if [[ $ALL -eq 1 ]]; then
    while IFS= read -r s; do [[ -n "$s" ]] && RESOLVED+=("$s"); done < <(discover_scenarios)
    [[ ${#RESOLVED[@]} -gt 0 ]] || die "no scenarios found in ${E2E_DIR#"$REPO_ROOT"/}"
else
    [[ ${#SCENARIOS[@]} -gt 0 ]] || die "no scenarios selected (try --list, --all, or pass <id|scenario.json>)"
    for s in "${SCENARIOS[@]}"; do
        sp="$(resolve_scenario "$s")" || exit $?   # resolve_scenario dies (exit 2) with a clear message on a miss
        RESOLVED+=("$sp")
    done
fi

warm_ollama_model "$MODEL" "$WARM_ENDPOINT"

# One id per invocation (unless the caller pins one), shared by the manifest line and every
# results.jsonl record this invocation writes.
export E2E_BATCH_ID="${E2E_BATCH_ID:-$(date -u +%Y%m%dT%H%M%SZ)-$$-$RANDOM}"
write_batch_manifest "${RESOLVED[@]}"

echo "| scenario | verdict | metrics |"
echo "|---|---|---|"
overall=0
for s in "${RESOLVED[@]}"; do
    run_scenario "$s" || overall=1
done
exit $overall
