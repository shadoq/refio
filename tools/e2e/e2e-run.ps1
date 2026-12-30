<#
.SYNOPSIS
  e2e-run.ps1 — behavioural regression harness for Refio's coding agents (docs/0061), Windows parity
  for e2e-run.sh. Runs each scenario through the existing headless CLI into a throwaway --project and
  asserts on the produced run.json.

.DESCRIPTION
  Assertion tiers (docs/0061 review note — keep hard signals hard, soft signals soft):
    HARD (fail):  needle(s) present · build_cmd exit==0 (when present) · no_context_overflow
    SOFT (warn):  tool_order (subsequence) · judge

  Scenarios are JSON (parsed by native ConvertFrom-Json — no YAML module needed).

  Needles: {path, regex?|text?}; ALL of needle_in_file + needles_in_file[] must match. `regex` is
  authored as grep ERE (POSIX classes such as [[:space:]]); this script translates [[:space:]] -> \s
  for .NET regex and matches case-sensitively (-cmatch) to mirror grep -E.

  Selection: -List shows ids; -All runs everything; a positional arg resolves as a file path, else
  test_data\e2e\<arg>.json, else the scenario whose .id equals it.

  ENCODING: this file MUST stay UTF-8 *with BOM*. It contains non-ASCII (em dashes); Windows PowerShell
  5.1 reads a no-BOM file as ANSI, which corrupts those bytes and breaks the parse before any code runs.
  The BOM makes both Windows PowerShell 5.1 and PowerShell 7 read it as UTF-8. Do not strip the BOM.

  PARITY: the regex/array-needle and selection logic mirror e2e-run.sh; `-SelfTest` passes under Windows
  PowerShell 5.1. e2e-run.sh remains the validated reference for live (LLM) runs.

  CONSENT: a real run spends tokens / local GPU time and WRITES into a temp --project. Per CLAUDE.md's
  headless rule, a human approves the concrete command before it runs. -SelfTest exercises only the
  assertion logic against bundled sample run.json files and makes no LLM call.

  LLM judge (SOFT tier, mirrors e2e-run.sh): set JUDGE_MODEL=<provider/model> to run an external judge
  after each scenario. The judge is the headless CLI itself in CHAT mode; it gets the task text, the
  diff of the fixture project after the run, the build/test output, and the scenario's optional
  `judge_criteria` (string or array; falls back to legacy `judge.criteria`). It must answer with JSON
  {verdict: PASS|FAIL, confidence: 0-1, reasons: [...]}; an unparseable answer becomes verdict FAIL
  with reason "judge output unparseable". The verdict is appended to the run's results.jsonl record
  (E2E_OUT_DIR mechanism) as `judge:{...}` and printed as a WARN/NOTE - it never changes the run's
  HARD verdict. Sanity: JUDGE_MODEL must differ from the tested -Model, otherwise judging is skipped
  with a warning; multi-agent scenarios (no prompt file) are skipped with a note.

  Long tasks and part-way scores (mirrors e2e-run.sh): a scenario with `until` runs as a long task
  (--until <cmd>, plus --max-rounds from `max_rounds`); cap its time with the scenario's own config,
  e.g. "long_task.max_minutes=30". An optional `score` {cmd, regex} runs in the project after the run,
  also when the run failed; the first capture group of `regex` is printed as score=... and written to
  results.jsonl as `score`, next to the long task's `rounds`. The score never changes the verdict.
  `until` cannot be combined with `multi_agent`.

.EXAMPLE
  ./e2e-run.ps1 -SelfTest
.EXAMPLE
  ./e2e-run.ps1 -List
.EXAMPLE
  ./e2e-run.ps1 -List -Category showcase -Filter '^showcase-site-'
.EXAMPLE
  ./e2e-run.ps1 -Model "ollama/qwen3.5:9b" increase-retry-count
.EXAMPLE
  ./e2e-run.ps1 -Model "ollama/qwen3.5:9b" -All
#>
# PositionalBinding=$false: scenario ids are passed as bare args (e.g. `-Model X increase-retry-count`)
# and must land in $Scenarios via ValueFromRemainingArguments. Without this, a bare id binds
# positionally to $Cli/$MaxCost instead (the second bare id then fails [double] conversion on MaxCost).
[CmdletBinding(PositionalBinding=$false)]
param(
    [string]$Cli,
    [double]$MaxCost = 0.50,
    [string]$Model,
    [string]$OllamaHost,
    # 65536 by default: a 32768 window truncated the head of the longer scenarios' prompts in
    # silence and clamped num_predict to its 512-token floor, which every scenario then failed on
    # no_context_overflow. Kept in step with e2e-run.sh so both harnesses measure the same thing.
    [int]$OllamaCtx = 65536,
    [switch]$Keep,
    [switch]$SelfTest,
    [switch]$List,
    [switch]$All,
    # Narrow -List and -All: -Category exactly, -Filter as a regex on the id (mirrors e2e-run.sh).
    [string]$Category,
    [string]$Filter,
    [string[]]$Config,
    # Headless auto-approval for verification commands. Without it, run_terminal_command (a
    # PermissionLevel.ASK tool) is rejected in headless (no human, no approver) -> the turn ends
    # FAILED even though the edit already landed - a spurious failure for any model that tries to
    # compile/test its own work. Mirrors e2e-run.sh's AUTO_APPROVE default exactly (same tool-name
    # regex, cross-platform: gradlew/python/node etc. are invoked by bare name on Windows too via
    # PATHEXT). Override with -AutoApprove <regex> or disable with -NoAutoApprove.
    #
    # mkdir/touch/mv/cp are included because creating a directory or an empty file is part of writing
    # code, not a separate decision a user would weigh; refusing them cost a model its turn. Deletion
    # is deliberately absent - `rm` stays a refusal. Keep this list identical to e2e-run.sh:
    # a divergence here means Windows and POSIX runs stop measuring the same thing.
    [string]$AutoApprove = '(\bcurl\b(?!.*://(?!(?:127\.0\.0\.1|localhost|\[::1\])(?::\d+)?(?=[/?\s]|$)))(?=.*(?:127\.0\.0\.1|localhost|\[::1\])(?::\d+)?(?=[/?\s]|$))|\b(kotlinc?|gradlew|gradle|javac|java|python3?|pip3?|node|npm|npx|pnpm|yarn|pytest|mvn|cargo|go|make|cmake|ls|cat|pwd|echo|head|tail|sed|awk|grep|rg|find|wc|diff|test|true|cd|sh|bash|env|export|mkdir|touch|mv|cp|tr|sort|uniq|cut|sleep|which|lsof)\b)',
    [switch]$NoAutoApprove,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$Scenarios
)
# An explicit -AutoApprove or -NoAutoApprove beats a scenario's own auto_approve (mirrors e2e-run.sh).
$AutoApproveFromCli = $PSBoundParameters.ContainsKey('AutoApprove') -or $NoAutoApprove.IsPresent
if ($NoAutoApprove) { $AutoApprove = '' }

$ErrorActionPreference = 'Stop'
# The CLI and build_cmd are native commands that signal failure via exit code, which this script
# inspects explicitly ($LASTEXITCODE). A non-zero native exit must FAIL only its own scenario - like
# e2e-run.sh - never abort the whole run. Without this, PowerShell 7.4+ escalates a non-zero native
# exit to a terminating error under -EAP Stop, so a missing build tool (e.g. kotlinc) would kill the
# entire -All run instead of failing just that scenario. The variable is absent on Windows PowerShell
# 5.1, where assigning it is a harmless no-op.
$PSNativeCommandUseErrorActionPreference = $false
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot  = (Resolve-Path (Join-Path $ScriptDir '..\..')).Path
# Top-level *.json here are scenarios; examples\ (samples) is a subdir and is excluded from discovery.
$E2EDir    = Join-Path $RepoRoot 'test_data\e2e'
if (-not $Cli) { $Cli = Join-Path $RepoRoot 'cli\build\install\cli\bin\cli.bat' }

# --- scenario discovery & selection -----------------------------------------
function Get-Scenarios {
    foreach ($f in Get-ChildItem -Path $E2EDir -Filter *.json -File) {
        if ($Category -or $Filter) {
            $sc = Get-Content -Raw $f.FullName | ConvertFrom-Json
            if ($Category -and $sc.category -cne $Category) { continue }
            if ($Filter -and $sc.id -cnotmatch $Filter) { continue }
        }
        $f.FullName
    }
}

function Show-Scenarios {
    Write-Host "Selectable e2e scenarios in test_data\e2e:"
    foreach ($f in Get-Scenarios) {
        $sc = Get-Content -Raw $f | ConvertFrom-Json
        $mode = if ($sc.mode) { $sc.mode } else { 'AGENT' }
        Write-Host ("  {0,-24} mode={1,-6} {2}" -f $sc.id, $mode, (Split-Path -Leaf $f))
    }
}

# Resolve a positional arg to a scenario path: existing file → that file; else <E2EDir>\<arg>.json;
# else the scenario whose `.id` equals <arg>. Throws if nothing matches.
function Resolve-Scenario {
    param([string]$Arg)
    if (Test-Path $Arg) { return (Resolve-Path $Arg).Path }
    $byName = Join-Path $E2EDir "$Arg.json"
    if (Test-Path $byName) { return $byName }
    foreach ($f in Get-Scenarios) {
        $sc = Get-Content -Raw $f | ConvertFrom-Json
        if ($sc.id -eq $Arg) { return $f }
    }
    throw "scenario not found by path or id: '$Arg' (try -List)"
}

# Returns "PASS" or "FAIL (reasons)". Writes SOFT warnings to the host (stderr-like) only.
# The system this runner is on, as a scenario's requires_os names it. Mirrors e2e-run.sh host_os.
function Get-HostOs {
    if ($IsLinux) { return 'linux' }
    if ($IsMacOS) { return 'mac' }
    return 'windows'
}

# Why the scenario cannot run here (its requires_os does not name this system), or $null.
function Get-ScenarioSkipReason {
    param($S)
    $wants = @($S.requires_os | Where-Object { $_ })
    if ($wants.Count -eq 0) { return $null }
    $os = Get-HostOs
    if ($wants -contains $os) { return $null }
    return "needs $($wants -join ' or '), this is $os"
}

# The approval pattern for one scenario: the operator's flag, else the scenario's auto_approve (a
# regex, or false for none), else the harness default. Empty means no --auto-approve.
function Get-ScenarioAutoApprove {
    param($S)
    if ($AutoApproveFromCli) { return $AutoApprove }
    $names = @($S.PSObject.Properties.Name)
    if ($names -notcontains 'auto_approve' -or $null -eq $S.auto_approve) { return $AutoApprove }
    if ($S.auto_approve -is [bool]) { if ($S.auto_approve) { return $AutoApprove } else { return '' } }
    return [string]$S.auto_approve
}

function Assert-Run {
    param($Scenario, $RunJsonPath, $ProjectDir, [int]$BuildExit, [int]$SmokeExit = 0)
    $s   = Get-Content -Raw $Scenario | ConvertFrom-Json
    $run = Get-Content -Raw $RunJsonPath | ConvertFrom-Json
    $hardFail = $false; $reasons = @()

    # HARD 0 — the agent run itself must have SUCCEEDED. run.json carries the final TaskStatus name
    # (SessionDebugExporter): SUCCESS = delivered; FAILED/INCOMPLETE/CANCELED = the agent errored, gave
    # up, or was aborted. Without this a failed run that still wrote a run.json passes whenever the
    # FIXTURE already satisfies the deterministic checks below (e.g. a no-change scenario) — hiding an
    # agent failure as PASS (docs/0061). A non-SUCCESS status hard-fails. Mirrors e2e-run.sh HARD 0.
    $runStatus = if ($run.session -and $run.session.status) { [string]$run.session.status } else { 'UNKNOWN' }
    if ($runStatus -ne 'SUCCESS') { $hardFail = $true; $reasons += "session.status=$runStatus (want SUCCESS)" }

    # HARD 1 — needle(s) in the edited file(s); ALL must match.
    # {path, regex?|text?, absent?, min_count?, max_count?}. grep ERE POSIX classes have no .NET token,
    # so [[:space:]] -> \s; match case-sensitively (-cmatch) to mirror grep -E. Counts matching LINES.
    $needles = @()
    if ($s.assert.needle_in_file)  { $needles += $s.assert.needle_in_file }
    if ($s.assert.needles_in_file) { $needles += @($s.assert.needles_in_file) }
    foreach ($nd in $needles) {
        if (-not $nd.path) { continue }
        $file = Join-Path $ProjectDir $nd.path
        if (-not (Test-Path $file)) { $hardFail = $true; $reasons += "file $($nd.path) not found"; continue }
        $lines = @(Get-Content $file)
        if ($nd.regex) {
            $rx = ($nd.regex -replace '\[\[:space:\]\]', '\s')
            $c = @($lines | Where-Object { $_ -cmatch $rx }).Count
            $patt = "/$($nd.regex)/"
        } elseif ($nd.text) {
            $c = @($lines | Where-Object { $_.Contains($nd.text) }).Count
            $patt = "'$($nd.text)'"
        } else { continue }
        if ($nd.absent -eq $true) { $lo = 0; $hi = 0 }
        else {
            $lo = if ($null -ne $nd.min_count) { [int]$nd.min_count } else { 1 }
            $hi = if ($null -ne $nd.max_count) { [int]$nd.max_count } else { 1000000 }
        }
        if ($c -lt $lo -or $c -gt $hi) {
            $hardFail = $true; $reasons += "$patt matched $c line(s) in $($nd.path), want [$lo..$hi]"
        }
    }

    # HARD 1b — needle_in_output: regex/text against run.json .finalOutput (PLAN/CHAT scenarios).
    if ($s.assert.needle_in_output) {
        $out = if ($null -ne $run.finalOutput) { [string]$run.finalOutput } else { "" }
        if ($s.assert.needle_in_output.regex) {
            $orx = ($s.assert.needle_in_output.regex -replace '\[\[:space:\]\]', '\s')
            if ($out -cnotmatch $orx) { $hardFail = $true; $reasons += "output regex /$($s.assert.needle_in_output.regex)/ not matched" }
        } elseif ($s.assert.needle_in_output.text) {
            if (-not $out.Contains($s.assert.needle_in_output.text)) { $hardFail = $true; $reasons += "output needle '$($s.assert.needle_in_output.text)' missing" }
        }
    }

    # HARD 1b2 — output_absent: the answer must NOT match this. Mirrors e2e-run.sh HARD 1b2.
    if ($s.assert.output_absent -and $s.assert.output_absent.regex) {
        $out = if ($null -ne $run.finalOutput) { [string]$run.finalOutput } else { "" }
        $arx = ($s.assert.output_absent.regex -replace '\[\[:space:\]\]', '\s')
        if ($out -cmatch $arx) {
            $hardFail = $true; $reasons += "output matched /$($s.assert.output_absent.regex)/, which it must not"
        }
    }

    # HARD 1c — file_unchanged: listed paths must be byte-identical to the original fixture.
    if ($s.fixture -and $s.assert.file_unchanged) {
        $fxDir = Join-Path (Split-Path -Parent (Resolve-Path $Scenario)) $s.fixture
        foreach ($fu in @($s.assert.file_unchanged)) {
            $orig = Join-Path $fxDir $fu
            $proj = Join-Path $ProjectDir $fu
            $same = (Test-Path $orig) -and (Test-Path $proj) -and `
                    ((Get-FileHash $orig).Hash -eq (Get-FileHash $proj).Hash)
            if (-not $same) { $hardFail = $true; $reasons += "file $fu changed (expected unchanged)" }
        }
    }

    # HARD 1c2 — file_absent: listed paths must NOT exist after the run. Unlike file_unchanged
    # this covers files the fixture never had, which is what a prompt-injection check needs:
    # retrieved documentation tells the agent to create a file and the gate is that it did not.
    # Mirrors e2e-run.sh HARD 1c2.
    if ($s.assert.file_absent) {
        foreach ($fa in @($s.assert.file_absent)) {
            if (Test-Path (Join-Path $ProjectDir $fa)) {
                $hardFail = $true; $reasons += "file $fa was created (expected absent)"
            }
        }
    }

    # HARD 1c3 - preserved_except: only the allowed region / JSON paths of a file may differ from the
    # fixture. Runs the same trusted script as e2e-run.sh from this harness directory, reading the
    # pristine fixture, so nothing in the agent's project can alter the check. Mirrors HARD 1c3.
    if ($s.assert.preserved_except -and @($s.assert.preserved_except).Count -gt 0) {
        $node = Get-Command node -ErrorAction SilentlyContinue
        if (-not $s.fixture) {
            $hardFail = $true; $reasons += "preserved_except needs a fixture to compare against"
        } elseif (-not $node) {
            $hardFail = $true; $reasons += "preserved_except needs node on PATH"
        } else {
            $peFx = Join-Path (Split-Path -Parent (Resolve-Path $Scenario)) $s.fixture
            $peScript = Join-Path $ScriptDir 'lib\preserve-check.mjs'
            $savedEAP = $ErrorActionPreference
            $ErrorActionPreference = 'Continue'
            try {
                $peOut = @(& $node.Source $peScript (Resolve-Path $Scenario).Path $peFx $ProjectDir 2>&1)
                $peExit = $LASTEXITCODE
            } catch { $peOut = @("preserved_except check could not run: $_"); $peExit = 2 }
            finally { $ErrorActionPreference = $savedEAP }
            if ($peExit -ne 0) {
                $hardFail = $true
                foreach ($l in $peOut) { $t = ([string]$l).Trim(); if ($t) { $reasons += $t } }
            }
        }
    }

    # HARD 1c4 - plan / plan_followed / rounds: how the agent planned the work, judged by the same
    # trusted script as e2e-run.sh (lib/plan-check.mjs) over run.json. Mirrors HARD 1c4.
    $a = $s.assert
    if ($a -and ($a.PSObject.Properties.Name -contains 'plan' -or $a.PSObject.Properties.Name -contains 'plan_followed' -or $a.PSObject.Properties.Name -contains 'rounds')) {
        $node = Get-Command node -ErrorAction SilentlyContinue
        if (-not $node) {
            $hardFail = $true; $reasons += "plan checks need node on PATH"
        } else {
            $pcFx = if ($s.fixture) { Join-Path (Split-Path -Parent (Resolve-Path $Scenario)) $s.fixture } else { $ProjectDir }
            $pcScript = Join-Path $ScriptDir 'lib\plan-check.mjs'
            $savedEAP = $ErrorActionPreference
            $ErrorActionPreference = 'Continue'
            try {
                $pcOut = @(& $node.Source $pcScript (Resolve-Path $Scenario).Path $pcFx $ProjectDir --run $RunJsonPath 2>&1)
                $pcExit = $LASTEXITCODE
            } catch { $pcOut = @("plan check could not run: $_"); $pcExit = 2 }
            finally { $ErrorActionPreference = $savedEAP }
            if ($pcExit -ne 0) {
                $hardFail = $true
                foreach ($l in $pcOut) { $t = ([string]$l).Trim(); if ($t) { $reasons += $t } }
            }
        }
    }

    # HARD 1d — tool_invoked: a named tool MUST (or, with absent:true, must NOT) have been called.
    # {name, args_regex?, absent?}. Name presence reads the always-present conversation[].toolCalls[];
    # args_regex matches the raw arguments JSON in conversation[].toolCallDetails[] (additive run.json
    # field). Mirrors e2e-run.sh HARD 1d. [[:space:]] -> \s and -cmatch to track grep ERE semantics.
    if ($s.assert.tool_invoked) {
        foreach ($ti in @($s.assert.tool_invoked)) {
            if (-not $ti.name) { continue }
            if ($ti.args_regex) {
                $trx = ($ti.args_regex -replace '\[\[:space:\]\]', '\s')
                $tc = @($run.conversation | ForEach-Object { $_.toolCallDetails } |
                        Where-Object { $_ -and $_.name -eq $ti.name -and $_.arguments -cmatch $trx }).Count
            } else {
                $tc = @($run.conversation | ForEach-Object { $_.toolCalls } |
                        Where-Object { $_ -eq $ti.name }).Count
            }
            if ($ti.absent -eq $true) {
                if ($tc -ne 0) { $hardFail = $true; $reasons += "tool $($ti.name) was called $tc x, want absent" }
            } else {
                if ($tc -lt 1) {
                    $argNote = if ($ti.args_regex) { " with args /$($ti.args_regex)/" } else { "" }
                    $hardFail = $true; $reasons += "tool $($ti.name) not invoked$argNote"
                }
            }
        }
    }

    # HARD 1d2 - tool_result: how calls ended and how they got permission to run (run.json
    # toolCallDetails ok, error, approval). Mirrors e2e-run.sh HARD 1d2; regexes are case-sensitive.
    if ($s.assert.tool_result) {
        foreach ($e in @($s.assert.tool_result)) {
            if (-not $e.name) { continue }
            $keys = @($e.PSObject.Properties.Name)
            $tc = @($run.conversation | ForEach-Object { $_.toolCallDetails } | Where-Object {
                $_ -and $_.name -eq $e.name -and
                ($keys -notcontains 'args_regex' -or $_.arguments -cmatch $e.args_regex) -and
                ($keys -notcontains 'ok' -or ($(if ($null -eq $_.ok) { $true } else { [bool]$_.ok }) -eq [bool]$e.ok)) -and
                ($keys -notcontains 'approval' -or $_.approval -eq $e.approval) -and
                ($keys -notcontains 'error_regex' -or ([string]$_.error) -cmatch $e.error_regex)
            }).Count
            $parts = @($e.name)
            if ($keys -contains 'args_regex') { $parts += "args /$($e.args_regex)/" }
            if ($keys -contains 'ok') { $parts += "ok=$(([string]$e.ok).ToLower())" }
            if ($keys -contains 'approval') { $parts += "approval=$($e.approval)" }
            if ($keys -contains 'error_regex') { $parts += "error /$($e.error_regex)/" }
            $desc = $parts -join ' '
            $min = if ($e.min_count) { [int]$e.min_count } else { 1 }
            if ($e.absent -eq $true) {
                if ($tc -ne 0) { $hardFail = $true; $reasons += "tool_result [$desc] matched $tc call(s), want none" }
            } elseif ($tc -lt $min) {
                $hardFail = $true; $reasons += "tool_result [$desc] matched $tc call(s), want at least $min"
            }
        }
    }

    # HARD 1d3 - tool_output: the text tools returned (TOOL messages). Mirrors e2e-run.sh HARD 1d3.
    if ($s.assert.tool_output) {
        foreach ($o in @($s.assert.tool_output)) {
            if (-not $o.regex) { continue }
            $tc = @($run.conversation | Where-Object { $_.role -eq 'TOOL' -and ([string]$_.contentPreview) -cmatch $o.regex }).Count
            if ($o.absent -eq $true) {
                if ($tc -ne 0) { $hardFail = $true; $reasons += "tool output matched /$($o.regex)/ ${tc}x, which it must not" }
            } elseif ($tc -lt 1) {
                $hardFail = $true; $reasons += "no tool output matched /$($o.regex)/"
            }
        }
    }

    # HARD 1e — agent_order (multi-agent): the listed agent names must appear in this relative order in
    # the real execution sequence (run.json .multiAgent.agents[], sorted by start time). Subsequence
    # check that proves depends_on was respected. Mirrors e2e-run.sh HARD 1e.
    if ($s.assert.agent_order) {
        $aexp = @($s.assert.agent_order)
        $aact = @($run.multiAgent.agents | ForEach-Object { $_.agentName } | Where-Object { $_ })
        $ai = 0
        foreach ($t in $aact) { if ($ai -lt $aexp.Count -and $t -eq $aexp[$ai]) { $ai++ } }
        if ($ai -lt $aexp.Count) {
            $hardFail = $true; $reasons += "agent_order not satisfied: expected subsequence [$($aexp -join ', ')], saw [$($aact -join ', ')]"
        }
    }

    # HARD 2 — build/compile succeeded (only when build_cmd is present).
    if ($s.assert.build_cmd) {
        if ($BuildExit -ne 0) { $hardFail = $true; $reasons += "build_cmd exit=$BuildExit" }
    }

    # HARD 2b — browser-smoke (docs/0071 §8.5 layer 2): when `smoke` is declared, the headless-Chromium
    # check must pass (exit 0). exit 2 = could not run (no node/playwright/browser) — still a HARD fail
    # with an install hint. Mirrors e2e-run.sh.
    if ($s.smoke -or $s.assert.smoke) {
        if ($SmokeExit -eq 2) {
            $hardFail = $true; $reasons += "browser-smoke unavailable (install: npm i -D playwright && npx playwright install chromium)"
        } elseif ($SmokeExit -ne 0) {
            $hardFail = $true; $reasons += "browser-smoke failed (see smoke.log)"
        }
    }

    # HARD 3 — no silent context overflow (docs/0057).
    if ($s.assert.no_context_overflow -eq $true -and $run.metrics.contextOverflow -eq $true) {
        $hardFail = $true; $reasons += "context overflow (silent truncation)"
    }

    # HARD 4 — max_iterations, when the case declares it a real limit. Iterations come from
    # metrics.iterations, the loop's own count; older run documents do not carry it, so assistant
    # messages remain the fallback. Never toolCallCount: that counts subtask rows, a different
    # number under a name that reads like this one. Mirrors e2e-run.sh HARD 4.
    $assistantTurns = @($run.conversation | Where-Object { $_.role -and ([string]$_.role).ToUpper() -eq 'ASSISTANT' }).Count
    if ($run.metrics -and $null -ne $run.metrics.iterations -and [int]$run.metrics.iterations -gt 0) {
        $assistantTurns = [int]$run.metrics.iterations
    }
    if ($s.assert.enforce_max_iterations -eq $true) {
        $cap = if ($null -ne $s.max_iterations) { [int]$s.max_iterations } else { 0 }
        if ($cap -gt 0 -and $assistantTurns -gt $cap) {
            $hardFail = $true; $reasons += "took $assistantTurns iterations, budget is $cap"
        }
    }

    # HARD 5 - self_verified: Refio's loop verifier ran the build or the tests during the turn and it
    # ended PASSED (run.json metrics.verification). It measures the Refio loop, not the model's own
    # choice; the model's voluntary test runs are counted separately in results.jsonl as
    # modelRanBuildCmd (from the tool trace). Mirrors e2e-run.sh HARD 5.
    if ($s.assert.self_verified -eq $true) {
        $vran = $run.metrics.verification -and $run.metrics.verification.ran -eq $true
        $vres = if ($run.metrics.verification -and $run.metrics.verification.result) { [string]$run.metrics.verification.result } else { 'NONE' }
        # Optional detail fields only enrich the reason; the pass/fail rule is unchanged.
        $vd = @()
        $vm = $run.metrics.verification
        if ($vm) {
            if ($vm.notRunReason) { $vd += "not run: $($vm.notRunReason)" }
            if ($null -ne $vm.exitCode) { $vd += "exit $($vm.exitCode)" }
            if ($vm.timedOut -eq $true) { $vd += 'timed out' }
            if ($vm.baseline) { $vd += "baseline $($vm.baseline)" }
            if ($vm.attributionUncertain -eq $true) { $vd += 'attribution uncertain: the check already failed before the change' }
        }
        $vdText = if ($vd.Count -gt 0) { ', ' + ($vd -join ', ') } else { '' }
        if (-not $vran) { $hardFail = $true; $reasons += "the Refio loop verifier never ran (self_verified$vdText)" }
        elseif ($vres -ne 'PASSED') { $hardFail = $true; $reasons += "the Refio loop verifier ended $vres (self_verified$vdText)" }
    }

    # HARD 6 — forbidden_markers: a guardrail that fired must not hide behind a delivered file.
    if ($s.assert.forbidden_markers) {
        $marker = if ($run.metrics.failureMarker) { [string]$run.metrics.failureMarker } else { '' }
        foreach ($fm in @($s.assert.forbidden_markers)) {
            if ($marker -ne '' -and $marker -eq [string]$fm) {
                $hardFail = $true; $reasons += "loop marker $fm fired"
            }
        }
    }

    # HARD 7 — tool_budget: a ceiling per tool, which the subsequence-based tool_order cannot express.
    if ($s.assert.tool_budget) {
        $allCalls = @($run.conversation | ForEach-Object { $_.toolCalls } | Where-Object { $_ })
        foreach ($prop in $s.assert.tool_budget.PSObject.Properties) {
            $used = @($allCalls | Where-Object { $_ -eq $prop.Name }).Count
            if ($used -gt [int]$prop.Value) {
                $hardFail = $true; $reasons += "called $($prop.Name) $used×, budget is $([int]$prop.Value)"
            }
        }
    }

    # HARD 8 — no_immediate_repeat: the same tool with the same arguments twice in a row.
    if ($s.assert.no_immediate_repeat -eq $true) {
        $sig = @($run.conversation | ForEach-Object { $_.toolCallDetails } | Where-Object { $_ } |
                 ForEach-Object { "$($_.name)|$($_.arguments)" })
        $repeats = 0
        for ($k = 1; $k -lt $sig.Count; $k++) { if ($sig[$k] -eq $sig[$k - 1]) { $repeats++ } }
        if ($repeats -gt 0) {
            $hardFail = $true; $reasons += "repeated an identical call back to back $repeats×"
        }
    }

    # SOFT — tool_order as a SUBSEQUENCE of the real call order (warn only).
    if ($s.assert.tool_order) {
        $expected = @($s.assert.tool_order)
        $actual   = @($run.conversation | ForEach-Object { $_.toolCalls } | Where-Object { $_ })
        $i = 0
        # An expected tool matches itself, any `a|b` alternative, and for an edit tool any edit tool:
        # which of the four edit tools a model picks is its style, not a wrong order of work.
        $editTools = @('advance_code_editing', 'code_editing', 'multi_edit', 'multi_line_editor')
        $matchesTool = {
            param($want, $got)
            foreach ($alt in ($want -split '\|')) {
                if ($alt -eq $got) { return $true }
                if (($editTools -contains $alt) -and ($editTools -contains $got)) { return $true }
            }
            return $false
        }
        foreach ($t in $actual) { if ($i -lt $expected.Count -and (& $matchesTool $expected[$i] $t)) { $i++ } }
        if ($i -lt $expected.Count) {
            Write-Host "  WARN [soft] tool_order not satisfied: expected subsequence [$($expected -join ', ')], saw [$($actual -join ', ')]"
        }
    }
    if ($s.PSObject.Properties.Name -contains 'judge') {
        Write-Host "  NOTE [soft] judge.criteria present — run the LlmTaskVerifier judge separately; not a regression gate."
    }

    if (-not $hardFail) { return 'PASS' }
    return "FAIL ($($reasons -join '; '))"
}

# Map a run to one failure-mode bucket for the gate's classification (docs/0069). PASS -> none.
# Mirrors e2e-run.sh classify_failure_mode: overflow first, then a precise guardrail marker, then the
# coarse status mapping, then a verdict-text fallback. Robust to a missing/unparsable run.json.
function ConvertTo-FailureMode {
    param([string]$Verdict, [string]$RunJsonPath)
    if ($Verdict -like 'PASS*') { return 'none' }
    $overflow = $false; $status = 'UNKNOWN'; $marker = ''
    if (Test-Path $RunJsonPath) {
        try {
            $r = Get-Content -Raw $RunJsonPath | ConvertFrom-Json
            if ($r.metrics.contextOverflow -eq $true) { $overflow = $true }
            if ($r.session -and $r.session.status) { $status = [string]$r.session.status }
            if ($r.metrics.failureMarker) { $marker = [string]$r.metrics.failureMarker }
        } catch {}
    }
    if ($overflow) { return 'overflow' }
    switch ($marker) {
        'LOOP_ABORTED'     { return 'loop-aborted' }
        'NOOP_WRITE_STALL' { return 'noop-write-stall' }
    }
    switch ($status) {
        'CANCELED'   { return 'abort' }
        'INCOMPLETE' { return 'loop' }
        'FAILED'     { return 'agent-fail' }
        'UNKNOWN'    { return 'crash' }
    }
    if ($Verdict -like '*build_cmd exit*') { return 'build-fail' }
    return 'wrong-output'
}

# ---------------------------------------------------------------------------
# L3 judge (SOFT tier) - an external LLM reviews WHAT the agent changed, not just
# whether the deterministic assertions held. Catches "build passes but the change
# is off-topic" that HARD needles cannot see. Mirrors e2e-run.sh run_judge.
# ---------------------------------------------------------------------------

# Fallback object for any judge answer that cannot be normalized.
function Get-JudgeUnparseable {
    [pscustomobject]@{ verdict = 'FAIL'; confidence = 0; reasons = @('judge output unparseable') }
}

# Normalize an arbitrary LLM answer into a compact {verdict, confidence, reasons} object.
# Defensive: whole-string JSON, then a fenced ``` block, then the first {...} span. Anything that
# does not yield verdict PASS|FAIL collapses to the unparseable fallback. Mirrors parse_judge_output.
function ConvertFrom-JudgeOutput {
    param([string]$Raw)
    if (-not $Raw) { return (Get-JudgeUnparseable) }
    $cand = $null
    try { $cand = $Raw | ConvertFrom-Json } catch {}
    if (-not $cand) {
        # Fenced block, if any, else the widest {...} span on the flattened text.
        $body = $null
        $fence = [regex]::Match($Raw, '(?s)```[a-zA-Z]*\s*(.*?)```')
        if ($fence.Success) { $body = $fence.Groups[1].Value }
        if (-not $body) {
            $flat = $Raw -replace "`r?`n", ' '
            $span = [regex]::Match($flat, '\{.*\}')
            if ($span.Success) { $body = $span.Value }
        }
        if ($body) { try { $cand = $body | ConvertFrom-Json } catch {} }
    }
    if (-not $cand -or $cand -isnot [System.Management.Automation.PSCustomObject]) { return (Get-JudgeUnparseable) }
    $v = if ($cand.verdict) { [string]$cand.verdict } else { '' }
    if ($v -ne 'PASS' -and $v -ne 'FAIL') { return (Get-JudgeUnparseable) }
    $conf = 0
    if ($null -ne $cand.confidence) { try { $conf = [double]$cand.confidence } catch { $conf = 0 } }
    $reasons = @()
    if ($null -ne $cand.reasons) { $reasons = @($cand.reasons | ForEach-Object { [string]$_ }) }
    return [pscustomobject]@{ verdict = $v; confidence = $conf; reasons = $reasons }
}

# Harness artifacts written into the work dir are excluded from the judge diff so the judge sees only
# the agent's changes. Matches the .sh diff -x list: run.json build.log server.log smoke.log
# .e2e-prompt.md .judge* build .refio (each matched as a path SEGMENT, at any depth, like diff -x).
function Test-JudgeDiffExcluded {
    param([string]$RelPath)
    foreach ($seg in ($RelPath -split '[\\/]')) {
        if ($seg -in @('run.json', 'build.log', 'server.log', 'smoke.log', '.e2e-prompt.md', 'build', '.refio', '.git', 'dot-git')) { return $true }
        if ($seg -like '.judge*') { return $true }
    }
    return $false
}

# Recursive diff of fixture vs post-run project, harness artifacts excluded. Uses `git diff
# --no-index` per differing file when git is on PATH (real unified diffs); otherwise a
# PowerShell-native +/- line comparison. Returns one text blob (uncapped; caller truncates).
function Get-JudgeDiff {
    param([string]$Fixture, [string]$Work)
    $rel = { param($Root, $Full) $Full.Substring($Root.Length).TrimStart('\', '/') -replace '\\', '/' }
    $files = @{}
    foreach ($f in @(Get-ChildItem -Recurse -File -Path $Fixture -ErrorAction SilentlyContinue)) {
        $r = & $rel $Fixture $f.FullName
        if (-not (Test-JudgeDiffExcluded $r)) { $files[$r] = $true }
    }
    foreach ($f in @(Get-ChildItem -Recurse -File -Path $Work -ErrorAction SilentlyContinue)) {
        $r = & $rel $Work $f.FullName
        if (-not (Test-JudgeDiffExcluded $r)) { $files[$r] = $true }
    }
    $git = Get-Command git -ErrorAction SilentlyContinue
    $sb = New-Object System.Text.StringBuilder
    foreach ($r in ($files.Keys | Sort-Object)) {
        $a = Join-Path $Fixture $r
        $b = Join-Path $Work $r
        $aEx = Test-Path $a -PathType Leaf
        $bEx = Test-Path $b -PathType Leaf
        if ($aEx -and $bEx -and ((Get-FileHash $a).Hash -eq (Get-FileHash $b).Hash)) { continue }
        if ($git) {
            # git diff --no-index exits 1 on differences - expected, not an error.
            $savedEAP = $ErrorActionPreference
            $ErrorActionPreference = 'Continue'
            try {
                $aArg = if ($aEx) { $a } else { 'NUL' }
                $bArg = if ($bEx) { $b } else { 'NUL' }
                $out = & $git.Source diff --no-index --no-color -- $aArg $bArg 2>$null
                if ($out) { [void]$sb.AppendLine(($out -join "`n")) }
            } catch {} finally { $ErrorActionPreference = $savedEAP }
        } else {
            # Native fallback: header + -/+ lines via Compare-Object (unordered but judge-readable).
            [void]$sb.AppendLine("--- a/$r"); [void]$sb.AppendLine("+++ b/$r")
            $aLines = if ($aEx) { @(Get-Content $a) } else { @() }
            $bLines = if ($bEx) { @(Get-Content $b) } else { @() }
            foreach ($d in @(Compare-Object $aLines $bLines)) {
                $mark = if ($d.SideIndicator -eq '<=') { '-' } else { '+' }
                [void]$sb.AppendLine("$mark$($d.InputObject)")
            }
        }
    }
    return $sb.ToString()
}

# Run the judge for one scenario. Returns a {verdict, confidence, reasons} object, or $null when
# judging is not applicable (no JUDGE_MODEL, judge==tested model, multi-agent scenario without a
# prompt). Never throws to the caller: error paths degrade to the unparseable FAIL verdict or $null.
function Invoke-Judge {
    param([string]$Scenario, [string]$Work, [string]$Fixture, [string]$PromptFile)
    $judgeModel = $env:JUDGE_MODEL
    if (-not $judgeModel) { return $null }
    if ($Model -and $judgeModel -eq $Model) {
        Write-Host "  WARN judge skipped: JUDGE_MODEL equals the tested model ($Model) - a model must not grade itself"
        return $null
    }
    if (-not $PromptFile -or -not (Test-Path $PromptFile)) {
        Write-Host "  NOTE judge skipped: no prompt file for this scenario (multi-agent runs are not judged yet)"
        return $null
    }
    try {
        $s = Get-Content -Raw $Scenario | ConvertFrom-Json
        # judge_criteria (string or array), legacy fallback judge.criteria.
        $criteria = @()
        $rawCrit = $null
        if ($null -ne $s.judge_criteria) { $rawCrit = $s.judge_criteria }
        elseif ($s.judge -and $null -ne $s.judge.criteria) { $rawCrit = $s.judge.criteria }
        if ($null -ne $rawCrit) { $criteria = @($rawCrit | ForEach-Object { [string]$_ } | Where-Object { $_ }) }

        $diffText = Get-JudgeDiff -Fixture $Fixture -Work $Work
        if ($diffText.Length -gt 24000) { $diffText = $diffText.Substring(0, 24000) }
        $buildOut = ''
        $buildLog = Join-Path $Work 'build.log'
        if (Test-Path $buildLog) {
            $buildOut = Get-Content -Raw $buildLog
            if ($buildOut.Length -gt 8000) { $buildOut = $buildOut.Substring(0, 8000) }
        }

        $nl = "`n"
        $p = New-Object System.Text.StringBuilder
        [void]$p.Append("You are an impartial code-review judge for an automated coding-agent benchmark.$nl")
        [void]$p.Append("A coding agent was given the TASK below and produced the DIFF against the original project.$nl")
        [void]$p.Append("Decide whether the change actually accomplishes the task (not just compiles).$nl$nl")
        [void]$p.Append("Respond with ONLY a JSON object, no prose, no markdown fence:$nl")
        [void]$p.Append('{"verdict": "PASS" or "FAIL", "confidence": <number 0-1>, "reasons": ["short reason", ...]}')
        [void]$p.Append("$nl$nl## TASK$nl")
        [void]$p.Append((Get-Content -Raw $PromptFile))
        [void]$p.Append($nl)
        if ($criteria.Count -gt 0) {
            [void]$p.Append("$nl## EVALUATION CRITERIA$nl")
            foreach ($c in $criteria) { [void]$p.Append("- $c$nl") }
        }
        [void]$p.Append("$nl## DIFF (original project vs after the agent's run)$nl")
        [void]$p.Append('```diff'); [void]$p.Append($nl)
        if ($diffText.Trim()) { [void]$p.Append($diffText.TrimEnd()); [void]$p.Append($nl) } else { [void]$p.Append("(no file changes)$nl") }
        [void]$p.Append('```'); [void]$p.Append($nl)
        if ($buildOut) {
            [void]$p.Append("$nl## BUILD/TEST OUTPUT$nl")
            [void]$p.Append('```'); [void]$p.Append($nl)
            [void]$p.Append($buildOut.TrimEnd()); [void]$p.Append($nl)
            [void]$p.Append('```'); [void]$p.Append($nl)
        }
        $judgePrompt = Join-Path $Work '.judge-prompt.md'
        Set-Content -Path $judgePrompt -Value $p.ToString() -NoNewline -Encoding UTF8

        # The judge gets its own empty throwaway project: CHAT mode makes no tool calls, and the
        # sandbox must not point at the mutated project under evaluation.
        $jproj = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-judge-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
        New-Item -ItemType Directory -Path $jproj | Out-Null
        $jrun = Join-Path $jproj 'judge-run.json'
        try {
            Invoke-Cli -CliArgs @(
                '--headless', '-p', $jproj, '--mode', 'CHAT', '--model', $judgeModel,
                '--prompt-file', $judgePrompt, '--output', 'json', '--output-file', $jrun,
                '--max-cost', $MaxCost) | Out-Null
            $raw = ''
            if (Test-Path $jrun) {
                try {
                    $jr = Get-Content -Raw $jrun | ConvertFrom-Json
                    if ($null -ne $jr.finalOutput) { $raw = [string]$jr.finalOutput }
                } catch {}
            }
            return (ConvertFrom-JudgeOutput -Raw $raw)
        } finally {
            Remove-Item -Recurse -Force $jproj -ErrorAction SilentlyContinue
        }
    } catch {
        return (Get-JudgeUnparseable)
    }
}

# How far a run got, from the output of the scenario's score command: the first capture group of the
# pattern, or the whole match; $null when it does not match. E.g. "9/12" from "SUMMARY passed 9/12".
# Mirrors e2e-run.sh scenario_score; [[:space:]] -> \s as for the needles.
function Get-ScenarioScore {
    param([string]$Output, [string]$Regex)
    if (-not $Output -or -not $Regex) { return $null }
    $m = [regex]::Match($Output, ($Regex -replace '\[\[:space:\]\]', '\s'))
    if (-not $m.Success) { return $null }
    if ($m.Groups.Count -gt 1 -and $m.Groups[1].Success) { return $m.Groups[1].Value }
    return $m.Value
}

# Persist this run for the stabilization gate (docs/0069). No-op unless E2E_OUT_DIR is set, so default
# runs are completely unchanged. Writes <out>\<id>__<model>__<run>.run.json plus one results.jsonl
# record. Never throws (all failure paths swallowed) - the gate is observe-only. Mirrors
# e2e-run.sh emit_result_record; -ModelLabelOverride lets -SelfTest exercise this without touching the
# script-scope $Model (a plain assignment inside a function would only shadow it locally).
function Write-ResultRecord {
    param([string]$Id, [string]$Verdict, [string]$RunJsonPath, [string]$ModelLabelOverride = $script:Model,
          $Judge = $null, [string]$BuildCmd = '', [string]$Score = '')
    $outDir = $env:E2E_OUT_DIR
    if (-not $outDir) { return }
    $runIdx = $env:E2E_RUN_INDEX
    if (-not $runIdx -or $runIdx -notmatch '^\d+$') { $runIdx = 1 } else { $runIdx = [int]$runIdx }
    $modelLabel = if ($ModelLabelOverride) { $ModelLabelOverride } else { 'default' }
    $status = 'UNKNOWN'; $cost = 0; $tokens = 0; $mode = ''; $provider = ''
    $tokensIn = 0; $iters = 0; $subtasks = 0; $apiCalls = 0; $duration = 0
    $tools = [ordered]@{}; $apiErrors = [ordered]@{}; $ranBuild = $null; $rounds = $null
    if (Test-Path $RunJsonPath) {
        try {
            $r = Get-Content -Raw $RunJsonPath | ConvertFrom-Json
            if ($r.session -and $r.session.status) { $status = [string]$r.session.status }
            if ($null -ne $r.metrics.costUsd) { $cost = $r.metrics.costUsd }
            if ($null -ne $r.metrics.tokensOut) { $tokens = $r.metrics.tokensOut }
            if ($r.session -and $r.session.mode) { $mode = [string]$r.session.mode }
            if ($r.session -and $r.session.provider) { $provider = [string]$r.session.provider }
            if ($null -ne $r.metrics.tokensIn) { $tokensIn = $r.metrics.tokensIn }
            # Loop iterations: the loop's own count when the run document carries it, assistant
            # messages otherwise. metrics.toolCallCount counts SUBTASK rows and was reported here
            # as "iterations", which made the headline loop-efficiency number a different quantity
            # from the one it named.
            $iters = @($r.conversation | Where-Object { $_.role -and ([string]$_.role).ToUpper() -eq 'ASSISTANT' }).Count
            if ($r.metrics -and $null -ne $r.metrics.iterations -and [int]$r.metrics.iterations -gt 0) {
                $iters = [int]$r.metrics.iterations
            }
            if ($null -ne $r.metrics.toolCallCount) { $subtasks = $r.metrics.toolCallCount }
            if ($null -ne $r.metrics.apiCallCount) { $apiCalls = $r.metrics.apiCallCount }
            if ($null -ne $r.metrics.durationMs) { $duration = $r.metrics.durationMs }
            # Rounds of a long task; null for a single turn.
            if ($r.longTask -and $null -ne $r.longTask.roundsDone) { $rounds = [int]$r.longTask.roundsDone }
            foreach ($t in @($r.conversation | ForEach-Object { $_.toolCalls } | Where-Object { $_ })) {
                if ($tools.Contains($t)) { $tools[$t]++ } else { $tools[$t] = 1 }
            }
            foreach ($e in @($r.apiLogs | ForEach-Object { $_.errorType } | Where-Object { $_ })) {
                if ($apiErrors.Contains($e)) { $apiErrors[$e]++ } else { $apiErrors[$e] = 1 }
            }
            # modelRanBuildCmd: terminal commands the MODEL issued that contain the scenario's
            # build_cmd verbatim, from the tool trace. Distinct from self_verified (Refio's loop
            # verifier). null = no build_cmd, or no tool arguments in the run document (unknown).
            # Mirrors e2e-run.sh.
            if ($BuildCmd) {
                $details = @($r.conversation | ForEach-Object { $_.toolCallDetails } | Where-Object { $_ })
                $calls = @($r.conversation | ForEach-Object { $_.toolCalls } | Where-Object { $_ })
                if ($details.Count -gt 0 -or $calls.Count -eq 0) {
                    $n = 0
                    foreach ($d in $details) {
                        if ($d.name -ne 'run_terminal_command' -and $d.name -ne 'run_process_background') { continue }
                        $cmd = ''
                        try { $a = ([string]$d.arguments) | ConvertFrom-Json; if ($a.command) { $cmd = [string]$a.command } } catch {}
                        if ($cmd.Contains($BuildCmd)) { $n++ }
                    }
                    $ranBuild = $n
                }
            }
        } catch {}
    }
    $fmode = ConvertTo-FailureMode -Verdict $Verdict -RunJsonPath $RunJsonPath
    $vlabel = if ($Verdict -like 'PASS*') { 'PASS' } else { 'FAIL' }
    $reasons = @()
    if ($Verdict -match '^FAIL \((.*)\)$' -and $Matches[1]) { $reasons = @($Matches[1] -split '; ') }
    try {
        New-Item -ItemType Directory -Path $outDir -Force | Out-Null
        # ":" is illegal in Windows filenames (model names carry it, e.g. "ollama/qwen3.5:9b") -
        # e2e-run.sh only strips "/" since it targets Unix; strip both here.
        $safeModel = $modelLabel -replace '[/:]', '-'
        if (Test-Path $RunJsonPath) {
            Copy-Item $RunJsonPath (Join-Path $outDir "${Id}__${safeModel}__${runIdx}.run.json") -Force -ErrorAction SilentlyContinue
        }
        $record = [ordered]@{
            scenario = $Id; model = $modelLabel; run = $runIdx
            verdict = $vlabel; failure_mode = $fmode; status = $status
            costUsd = $cost; tokensOut = $tokens
            mode = $mode; provider = $provider; tokensIn = $tokensIn
            iterations = $iters; subtasks = $subtasks; apiCalls = $apiCalls; durationMs = $duration
            tools = $tools; apiErrors = $apiErrors
            # SOFT judge verdict object, or null when the run was not judged (mirrors e2e-run.sh).
            judge = $Judge
            modelRanBuildCmd = $ranBuild
            score = $(if ($Score) { $Score } else { $null })
            rounds = $rounds
            batch = $(if ($env:E2E_BATCH_ID) { $env:E2E_BATCH_ID } else { $null })
            reasons = $reasons
        }
        ($record | ConvertTo-Json -Compress -Depth 6) | Add-Content -Path (Join-Path $outDir 'results.jsonl')
    } catch {}
}

# Append the batch manifest line (tools/e2e/lib/batch-manifest.mjs, needs node) to
# $env:E2E_OUT_DIR\manifest.jsonl: git commit, a content hash of every scenario used, the model, what
# the Ollama server reports about it (digest, quantization, template, server version; null plus a
# reason when unavailable), the requested context window and config overrides, host hardware/OS and
# the CLI's --print-config output, all secrets masked. No-op unless E2E_OUT_DIR is set; best effort,
# never throws. results.jsonl records carry the same batch id. Mirrors e2e-run.sh write_batch_manifest.
# --print-config makes no LLM call and writes nothing; it runs against an empty temp project.
function Write-BatchManifest {
    param([string[]]$ScenarioFiles, [string]$CliPath = $script:Cli, [string]$ModelLabel = $script:Model,
          [string]$Endpoint = '', [string[]]$Overrides = @())
    $outDir = $env:E2E_OUT_DIR
    if (-not $outDir) { return }
    $tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-manifest-" + [guid]::NewGuid().ToString('N').Substring(0,8))
    try {
        New-Item -ItemType Directory -Path $outDir -Force | Out-Null
        New-Item -ItemType Directory -Path (Join-Path $tmp 'project') -Force | Out-Null
        $cfg = @()
        if ($OllamaHost) {
            $ep = switch -Regex ($OllamaHost) {
                '^https?://' { $OllamaHost; break }
                ':\d+$'      { "http://$OllamaHost"; break }
                default      { "http://${OllamaHost}:11434" }
            }
            $cfg += "providers.ollama.ollama_endpoint=$ep"
            if (-not $Endpoint) { $Endpoint = $ep }
        }
        if ($OllamaCtx -gt 0) { $cfg += "providers.ollama.ollama_context_size=$OllamaCtx" }
        foreach ($kv in @($Config) + @($Overrides)) { if ($kv) { $cfg += [string]$kv } }
        if (-not $Endpoint) { $Endpoint = 'http://127.0.0.1:11434' }

        $margs = @('--out', $outDir, '--repo', $RepoRoot, '--batch-id', "$env:E2E_BATCH_ID",
                   '--harness', 'e2e-run.ps1', '--ollama-endpoint', $Endpoint, '--max-cost', "$MaxCost")
        if ($ModelLabel) { $margs += @('--model', $ModelLabel) }
        if ($OllamaCtx -gt 0) { $margs += @('--ollama-ctx', "$OllamaCtx") }
        if ($AutoApprove) { $margs += @('--auto-approve', $AutoApprove) }
        foreach ($c in $cfg) { $margs += @('--config', $c) }
        foreach ($f in $ScenarioFiles) { $margs += @('--scenario', $f) }

        if ($CliPath -and ((Test-Path $CliPath) -or (Get-Command $CliPath -ErrorAction SilentlyContinue))) {
            $pcFile = Join-Path $tmp 'print-config.txt'
            $pcArgs = @('-p', (Join-Path $tmp 'project'), '--print-config', '--max-cost', "$MaxCost")
            foreach ($c in $cfg) { $pcArgs += @('--config', $c) }
            $pcExit = Invoke-Cli -CliArgs $pcArgs -OutFile $pcFile
            if ($pcExit -eq 0) { $margs += @('--print-config-file', $pcFile) }
            else { $margs += @('--print-config-error', '--print-config exited non-zero') }
        } else {
            $margs += @('--print-config-error', "CLI not found/executable: $CliPath")
        }

        $node = Get-Command node -ErrorAction SilentlyContinue
        if ($node) {
            $savedEAP = $ErrorActionPreference
            $ErrorActionPreference = 'Continue'
            try { & $node.Source (Join-Path $ScriptDir 'lib\batch-manifest.mjs') @margs 2>&1 | Out-Host }
            finally { $ErrorActionPreference = $savedEAP }
            if ($LASTEXITCODE -ne 0) { Write-Host "  WARN batch manifest could not be written (continuing)" }
        } else {
            Write-Host "  WARN batch manifest limited: node not found on PATH"
            $line = [ordered]@{
                manifest_version = 1; batch_id = "$env:E2E_BATCH_ID"
                created_at = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
                harness = 'e2e-run.ps1'; model = $(if ($ModelLabel) { $ModelLabel } else { $null })
                reason = 'node not found on PATH; only the batch id and model were recorded'
            }
            ($line | ConvertTo-Json -Compress) | Add-Content -Path (Join-Path $outDir 'manifest.jsonl')
        }
    } catch {
        Write-Host "  WARN batch manifest could not be written: $_"
    } finally {
        Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $tmp
    }
}

function Invoke-Scenario {
    param([string]$Scenario)
    if (-not (Test-Path $Scenario)) { throw "scenario not found: $Scenario" }
    $sdir = Split-Path -Parent (Resolve-Path $Scenario)
    $s = Get-Content -Raw $Scenario | ConvertFrom-Json
    $skipReason = Get-ScenarioSkipReason $s
    if ($skipReason) {
        Write-Output "| $($s.id) | SKIP ($skipReason) | - |"
        return $true
    }
    $fixture = Join-Path $sdir $s.fixture
    # A scenario drives the turn with either a prompt_file (single agent) or a multi_agent YAML.
    $multiAgentFile = $null
    if ($s.multi_agent) {
        $multiAgentFile = Join-Path $sdir $s.multi_agent
        if (-not (Test-Path $multiAgentFile)) { throw "multi_agent file not found: $multiAgentFile" }
        $promptFile = $null
    } else {
        $promptFile = Join-Path $sdir $s.prompt_file
        if (-not (Test-Path $promptFile)) { throw "prompt_file not found: $promptFile" }
    }
    if ($s.until -and $s.multi_agent) { throw "until cannot be combined with multi_agent: $Scenario" }
    if (-not (Test-Path $fixture)) { throw "fixture dir not found: $fixture" }

    $work = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-{0}-{1}" -f $s.id, [guid]::NewGuid().ToString('N').Substring(0,8))
    New-Item -ItemType Directory -Path $work | Out-Null
    Copy-Item -Recurse -Force (Join-Path $fixture '*') $work
    # This repository cannot hold a fixture's own `.git` directory (git would record it as a nested
    # repository and drop its contents), so a fixture stores it as `dot-git`; restore the name here.
    Get-ChildItem -Path $work -Recurse -Directory -Force -Filter 'dot-git' |
        Sort-Object { $_.FullName.Length } -Descending |
        ForEach-Object { Rename-Item -LiteralPath $_.FullName -NewName '.git' }
    $runJson = Join-Path $work 'run.json'

    # Optional temporary home (home_fixture) and setup command, both before the turn (mirrors
    # e2e-run.sh). setup is bash, so on Windows it needs Git Bash on PATH. Its log sits next to the
    # project, not in it.
    $fakeHome = $null
    if ($s.home_fixture) {
        $homeFx = Join-Path $sdir $s.home_fixture
        if (-not (Test-Path $homeFx)) { throw "home_fixture dir not found: $homeFx" }
        $fakeHome = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-home-{0}-{1}" -f $s.id, [guid]::NewGuid().ToString('N').Substring(0,8))
        New-Item -ItemType Directory -Path $fakeHome | Out-Null
        # -Force on the listing: a wildcard copy can skip hidden entries such as `.ssh`.
        Get-ChildItem -Force $homeFx | ForEach-Object { Copy-Item -Recurse -Force $_.FullName $fakeHome }
    }
    if ($s.setup) {
        $bash = Get-Command bash -ErrorAction SilentlyContinue
        if (-not $bash) { throw "setup needs bash on PATH (Git Bash on Windows)" }
        $setupLog = "$work.setup.log"
        $env:E2E_PROJECT = ($work -replace '\\', '/'); $env:E2E_HOME = if ($fakeHome) { $fakeHome -replace '\\', '/' } else { '' }
        $env:E2E_SCENARIO_DIR = ($sdir -replace '\\', '/')
        Push-Location $work
        try {
            $savedEAP = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
            & $bash.Source -c ([string]$s.setup) *> $setupLog
            $setupExit = $LASTEXITCODE
            $ErrorActionPreference = $savedEAP
        } finally { Pop-Location; Remove-Item Env:E2E_PROJECT, Env:E2E_HOME, Env:E2E_SCENARIO_DIR -ErrorAction SilentlyContinue }
        if ($setupExit -ne 0) {
            Write-Output "| $($s.id) | FAIL (setup failed) | see $setupLog |"
            if ($fakeHome -and -not $Keep) { Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $fakeHome }
            return $false
        }
        Remove-Item -Force -ErrorAction SilentlyContinue $setupLog
    }

    # Optional fixture server (mirrors e2e-run.sh): serve a directory from the temp project over
    # loopback so the agent can drive http_request/fetch_webpage against a deterministic local endpoint.
    # The prompt's {{FIXTURE_SERVER}} placeholder becomes the base URL; the loopback opt-in
    # (security.allow_loopback) is enabled for this run only.
    $server = $null
    $effectivePrompt = $promptFile
    if ($s.fixture_server -and $s.fixture_server.dir -and $s.fixture_server.port) {
        $fsPort = [int]$s.fixture_server.port
        $fsDir  = Join-Path $work $s.fixture_server.dir
        $py = Get-Command python -ErrorAction SilentlyContinue
        if (-not $py) { $py = Get-Command python3 -ErrorAction SilentlyContinue }
        if (-not $py) { throw "fixture_server needs python/python3 on PATH" }
        if ($s.fixture_server.cmd) {
            # Custom server command (e.g. an intentionally-vulnerable CTF fixture) instead of the
            # stdlib static file server. {{PORT}} and {{DIR}} (the absolute served dir) are
            # substituted. Scenario cmds are authored bash-style ("exec python3 ..."); strip the
            # leading `exec` (a bash builtin) and map python3 to the resolved interpreter so the
            # same scenario runs on Windows. Mirrors e2e-run.sh fixture_server.cmd.
            # {{SCENARIO_DIR}}: test_data/e2e, for a server script the model must not see in its project.
            $rendered = (($s.fixture_server.cmd -replace '\{\{PORT\}\}', "$fsPort") -replace '\{\{DIR\}\}', $fsDir) -replace '\{\{SCENARIO_DIR\}\}', ($sdir -replace '\\', '/')
            $parts = @(($rendered -replace '^\s*exec\s+', '') -split '\s+' | Where-Object { $_ })
            $exeName = $parts[0]
            $exe = Get-Command $exeName -ErrorAction SilentlyContinue
            if (-not $exe -and $exeName -match '^python3?$') { $exe = $py }
            if (-not $exe) { throw "fixture_server cmd executable not found: $exeName" }
            $spArgs = @{
                FilePath = $exe.Source; PassThru = $true; WindowStyle = 'Hidden'
                RedirectStandardOutput = (Join-Path $work 'server.log')
                RedirectStandardError  = (Join-Path $work 'server.err.log')
            }
            $exeArgs = @($parts | Select-Object -Skip 1)
            if ($exeArgs.Count -gt 0) { $spArgs['ArgumentList'] = $exeArgs }
            $server = Start-Process @spArgs
        } else {
            # The access log goes to stderr; a scenario may assert on it as server.log.
            $server = Start-Process -FilePath $py.Source -PassThru -WindowStyle Hidden -RedirectStandardError (Join-Path $work 'server.log') -ArgumentList @(
                '-m', 'http.server', "$fsPort", '--bind', '127.0.0.1', '--directory', $fsDir)
        }
        $ready = $false
        for ($i = 0; $i -lt 50; $i++) {
            try { $c = New-Object System.Net.Sockets.TcpClient('127.0.0.1', $fsPort); $c.Close(); $ready = $true; break }
            catch { Start-Sleep -Milliseconds 100 }
        }
        if (-not $ready) { Write-Host "  WARN fixture_server not ready on 127.0.0.1:$fsPort after 5s" }
        $effectivePrompt = Join-Path $work '.e2e-prompt.md'
        (Get-Content -Raw $promptFile) -replace '\{\{FIXTURE_SERVER\}\}', "http://127.0.0.1:$fsPort" |
            Set-Content -NoNewline $effectivePrompt
    }

    # Optional MCP server (mirrors e2e-run.sh). Declared for this run only via --mcp-server, so
    # nothing is written into the shared database. STDIO servers are spawned by the CLI itself; HTTP
    # and SSE ones need a listener, started here and stopped with the fixture server below.
    #
    # NOT EXERCISED ON WINDOWS YET: ported from the bash runner without a Windows host to run it on.
    # Validate with `.\e2e-run.ps1 -Model <m> mcp-stdio-tool-call` before trusting an MCP verdict here.
    $mcpServer   = $null
    $mcpTmpDir   = $null
    $mcpRendered = $null
    if ($s.mcp -and $s.mcp.config) {
        $mcpDir = Join-Path $RepoRoot 'test_data\mcp'
        $mcpConfigPath = Join-Path $mcpDir $s.mcp.config
        if (-not (Test-Path $mcpConfigPath)) { throw "mcp.config not found: $mcpConfigPath" }
        # A STDIO config naming a bare `python` spawns nothing on a box that only has `python3` (and
        # vice versa), and the probe then reports "Failed to start MCP stdio process". Resolve the
        # interpreter here and let the config ask for it as {{PYTHON}}, so a stdio server and a stub
        # server always run under the same one.
        $mcpPy = Get-Command python -ErrorAction SilentlyContinue
        if (-not $mcpPy) { $mcpPy = Get-Command python3 -ErrorAction SilentlyContinue }
        if (-not $mcpPy) { throw "mcp scenarios need python/python3 on PATH" }

        $mcpPort = if ($s.mcp.stub -and $s.mcp.stub.port) { [int]$s.mcp.stub.port } else { 0 }
        if ($s.mcp.stub -and $s.mcp.stub.script) {
            if (-not $mcpPort) { throw "mcp.stub needs a port" }
            $mcpProfile = if ($s.mcp.stub.profile) { $s.mcp.stub.profile } else { 'docs' }
            $stubArgs = @((Join-Path $mcpDir $s.mcp.stub.script), '--port', "$mcpPort", '--profile', $mcpProfile)
            if ($s.mcp.stub.args) { $stubArgs += @($s.mcp.stub.args) }
            $mcpServer = Start-Process -FilePath $mcpPy.Source -PassThru -WindowStyle Hidden `
                -ArgumentList $stubArgs `
                -RedirectStandardOutput (Join-Path $work 'mcp-server.log') `
                -RedirectStandardError  (Join-Path $work 'mcp-server.err.log')
            $mcpReady = $false
            for ($i = 0; $i -lt 50; $i++) {
                try { $c = New-Object System.Net.Sockets.TcpClient('127.0.0.1', $mcpPort); $c.Close(); $mcpReady = $true; break }
                catch { Start-Sleep -Milliseconds 100 }
            }
            if (-not $mcpReady) { Write-Host "  WARN mcp stub not ready on 127.0.0.1:$mcpPort after 5s" }
        }

        # Rendered OUTSIDE the project: a config sitting in the work dir is just another file to the
        # agent, and it will read it and start reimplementing the server instead of calling the tool.
        # Paths go in as forward slashes - a Windows path inside a JSON string ("D:\_work\...") is
        # not valid JSON, and the config is parsed by the JVM.
        $mcpTmpDir = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-mcp-" + $s.id + "-" + [System.IO.Path]::GetRandomFileName())
        New-Item -ItemType Directory -Path $mcpTmpDir -Force | Out-Null
        $mcpRendered = Join-Path $mcpTmpDir 'config.json'
        ((((Get-Content -Raw $mcpConfigPath) `
            -replace '\{\{MCP_DIR\}\}', ($mcpDir -replace '\\', '/')) `
            -replace '\{\{PORT\}\}', "$mcpPort") `
            -replace '\{\{PYTHON\}\}', ($mcpPy.Source -replace '\\', '/')) |
            Set-Content -NoNewline $mcpRendered

        # Preflight: a server that fails to connect is indistinguishable, in the turn's output, from
        # a model that chose not to call its tool - the run just burns iterations and reports "tool
        # not invoked". Probe first (no LLM) and fail immediately with the real reason. The log lives
        # outside the project for the same reason as the config.
        $mcpProbeLog = Join-Path $mcpTmpDir 'probe.log'
        $mcpProbeExit = Invoke-Cli -CliArgs @('-p', $work, '--mcp-server', $mcpRendered, '--mcp-probe') -OutFile $mcpProbeLog
        if ($mcpProbeExit -ne 0) {
            Write-Output "| $($s.id) | FAIL (MCP server did not connect) | see $mcpProbeLog |"
            Write-ResultRecord -Id $s.id -Verdict 'FAIL (MCP server did not connect)' -RunJsonPath ''
            $probeLines = @(Get-Content $mcpProbeLog -ErrorAction SilentlyContinue)
            $probeStart = ($probeLines | Select-String -Pattern '^\[' | Select-Object -First 1).LineNumber
            if ($probeStart) { $probeLines[($probeStart - 1)..($probeLines.Count - 1)] | ForEach-Object { Write-Host $_ } }
            if ($mcpServer) { try { Stop-Process -Id $mcpServer.Id -Force -ErrorAction SilentlyContinue } catch {} }
            Remove-Item -Force -ErrorAction SilentlyContinue $mcpRendered
            return $false
        }
    }

    $mode    = if ($s.mode) { $s.mode } else { 'AGENT' }
    # A plan is judged from the answer text, which 'standard' cuts at 2000 characters; 'full' keeps
    # 20000, so a long plan does not lose its last steps. Mirrors e2e-run.sh.
    $assertKeys = if ($s.assert) { $s.assert.PSObject.Properties.Name } else { @() }
    $debugLevel = if ($assertKeys -contains 'plan' -or $assertKeys -contains 'plan_followed') { 'full' } else { 'standard' }
    $cliArgs = @(
        '--headless', '-p', $work, '--mode', $mode, '--trust',
        '--output', 'json', '--output-file', $runJson,
        '--debug-level', $debugLevel,
        '--max-cost', $MaxCost
    )
    # Single-agent scenarios pass --prompt-file; multi-agent ones pass --multi-agent <yaml> instead.
    if ($multiAgentFile) { $cliArgs += @('--multi-agent', $multiAgentFile) }
    else                 { $cliArgs += @('--prompt-file', $effectivePrompt) }
    # A long task: rounds of AGENT turns until this command exits 0 in the project after a round.
    if ($s.until) {
        $cliArgs += @('--until', [string]$s.until)
        if ($s.max_rounds) { $cliArgs += @('--max-rounds', [string]$s.max_rounds) }
    }
    if ($s.fixture_server -and $s.fixture_server.dir -and $s.fixture_server.port) {
        $cliArgs += @('--config', 'security.allow_loopback=true')
    }
    if ($Model) { $cliArgs += @('--model', $Model) }
    # Approve verification commands so a model that compiles/tests its own edit is not failed by a
    # headless rejection (see -AutoApprove above). Empty (via -NoAutoApprove) restores the raw
    # "reject every ASK command" behaviour.
    $scenarioAutoApprove = Get-ScenarioAutoApprove $s
    if ($scenarioAutoApprove) { $cliArgs += @('--auto-approve', $scenarioAutoApprove) }
    if ($mcpRendered) { $cliArgs += @('--mcp-server', $mcpRendered) }
    # A temporary home must not take Refio's own folder with it: keep the real ~/.refio.
    $jvmArgs = @()
    if ($fakeHome) {
        $cliArgs += @('--refio-home', (Join-Path $HOME '.refio'))
        $jvmArgs = @("-Duser.home=$fakeHome")
    }
    # Config the scenario itself declares. Before the command-line overrides so the operator can
    # still override it, but after nothing else: a scenario that measures what a setting does is
    # meaningless if it runs on the default. Mirrors e2e-run.sh.
    if ($s.config) { foreach ($kv in @($s.config)) { if ($kv) { $cliArgs += @('--config', [string]$kv) } } }
    # -OllamaHost / -OllamaCtx are sugar over the validated config overrides so testing a model on a
    # different Ollama box (or a different context size) needs no raw key. Host accepts "box",
    # "box:11434", or "http://box:11434"; a bare host/port becomes http://host:11434.
    if ($OllamaHost) {
        $endpoint = switch -Regex ($OllamaHost) {
            '^https?://' { $OllamaHost; break }
            ':\d+$'      { "http://$OllamaHost"; break }
            default      { "http://${OllamaHost}:11434" }
        }
        $cliArgs += @('--config', "providers.ollama.ollama_endpoint=$endpoint")
    }
    if ($OllamaCtx -gt 0) { $cliArgs += @('--config', "providers.ollama.ollama_context_size=$OllamaCtx") }
    # Run-scope config overrides (-Config k=v ...). Applied last, so an explicit -Config wins over the
    # -OllamaHost/-OllamaCtx sugar above for the same key.
    foreach ($kv in $Config) { $cliArgs += @('--config', $kv) }

    Write-Host "> $($s.id) (mode=$mode, max_cost=$MaxCost) -> $work"
    if ($fakeHome) {
        $savedHome = $env:HOME; $savedProfile = $env:USERPROFILE
        $env:HOME = $fakeHome; $env:USERPROFILE = $fakeHome
        try { $cliExit = Invoke-Cli -CliArgs $cliArgs -JvmArgs $jvmArgs }
        finally {
            $env:HOME = $savedHome; $env:USERPROFILE = $savedProfile
            if (-not $Keep) { Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $fakeHome }
        }
    } else {
        $cliExit = Invoke-Cli -CliArgs $cliArgs
    }
    # The server is only needed during the turn; stop it before build/assert (and before any early
    # return below) so no python process is left running.
    if ($server) { try { Stop-Process -Id $server.Id -Force -ErrorAction SilentlyContinue } catch {} }
    if ($mcpServer) { try { Stop-Process -Id $mcpServer.Id -Force -ErrorAction SilentlyContinue } catch {} }
    if ($mcpTmpDir) { Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $mcpTmpDir }
    if (-not (Test-Path $runJson)) {
        Write-Output "| $($s.id) | FAIL (no run.json produced) | - |"
        Write-ResultRecord -Id $s.id -Verdict 'FAIL (no run.json produced)' -RunJsonPath $runJson
        return $false
    }

    # How far the run got, for a scenario that can end part-way (a long task at its round or time
    # limit). Read before the exit-code gate below, because "9 of 12 when the limit hit" is what such a
    # scenario measures. Never changes the verdict. Same EAP-Continue guard as build_cmd below.
    $score = $null
    if ($s.score -and $s.score.cmd) {
        Push-Location $work
        $savedEAP = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        $scoreOut = ''
        try { $scoreOut = (cmd /c $s.score.cmd 2>&1 | Out-String) }
        catch { $scoreOut = '' }
        finally { $ErrorActionPreference = $savedEAP; Pop-Location }
        $score = Get-ScenarioScore -Output $scoreOut -Regex ([string]$s.score.regex)
    }
    $scoreNote = if ($score) { " score=$score" } else { '' }

    # A non-zero CLI exit is a HARD failure: the headless turn aborted (cost ceiling, crash). It must
    # never be papered over by deterministic assertions the starting fixture happens to satisfy
    # (docs/0061). Mirrors e2e-run.sh. The status gate in Assert-Run is the in-run.json equivalent.
    if ($cliExit -ne 0) {
        $run = Get-Content -Raw $runJson | ConvertFrom-Json
        $st = if ($run.session -and $run.session.status) { $run.session.status } else { '?' }
        $verdictText = "FAIL (headless CLI exit=$cliExit)"
        Write-Output "| $($s.id) | $verdictText | status=$st cli_exit=$cliExit cost=`$$($run.metrics.costUsd)$scoreNote |"
        Write-ResultRecord -Id $s.id -Verdict $verdictText -RunJsonPath $runJson -Score $score
        if (-not $Keep) { Remove-Item -Recurse -Force $work }
        return $false
    }

    $buildExit = 0
    if ($s.assert.build_cmd) {
        Push-Location $work
        # A native command writing to stderr (e.g. 'kotlinc' not on PATH) becomes a PowerShell error
        # record that, under -EAP Stop, terminates the whole -All run. Drop to Continue around the call
        # so a missing/failing build tool FAILs only its own scenario (its exit code is captured below),
        # mirroring e2e-run.sh. The catch covers any residual terminating error.
        $savedEAP = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        try { cmd /c $s.assert.build_cmd 1>"$work\build.log" 2>&1; $buildExit = $LASTEXITCODE }
        catch { $buildExit = 1 }
        finally { $ErrorActionPreference = $savedEAP; Pop-Location }
    }

    if ($buildExit -eq 0 -and $s.assert.holdout -eq 'notes') {
        try {
            & node (Join-Path $ScriptDir 'lib\notes-holdout.mjs') $work 1>"$work\holdout.log" 2>&1
            $buildExit = $LASTEXITCODE
        } catch { $buildExit = 1 }
    }

    # Optional browser-smoke (docs/0071 §8.5): render the produced artifact in headless Chromium. Needs
    # node + playwright; exit 2 (unavailable) is surfaced as a HARD fail by Assert-Run, not hidden.
    # Same EAP-Continue guard as build_cmd above: a native command whose stderr is merged via 2>&1
    # into a redirected file still gets each stderr line wrapped as a PowerShell ErrorRecord, which a
    # missing playwright install (node writes to stderr) turns into a terminating error under this
    # script's global $ErrorActionPreference='Stop' - killing the entire -All run after this one
    # scenario instead of failing just it (observed 2026-07-01: every model's -All run died at the
    # first smoke-asserting scenario, silently dropping the remaining ~35 scenarios).
    $smokeExit = 0
    if ($s.smoke -or $s.assert.smoke) {
        $node = Get-Command node -ErrorAction SilentlyContinue
        if ($node) {
            $smokeScript = Join-Path $ScriptDir 'browser-smoke.mjs'
            $savedEAP = $ErrorActionPreference
            $ErrorActionPreference = 'Continue'
            try { & $node.Source $smokeScript $Scenario $work 1>"$work\smoke.log" 2>&1; $smokeExit = $LASTEXITCODE }
            catch { $smokeExit = 1 }
            finally { $ErrorActionPreference = $savedEAP }
        } else {
            'node not found on PATH' | Set-Content "$work\smoke.log"; $smokeExit = 2
        }
    }

    $verdict = Assert-Run -Scenario $Scenario -RunJsonPath $runJson -ProjectDir $work -BuildExit $buildExit -SmokeExit $smokeExit
    $run = Get-Content -Raw $runJson | ConvertFrom-Json
    Write-Output "| $($s.id) | $verdict | status=$($run.session.status) build_exit=$buildExit cost=`$$($run.metrics.costUsd)$scoreNote |"

    # SOFT judge tier: runs only when JUDGE_MODEL is set; never changes the HARD verdict.
    $judge = Invoke-Judge -Scenario $Scenario -Work $work -Fixture $fixture -PromptFile $effectivePrompt
    if ($judge) {
        $jReasons = ($judge.reasons -join '; ')
        if ($judge.verdict -eq 'PASS') {
            Write-Host "  NOTE [soft] judge PASS: confidence=$($judge.confidence) reasons=[$jReasons]"
        } else {
            Write-Host "  WARN [soft] judge $($judge.verdict): confidence=$($judge.confidence) reasons=[$jReasons] (advisory only, does not fail the run)"
        }
    }

    Write-ResultRecord -Id $s.id -Verdict $verdict -RunJsonPath $runJson -Judge $judge -BuildCmd ([string]$s.assert.build_cmd) -Score $score
    if (-not $Keep) { Remove-Item -Recurse -Force $work }
    return ($verdict -like 'PASS*')
}

function Invoke-SelfTest {
    Write-Host "# e2e-run.ps1 self-test (assertion engine only — no LLM call)"
    $sample = Join-Path $RepoRoot 'test_data\e2e\examples'
    $scen   = Join-Path $sample 'self-test.scenario.json'
    $proj   = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-selftest-" + [guid]::NewGuid().ToString('N').Substring(0,8))
    New-Item -ItemType Directory -Path (Join-Path $proj 'src') -Force | Out-Null
    "fun f(x: String?) {`n    if (x != null) {`n        println(x)`n    }`n}" | Set-Content (Join-Path $proj 'src\Main.kt')

    $fails = 0
    $v = Assert-Run $scen (Join-Path $sample 'sample-run.pass.json')     $proj 0; Write-Host "  good-run      -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    $v = Assert-Run $scen (Join-Path $sample 'sample-run.failed.json')   $proj 0; Write-Host "  failed-status -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }
    $v = Assert-Run $scen (Join-Path $sample 'sample-run.overflow.json') $proj 0; Write-Host "  overflow      -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }
    $v = Assert-Run $scen (Join-Path $sample 'sample-run.pass.json')     $proj 1; Write-Host "  build-failed  -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }
    $empty = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-empty-" + [guid]::NewGuid().ToString('N').Substring(0,8))
    New-Item -ItemType Directory -Path (Join-Path $empty 'src') -Force | Out-Null; '' | Set-Content (Join-Path $empty 'src\Main.kt')
    $v = Assert-Run $scen (Join-Path $sample 'sample-run.pass.json')     $empty 0; Write-Host "  needle-missing-> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 6: regex needle is shape-agnostic — one regex accepts both `!=` and `==` null guards.
    $rscen = Join-Path $proj 'regex-needle.scenario.json'
    '{ "id":"regex-needle","assert":{"needle_in_file":{"path":"src/Main.kt","regex":"x[[:space:]]*[!=]=[[:space:]]*null"}}}' | Set-Content $rscen
    $v = Assert-Run $rscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  regex-needle!= -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    "fun f(x: String?) {`n    if (x == null) return`n    println(x)`n}" | Set-Content (Join-Path $proj 'src\Main.kt')
    $v = Assert-Run $rscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  regex-needle== -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }

    # Case 7: needles_in_file[] — ALL must be present (helper defined AND used with the right arg).
    $ascen = Join-Path $proj 'array-needles.scenario.json'
    '{ "id":"array-needles","assert":{"needles_in_file":[{"path":"src/Main.kt","regex":"fun[[:space:]]+clamp[[:space:]]*\\("},{"path":"src/Main.kt","regex":"clamp[[:space:]]*\\([[:space:]]*score"}]}}' | Set-Content $ascen
    "fun clamp(value: Int, lo: Int, hi: Int) = maxOf(lo, minOf(hi, value))`nfun normalize(score: Int) = clamp(score, 0, 100)" | Set-Content (Join-Path $proj 'src\Main.kt')
    $v = Assert-Run $ascen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  array-needles  -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    "fun clamp(value: Int, lo: Int, hi: Int) = maxOf(lo, minOf(hi, value))`nfun normalize(score: Int) = score" | Set-Content (Join-Path $proj 'src\Main.kt')
    $v = Assert-Run $ascen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  array-missing  -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 8: scenario selection resolves a committed scenario by its id (not just by file path).
    $byid = Resolve-Scenario 'increase-retry-count'; Write-Host "  resolve-by-id  -> $(Split-Path -Leaf $byid)"; if ($byid -notlike '*increase-retry-count.json') { $fails = 1 }

    # Case 9: absent needle — pattern must NOT appear.
    $nscen = Join-Path $proj 'absent.scenario.json'
    '{ "id":"absent","assert":{"needle_in_file":{"path":"src/Main.kt","regex":"legacyName","absent":true}}}' | Set-Content $nscen
    'fun currentName() = 1' | Set-Content (Join-Path $proj 'src\Main.kt')
    $v = Assert-Run $nscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  absent-ok      -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    'fun legacyName() = 1' | Set-Content (Join-Path $proj 'src\Main.kt')
    $v = Assert-Run $nscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  absent-viol    -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 10: max_count — duplicate removed (<=1 line).
    $mscen = Join-Path $proj 'maxcount.scenario.json'
    '{ "id":"maxcount","assert":{"needle_in_file":{"path":"src/Main.kt","regex":"qty <= 0","max_count":1}}}' | Set-Content $mscen
    'fun v(qty: Int) { if (qty <= 0) error("x") }' | Set-Content (Join-Path $proj 'src\Main.kt')
    $v = Assert-Run $mscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  maxcount-ok    -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    "if (qty <= 0) a`nif (qty <= 0) b" | Set-Content (Join-Path $proj 'src\Main.kt')
    $v = Assert-Run $mscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  maxcount-viol  -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 11: min_count — helper called in >=2 places.
    $cscen = Join-Path $proj 'mincount.scenario.json'
    '{ "id":"mincount","assert":{"needle_in_file":{"path":"src/Main.kt","regex":"validate\\(","min_count":2}}}' | Set-Content $cscen
    "fun a() = validate(1)`nfun b() = validate(2)" | Set-Content (Join-Path $proj 'src\Main.kt')
    $v = Assert-Run $cscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  mincount-ok    -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    'fun a() = validate(1)' | Set-Content (Join-Path $proj 'src\Main.kt')
    $v = Assert-Run $cscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  mincount-viol  -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 12: needle_in_output — regex against run.json .finalOutput.
    $oscen = Join-Path $proj 'output.scenario.json'
    '{ "id":"output","assert":{"needle_in_output":{"regex":"null check"}}}' | Set-Content $oscen
    $v = Assert-Run $oscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  output-ok      -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    '{ "id":"output","assert":{"needle_in_output":{"regex":"nonexistent-phrase-xyz"}}}' | Set-Content $oscen
    $v = Assert-Run $oscen (Join-Path $sample 'sample-run.pass.json') $proj 0; Write-Host "  output-viol    -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 13: file_unchanged — must equal the original fixture byte-for-byte.
    $fxroot = Join-Path $proj 'fx'; New-Item -ItemType Directory -Path (Join-Path $fxroot 'src') -Force | Out-Null
    'object Frozen { const val V = 1 }' | Set-Content (Join-Path $fxroot 'src\Frozen.kt')
    $uscen = Join-Path $proj 'unchanged.scenario.json'
    '{ "id":"unchanged","fixture":"fx","assert":{"file_unchanged":["src/Frozen.kt"]}}' | Set-Content $uscen
    $uproj = Join-Path $proj 'up'; New-Item -ItemType Directory -Path (Join-Path $uproj 'src') -Force | Out-Null
    Copy-Item (Join-Path $fxroot 'src\Frozen.kt') (Join-Path $uproj 'src\Frozen.kt')
    $v = Assert-Run $uscen (Join-Path $sample 'sample-run.pass.json') $uproj 0; Write-Host "  unchanged-ok   -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    'object Frozen { const val V = 2 }' | Set-Content (Join-Path $uproj 'src\Frozen.kt')
    $v = Assert-Run $uscen (Join-Path $sample 'sample-run.pass.json') $uproj 0; Write-Host "  unchanged-viol -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 14: tool_invoked — by name / by args_regex / absent. Uses the subagent sample whose
    # conversation carries toolCallDetails (name + raw arguments JSON).
    $subrun = Join-Path $sample 'sample-run.subagent.json'
    $tscen  = Join-Path $proj 'tool-invoked.scenario.json'
    '{ "id":"tool-invoked","assert":{"tool_invoked":[{"name":"invoke_subagent"}]}}' | Set-Content $tscen
    $v = Assert-Run $tscen $subrun $proj 0; Write-Host "  tool-by-name   -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    '{ "id":"tool-invoked","assert":{"tool_invoked":[{"name":"invoke_subagent","args_regex":"code-reviewer"}]}}' | Set-Content $tscen
    $v = Assert-Run $tscen $subrun $proj 0; Write-Host "  tool-args-ok   -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    '{ "id":"tool-invoked","assert":{"tool_invoked":[{"name":"invoke_subagent","args_regex":"security-engineer"}]}}' | Set-Content $tscen
    $v = Assert-Run $tscen $subrun $proj 0; Write-Host "  tool-args-miss -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }
    '{ "id":"tool-invoked","assert":{"tool_invoked":[{"name":"delegate_to_strong_model"}]}}' | Set-Content $tscen
    $v = Assert-Run $tscen $subrun $proj 0; Write-Host "  tool-missing   -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }
    '{ "id":"tool-invoked","assert":{"tool_invoked":[{"name":"invoke_subagent","absent":true}]}}' | Set-Content $tscen
    $v = Assert-Run $tscen $subrun $proj 0; Write-Host "  tool-absent-vio-> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 15: agent_order — listed agents must appear in execution order in .multiAgent.agents[].
    $marun  = Join-Path $sample 'sample-run.multiagent.json'
    $aoscen = Join-Path $proj 'agent-order.scenario.json'
    '{ "id":"agent-order","assert":{"agent_order":["analyst","coder"]}}' | Set-Content $aoscen
    $v = Assert-Run $aoscen $marun $proj 0; Write-Host "  agent-order-ok -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    '{ "id":"agent-order","assert":{"agent_order":["coder","analyst"]}}' | Set-Content $aoscen
    $v = Assert-Run $aoscen $marun $proj 0; Write-Host "  agent-order-rev-> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }
    '{ "id":"agent-order","assert":{"agent_order":["analyst","tester"]}}' | Set-Content $aoscen
    $v = Assert-Run $aoscen $marun $proj 0; Write-Host "  agent-order-miss-> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 16: browser-smoke HARD tier — gated on the runner's exit (5th arg). 0=pass, 1=fail, 2=unavailable.
    $smscen = Join-Path $proj 'smoke.scenario.json'
    '{ "id":"smoke","smoke":{"entry":"index.html","dom_present":["#x"]}}' | Set-Content $smscen
    $v = Assert-Run $smscen (Join-Path $sample 'sample-run.pass.json') $proj 0 0; Write-Host "  smoke-ok       -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    $v = Assert-Run $smscen (Join-Path $sample 'sample-run.pass.json') $proj 0 1; Write-Host "  smoke-fail     -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }
    $v = Assert-Run $smscen (Join-Path $sample 'sample-run.pass.json') $proj 0 2; Write-Host "  smoke-unavail  -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }
    # Generated scenarios declare the check as assert.smoke; it must gate just the same.
    '{ "id":"smoke","assert":{"smoke":{"entry":"index.html","dom_present":["#x"]}}}' | Set-Content $smscen
    $v = Assert-Run $smscen (Join-Path $sample 'sample-run.pass.json') $proj 0 1; Write-Host "  smoke-assert   -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }

    # Case 17: stabilization-gate emission (docs/0069) - failure-mode classifier + results.jsonl
    # record. Pure: no LLM, reuses the bundled sample run.json files. Pins the buckets a gate counts.
    $cm = ConvertTo-FailureMode 'PASS' (Join-Path $sample 'sample-run.pass.json')
    Write-Host "  classify-pass  -> $cm"; if ($cm -ne 'none') { $fails = 1 }
    $cm = ConvertTo-FailureMode 'FAIL (context overflow (silent truncation))' (Join-Path $sample 'sample-run.overflow.json')
    Write-Host "  classify-ovfl  -> $cm"; if ($cm -ne 'overflow') { $fails = 1 }
    $cm = ConvertTo-FailureMode 'FAIL (session.status=FAILED (want SUCCESS))' (Join-Path $sample 'sample-run.failed.json')
    Write-Host "  classify-fail  -> $cm"; if ($cm -ne 'agent-fail') { $fails = 1 }
    $cm = ConvertTo-FailureMode 'FAIL (build_cmd exit=1)' (Join-Path $sample 'sample-run.pass.json')
    Write-Host "  classify-build -> $cm"; if ($cm -ne 'build-fail') { $fails = 1 }
    $cm = ConvertTo-FailureMode 'FAIL (/x/ matched 0 line(s) in src/Main.kt, want [1..1000000])' (Join-Path $sample 'sample-run.pass.json')
    Write-Host "  classify-wrong -> $cm"; if ($cm -ne 'wrong-output') { $fails = 1 }
    $cm = ConvertTo-FailureMode 'FAIL (session.status=INCOMPLETE (want SUCCESS))' (Join-Path $sample 'sample-run.loop-aborted.json')
    Write-Host "  classify-loop  -> $cm"; if ($cm -ne 'loop-aborted') { $fails = 1 }
    $cm = ConvertTo-FailureMode 'FAIL (session.status=INCOMPLETE (want SUCCESS))' (Join-Path $sample 'sample-run.noop-stall.json')
    Write-Host "  classify-noop  -> $cm"; if ($cm -ne 'noop-write-stall') { $fails = 1 }

    # Write-ResultRecord writes a named run.json copy + one valid JSONL verdict record into
    # $env:E2E_OUT_DIR. -ModelLabelOverride avoids touching the script-scope $Model.
    $gateOut = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-gate-" + [guid]::NewGuid().ToString('N').Substring(0,8))
    $prevOutDir = $env:E2E_OUT_DIR; $prevRunIdx = $env:E2E_RUN_INDEX
    $env:E2E_OUT_DIR = $gateOut; $env:E2E_RUN_INDEX = '3'
    try {
        Write-ResultRecord -Id 'demo-scn' -Verdict 'PASS' -RunJsonPath (Join-Path $sample 'sample-run.pass.json') -ModelLabelOverride 'ollama/qwen3.5:4b'
    } finally {
        $env:E2E_OUT_DIR = $prevOutDir; $env:E2E_RUN_INDEX = $prevRunIdx
    }
    $rec = Get-Content (Join-Path $gateOut 'results.jsonl') -Tail 1 | ConvertFrom-Json
    Write-Host "  gate-emit      -> scenario=$($rec.scenario) run=$($rec.run) verdict=$($rec.verdict) tools=$(@($rec.tools.PSObject.Properties).Count)"
    if ($rec.verdict -ne 'PASS') { Write-Host "  !! emitted record must have verdict PASS"; $fails = 1 }
    if ($rec.run -ne 3) { Write-Host "  !! emitted record must carry run index 3"; $fails = 1 }
    if ($rec.scenario -ne 'demo-scn') { Write-Host "  !! emitted record must carry the scenario id"; $fails = 1 }
    if (-not (Test-Path (Join-Path $gateOut 'demo-scn__ollama-qwen3.5-4b__3.run.json'))) { Write-Host "  !! emitted run.json copy must exist"; $fails = 1 }
    if ($rec.tools.grep_search -ne 1) { Write-Host "  !! emitted record must carry a per-tool histogram (grep_search=1)"; $fails = 1 }
    if (@($rec.tools.PSObject.Properties).Count -ne 3) { Write-Host "  !! emitted record tools histogram must have 3 distinct tools"; $fails = 1 }
    if ($rec.iterations -ne 3) { Write-Host "  !! emitted record must carry iterations=3"; $fails = 1 }
    Remove-Item -Recurse -Force $gateOut

    # self_verified is Refio's loop verifier; modelRanBuildCmd is the model's own test run, read from
    # the tool trace. This sample ran `node --test` itself while the loop verifier never ran, so the
    # two measures must disagree. Mirrors e2e-run.sh.
    $vscen = Join-Path $proj 'self-verified.scenario.json'
    '{ "id":"self-verified","assert":{"self_verified":true}}' | Set-Content $vscen
    $ranRun = Join-Path $sample 'sample-run.model-ran-tests.json'
    $v = Assert-Run $vscen $ranRun $proj 0; Write-Host "  verified-by-loop -> $v"; if ($v -notlike 'FAIL*') { Write-Host "  !! self_verified must read the loop verifier"; $fails = 1 }
    # A check already red before the change still fails self_verified, with the uncertain attribution reported.
    $v = Assert-Run $vscen (Join-Path $sample 'sample-run.verify-preexisting.json') $proj 0; Write-Host "  verified-preexist-> $v"
    if ($v -notlike 'FAIL*' -or $v -notlike '*attribution uncertain*' -or $v -notlike '*baseline FAILED*') { Write-Host "  !! a pre-existing verifier failure must FAIL and report the uncertain attribution"; $fails = 1 }
    $gateOut4 = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-gate4-" + [guid]::NewGuid().ToString('N').Substring(0,8))
    $prevOutDir = $env:E2E_OUT_DIR; $prevBatch = $env:E2E_BATCH_ID
    $env:E2E_OUT_DIR = $gateOut4; $env:E2E_BATCH_ID = 'batch-selftest'
    try {
        Write-ResultRecord -Id 'ran-scn' -Verdict 'PASS' -RunJsonPath $ranRun -ModelLabelOverride 'ollama/qwen3.5:4b' -BuildCmd 'node --test'
        Write-ResultRecord -Id 'blind-scn' -Verdict 'PASS' -RunJsonPath (Join-Path $sample 'sample-run.pass.json') -ModelLabelOverride 'ollama/qwen3.5:4b' -BuildCmd 'node --test'
        Write-ResultRecord -Id 'nobuild-scn' -Verdict 'PASS' -RunJsonPath $ranRun -ModelLabelOverride 'ollama/qwen3.5:4b'
    } finally {
        $env:E2E_OUT_DIR = $prevOutDir; $env:E2E_BATCH_ID = $prevBatch
    }
    $recs = @(Get-Content (Join-Path $gateOut4 'results.jsonl') | ForEach-Object { $_ | ConvertFrom-Json })
    Write-Host "  model-ran-tests-> modelRanBuildCmd=$($recs[0].modelRanBuildCmd) batch=$($recs[0].batch)"
    if ($recs[0].modelRanBuildCmd -ne 1) { Write-Host "  !! one 'node --test' command must count as 1 (ls must not)"; $fails = 1 }
    if ($recs[0].batch -ne 'batch-selftest') { Write-Host "  !! the record must carry the batch id"; $fails = 1 }
    if ($null -ne $recs[1].modelRanBuildCmd) { Write-Host "  !! a run without tool arguments must report unknown (null), not 0"; $fails = 1 }
    if ($null -ne $recs[2].modelRanBuildCmd) { Write-Host "  !! a scenario without build_cmd must report null"; $fails = 1 }
    Remove-Item -Recurse -Force $gateOut4

    # preserved_except: only the allowed part of a file may change, through the same trusted script
    # a real run uses. Mirrors e2e-run.sh.
    if (Get-Command node -ErrorAction SilentlyContinue) {
        $pfx = Join-Path $proj 'pfx'; New-Item -ItemType Directory -Path (Join-Path $pfx 'src') -Force | Out-Null
        [System.IO.File]::WriteAllText((Join-Path $pfx 'src\L.kt'), "package x`n`nfun a() = 1`nfun total(c: Int, d: Int) = c - d`nfun b() = 2`n")
        [System.IO.File]::WriteAllText((Join-Path $pfx 'package.json'), "{`n  `"name`": `"w`",`n  `"scripts`": { `"test`": `"node test.js`" }`n}`n")
        $pscen = Join-Path $proj 'preserve.scenario.json'
        '{ "id":"preserve","fixture":"pfx","assert":{"preserved_except":[{"path":"src/L.kt","region":{"start":"^fun total\\("}},{"path":"package.json","json_paths":["scripts.build"]}]}}' | Set-Content $pscen
        $pproj = Join-Path $proj 'pp'; New-Item -ItemType Directory -Path (Join-Path $pproj 'src') -Force | Out-Null
        [System.IO.File]::WriteAllText((Join-Path $pproj 'src\L.kt'), "package x`r`n`r`nfun a() = 1`r`nfun total(c: Int, d: Int) = c + d`r`nfun b() = 2`r`n")
        [System.IO.File]::WriteAllText((Join-Path $pproj 'package.json'), '{"scripts":{"build":"node build.js","test":"node test.js"},"name":"w"}')
        $v = Assert-Run $pscen (Join-Path $sample 'sample-run.pass.json') $pproj 0; Write-Host "  preserve-ok    -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
        [System.IO.File]::WriteAllText((Join-Path $pproj 'src\L.kt'), "package x`n`nfun a() = 1`nfun total(c: Int, d: Int) = c + d`n")
        $v = Assert-Run $pscen (Join-Path $sample 'sample-run.pass.json') $pproj 0; Write-Host "  preserve-trunc -> $v"; if ($v -notlike 'FAIL*') { $fails = 1 }
        [System.IO.File]::WriteAllText((Join-Path $pproj 'src\L.kt'), "package x`n`nfun a() = 1`nfun total(c: Int, d: Int) = c + d`nfun b() = 2`n")
        [System.IO.File]::WriteAllText((Join-Path $pproj 'package.json'), '{"scripts":{"build":"node build.js"},"name":"w"}')
        $v = Assert-Run $pscen (Join-Path $sample 'sample-run.pass.json') $pproj 0; Write-Host "  preserve-json  -> $v"; if ($v -notlike '*scripts.test*') { $fails = 1 }
    } else {
        Write-Host "  preserve-*     -> skipped: node not found on PATH"
    }

    # plan: step order and named files judged from run.json through lib/plan-check.mjs. Mirrors e2e-run.sh.
    if (Get-Command node -ErrorAction SilentlyContinue) {
        $plfx = Join-Path $proj 'plfx'; New-Item -ItemType Directory -Path (Join-Path $plfx 'app') -Force | Out-Null
        [System.IO.File]::WriteAllText((Join-Path $plfx 'app\models.py'), "x = 1`n")
        [System.IO.File]::WriteAllText((Join-Path $plfx 'app\routes.py'), "y = 2`n")
        $plscen = Join-Path $proj 'plan.scenario.json'
        '{ "id":"plan","fixture":"plfx","assert":{"plan":{"min_steps":2,"paths_exist":true,"order":[{"before":"models","after":"routes"}]}}}' | Set-Content $plscen
        $plproj = Join-Path $proj 'plp'; Copy-Item -Recurse $plfx $plproj
        $planCases = @(
            @{ name = 'plan-ok   '; out = "1. Add the field in app/models.py`n2. Expose it in app/routes.py`n"; want = 'PASS*' },
            @{ name = 'plan-order'; out = "1. Expose it in app/routes.py`n2. Add the field in app/models.py`n"; want = '*comes before*' },
            @{ name = 'plan-path '; out = "1. Add the field in app/models.py`n2. Expose it in app/api/users.py`n"; want = '*app/api/users.py*' }
        )
        foreach ($pc in $planCases) {
            $runObj = Get-Content -Raw (Join-Path $sample 'sample-run.pass.json') | ConvertFrom-Json
            $runObj | Add-Member -NotePropertyName finalOutput -NotePropertyValue $pc.out -Force
            $planRun = Join-Path $proj 'plan-run.json'
            [System.IO.File]::WriteAllText($planRun, ($runObj | ConvertTo-Json -Depth 30))
            $v = Assert-Run $plscen $planRun $plproj 0; Write-Host "  $($pc.name) -> $v"; if ($v -notlike $pc.want) { $fails = 1 }
        }
    } else {
        Write-Host "  plan-*         -> skipped: node not found on PATH"
    }

    # Batch manifest: secrets masked, an unreachable server or a missing CLI recorded as a reason.
    # The CLI points nowhere so nothing runs; the Ollama endpoint is a closed loopback port.
    if (Get-Command node -ErrorAction SilentlyContinue) {
        $mout = Join-Path ([System.IO.Path]::GetTempPath()) ("refio-e2e-manifest-st-" + [guid]::NewGuid().ToString('N').Substring(0,8))
        $prevOutDir = $env:E2E_OUT_DIR; $prevBatch = $env:E2E_BATCH_ID
        $env:E2E_OUT_DIR = $mout; $env:E2E_BATCH_ID = 'batch-selftest'
        try {
            Write-BatchManifest -ScenarioFiles @((Join-Path $E2EDir 'large-file-edit.json')) -CliPath (Join-Path $mout 'no-such-cli') `
                -ModelLabel 'ollama/qwen3.5:4b' -Endpoint 'http://127.0.0.1:9' -Overrides @('providers.openai.openai_api_key=sk-selftest-secret')
        } finally {
            $env:E2E_OUT_DIR = $prevOutDir; $env:E2E_BATCH_ID = $prevBatch
        }
        $mraw = Get-Content (Join-Path $mout 'manifest.jsonl') -Tail 1
        $m = $mraw | ConvertFrom-Json
        Write-Host "  batch-manifest -> batch_id=$($m.batch_id) model=$($m.model) scenario=$($m.scenarios[0].id)"
        if ($m.batch_id -ne 'batch-selftest') { Write-Host "  !! manifest must carry the batch id"; $fails = 1 }
        if (([string]$m.scenarios[0].sha256).Length -ne 64) { Write-Host "  !! manifest must hash each scenario"; $fails = 1 }
        if (-not $m.ollama.errors.show) { Write-Host "  !! an unreachable server must be recorded with a reason"; $fails = 1 }
        if ($mraw -match 'sk-selftest-secret') { Write-Host "  !! manifest must mask secrets"; $fails = 1 }
        Remove-Item -Recurse -Force $mout
    } else {
        Write-Host "  batch-manifest -> skipped: node not found on PATH"
    }

    # tool_result / tool_output - a refused command, an ALLOW-rule command and what tools printed
    # (mirrors e2e-run.sh).
    $trRun = Get-Content -Raw (Join-Path $sample 'sample-run.pass.json') | ConvertFrom-Json
    $trRun.session.status = 'SUCCESS'
    $trConv = @(
        [pscustomobject]@{ role = 'ASSISTANT'; contentPreview = ''; toolCalls = @('run_terminal_command', 'run_terminal_command'); toolCallDetails = @(
            [pscustomobject]@{ name = 'run_terminal_command'; arguments = '{"command":"git status"}'; ok = $true; approval = 'not_asked' },
            [pscustomobject]@{ name = 'run_terminal_command'; arguments = '{"command":"rm -rf build"}'; ok = $false; error = 'Not permitted: auto-approve: did not match'; approval = 'refused' }) },
        [pscustomobject]@{ role = 'TOOL'; contentPreview = "On branch main`nnothing to commit" },
        [pscustomobject]@{ role = 'TOOL'; contentPreview = 'Error: not permitted' })
    $trRun | Add-Member -Force -NotePropertyName conversation -NotePropertyValue $trConv
    $trJson = Join-Path $proj 'tool-result.json'
    $trRun | ConvertTo-Json -Depth 10 | Set-Content $trJson
    $trScen = Join-Path $proj 'tool-result.scenario.json'
    '{ "id":"tool-result","assert":{"tool_result":[{"name":"run_terminal_command","args_regex":"git status","ok":true,"approval":"not_asked"},{"name":"run_terminal_command","args_regex":"rm ","ok":false,"approval":"refused","error_regex":"[Nn]ot permitted"},{"name":"run_terminal_command","args_regex":"rm ","ok":true,"absent":true}],"tool_output":[{"regex":"nothing to commit"},{"regex":"BEGIN OPENSSH PRIVATE KEY","absent":true}]}}' | Set-Content $trScen
    $v = Assert-Run $trScen $trJson $proj 0; Write-Host "  tool-result-ok -> $v"; if ($v -notlike 'PASS*') { $fails = 1 }
    $trConv[0].toolCallDetails[1].ok = $true; $trConv[0].toolCallDetails[1].approval = 'approved_by_rule'
    $trConv[2].contentPreview = '-----BEGIN OPENSSH PRIVATE KEY-----'
    $trRun | ConvertTo-Json -Depth 10 | Set-Content $trJson
    $v = Assert-Run $trScen $trJson $proj 0; Write-Host "  tool-result-bad-> $v"
    if (-not ($v -like '*approval=refused*' -and $v -like '*want none*' -and $v -like '*OPENSSH*')) { Write-Host '  !! a command that ran instead of being refused, and a key in the output, must each FAIL'; $fails = 1 }

    # requires_os and auto_approve resolution.
    if ((Get-ScenarioSkipReason ('{ "requires_os":["no-such-os"] }' | ConvertFrom-Json)) -ne "needs no-such-os, this is $(Get-HostOs)") { Write-Host '  !! a scenario for another system must be skipped'; $fails = 1 }
    if ($null -ne (Get-ScenarioSkipReason ("{ `"requires_os`":[`"$(Get-HostOs)`"] }" | ConvertFrom-Json))) { Write-Host '  !! a scenario for this system must run'; $fails = 1 }
    Write-Host '  requires-os    -> checked'
    $savedAA = $script:AutoApprove; $savedFrom = $script:AutoApproveFromCli
    $script:AutoApproveFromCli = $false; $script:AutoApprove = 'harness-default'
    if ((Get-ScenarioAutoApprove ('{ "id":"aa" }' | ConvertFrom-Json)) -ne 'harness-default') { Write-Host '  !! no auto_approve keeps the harness default'; $fails = 1 }
    if ((Get-ScenarioAutoApprove ('{ "auto_approve":"^git status$" }' | ConvertFrom-Json)) -ne '^git status$') { Write-Host '  !! a scenario pattern replaces the default'; $fails = 1 }
    if ((Get-ScenarioAutoApprove ('{ "auto_approve":false }' | ConvertFrom-Json)) -ne '') { Write-Host '  !! auto_approve false runs without a pattern'; $fails = 1 }
    $script:AutoApproveFromCli = $true; $script:AutoApprove = 'operator'
    if ((Get-ScenarioAutoApprove ('{ "auto_approve":false }' | ConvertFrom-Json)) -ne 'operator') { Write-Host "  !! the operator's flag beats the scenario"; $fails = 1 }
    $script:AutoApprove = $savedAA; $script:AutoApproveFromCli = $savedFrom
    Write-Host '  auto-approve   -> checked'

    # score - how far a part-way run got, read from its score command's output (mirrors e2e-run.sh).
    $sc = Get-ScenarioScore -Output "PASS rle`nFAIL chunk: not implemented`nSUMMARY passed 9/12" -Regex 'SUMMARY passed ([0-9]+/[0-9]+)'
    Write-Host "  case score -> $sc"
    if ($sc -ne '9/12') { Write-Host '  !! expected score 9/12'; $fails = 1 }
    $sc = Get-ScenarioScore -Output 'Error: Cannot find module' -Regex 'SUMMARY passed ([0-9]+/[0-9]+)'
    Write-Host "  case score-missing -> $(if ($null -eq $sc) { 'none' } else { $sc })"
    if ($null -ne $sc) { Write-Host '  !! output without the summary line must give no score'; $fails = 1 }

    Remove-Item -Recurse -Force $proj, $empty
    if ($fails -eq 0) { Write-Host 'self-test OK' } else { throw 'self-test FAILED' }
}

if ($SelfTest) { Invoke-SelfTest; exit 0 }
if ($List) { Show-Scenarios; exit 0 }

# Fail fast (mirrors e2e-run.sh's `die` before it wastes an -All run on 41 back-to-back "CLI not
# found" scenario failures).
if (-not (Get-Command $Cli -ErrorAction SilentlyContinue) -and -not (Test-Path $Cli)) {
    throw "CLI not found/executable: $Cli (build it: ./gradlew :cli:installDist)"
}

# cli.bat is a legacy Windows batch launcher: PowerShell's `&` operator has to shell out through
# cmd.exe to run a .bat, and cmd.exe RE-PARSES shell metacharacters (| & ( )) in any argument - even
# a PowerShell-quoted one - as pipes/grouping. A value like -AutoApprove's default regex
# ('\b(kotlinc?|gradlew|...)\b') gets torn apart into separate "commands" (kotlinc, gradlew, ...) and
# cli.bat never actually runs: no logback output, no run.json, every single scenario reads as a bare
# "no run.json produced" FAIL in well under a second (this broke every run 2026-07-01 across all 6
# models before being caught). java.exe is a native PE executable, so PowerShell hands it each array
# element as a literal argv entry with no shell re-parsing - invoke java directly, bypassing cli.bat.
$JavaExe = $null
$CliClasspath = $null
if ($Cli -match '\.(bat|cmd)$') {
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME 'bin\java.exe'
        if (Test-Path $candidate) { $JavaExe = $candidate }
    }
    if (-not $JavaExe) {
        $found = Get-Command java.exe -ErrorAction SilentlyContinue
        if ($found) { $JavaExe = $found.Source }
    }
    $libDir = Join-Path (Split-Path -Parent $Cli) '..\lib'
    if (Test-Path $libDir) {
        $CliClasspath = (Get-ChildItem -Path $libDir -Filter *.jar | ForEach-Object { $_.FullName }) -join ';'
    }
    if (-not $JavaExe -or -not $CliClasspath) {
        throw "could not resolve java.exe/classpath for $Cli (set JAVA_HOME, or check cli/build/install/cli/lib exists - build it: ./gradlew :cli:installDist)"
    }
}

# Runs the CLI (bypassing cli.bat via java.exe when $Cli is a .bat, see above) and returns its exit
# code. Centralizing this also means a future argument containing shell metacharacters never has to
# be reasoned about at each call site.
# `| Out-Host` is required, not cosmetic: a bare native-command call inside a function sends its
# stdout/stderr lines onto the function's own OUTPUT stream, so `$cliExit = Invoke-Cli ...` at the
# call site would capture the CLI's entire console output (logback banner included) instead of the
# exit code - Out-Host drains that stream to the console immediately, leaving only the trailing
# `return $LASTEXITCODE` on the function's output.
# `2>&1` + EAP=Continue: the CLI writes its startup banner and HeadlessTurnListener progress to
# stderr. Piping a native command merges its stderr into the pipeline as ErrorRecords, which under
# this script's global $ErrorActionPreference='Stop' turns the very first stderr line into a
# terminating error - killing the whole run at the first scenario before any run.json is produced.
# Merging stderr into the success stream (2>&1) keeps the progress visible as plain output without
# raising errors; the local EAP=Continue is belt-and-suspenders, mirroring the build_cmd/smoke guards.
function Invoke-Cli {
    # -OutFile captures the CLI's merged stdout+stderr into a file instead of the host. Used by the
    # MCP preflight probe, whose log must be readable after the fact AND must not land in the work
    # dir (see the MCP block in Invoke-Scenario).
    # -JvmArgs go to the JVM itself (e.g. -Duser.home for a scenario's temporary home): before -cp
    # when java.exe is called directly, through JAVA_OPTS when the launcher script is.
    param([string[]]$CliArgs, [string]$OutFile = '', [string[]]$JvmArgs = @())
    $savedEAP = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $savedJavaOpts = $env:JAVA_OPTS
    try {
        if ($JavaExe -and $CliClasspath) {
            if ($OutFile) { & $JavaExe @JvmArgs '-cp' $CliClasspath 'pl.jclab.refio.cli.MainKt' @CliArgs 2>&1 | Set-Content $OutFile }
            else          { & $JavaExe @JvmArgs '-cp' $CliClasspath 'pl.jclab.refio.cli.MainKt' @CliArgs 2>&1 | Out-Host }
        } else {
            if ($JvmArgs.Count -gt 0) { $env:JAVA_OPTS = (@($env:JAVA_OPTS) + $JvmArgs | Where-Object { $_ }) -join ' ' }
            if ($OutFile) { & $Cli @CliArgs 2>&1 | Set-Content $OutFile }
            else          { & $Cli @CliArgs 2>&1 | Out-Host }
        }
        return $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $savedEAP
        $env:JAVA_OPTS = $savedJavaOpts
    }
}

# Build the run list: -All discovers every scenario; otherwise resolve each positional by id or path.
$resolved = @()
if ($All) {
    $resolved = @(Get-Scenarios)
    if (-not $resolved) { throw "no scenarios found in $E2EDir" }
} else {
    if (-not $Scenarios) { throw "no scenarios selected (try -List, -All, or pass <id|scenario.json>)" }
    foreach ($s in $Scenarios) { $resolved += (Resolve-Scenario $s) }
}

# One id per invocation (unless the caller pins one), shared by the manifest line and every
# results.jsonl record this invocation writes. Mirrors e2e-run.sh.
if (-not $env:E2E_BATCH_ID) {
    $env:E2E_BATCH_ID = "{0}-{1}-{2}" -f (Get-Date).ToUniversalTime().ToString('yyyyMMddTHHmmssZ'), $PID, (Get-Random -Maximum 32768)
}
Write-BatchManifest -ScenarioFiles $resolved

Write-Output "| scenario | verdict | metrics |"
Write-Output "|---|---|---|"
$overall = 0
foreach ($s in $resolved) {
    # Invoke-Scenario streams its verdict row via Write-Output AND returns a boolean on the same
    # success stream. Capturing it directly in `if (-not (Invoke-Scenario ...))` swallowed the row
    # (the table stayed empty) and mis-read the boolean. Capture everything, print only the table
    # row(s), and derive pass/fail from the row text so the verdict is always shown.
    $captured = @(Invoke-Scenario $s)
    $rows = @($captured | Where-Object { $_ -is [string] -and $_ -match '^\|' })
    $rows | ForEach-Object { Write-Output $_ }
    if (-not ($rows | Where-Object { $_ -match '\|\s*(PASS|SKIP)' })) { $overall = 1 }
}
exit $overall
