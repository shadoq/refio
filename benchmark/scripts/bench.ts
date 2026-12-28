// Run benchmark tasks on models and put each attempt into the review inbox. The one way
// a benchmark is run: the tasks and their prompts come from data/tasks.json, every
// attempt is copied, rendered, scored by the deterministic judge and appended to
// inbox[] in data/results.json. It never writes results[] or manual scores. The strong
// judges are a separate step on request (npm run judge -- --inbox), then a human reviews
// the queue at /admin/queue.
//
// An e2e catalog case (test_data/e2e_catalog) with the same id as a task adds what the
// automatic score checks, the starting files and the expected deliverable name; its own
// prompt is never sent. See src/lib/catalog/bench-plan.ts.
//
// --harness selects what drives the agent: refio (default, the headless CLI) or an
// external coding agent such as claude-code or codex. --model is always the model id
// RECORDED in the data; --harness-model is what an external CLI is told to run. A model
// id starting with "ollama/" points an external agent at the local Ollama endpoint
// (--ollama-host), so the same model can be measured under Refio and under that agent.
//
// usage:
//   tsx scripts/bench.ts (--all | <taskId>...) --model <m> [--model <m2> ...] [--attempts N]
//        [--start-attempt N] [--env <id>] [--harness <id>] [--harness-model <m>]
//        [--ollama-host <host>] [--ollama-ctx N] [--native-tools auto|always|never]
//        [--thinking on|off] [--thinking-level low|medium|high] [--max-output-tokens N]
//        [--max-cost <usd>] [--from-run <run.json> --artifact <file>] [--no-render] [--dry-run]
//
// Every run except --dry-run and --from-run spends tokens or local GPU time.
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import { readFile, readdir, copyFile, mkdir } from "node:fs/promises";
import { existsSync } from "node:fs";
import { createHash } from "node:crypto";
import { loadCases } from "../../tools/e2e/lib/case";
import { resolveModelTemplate } from "../../tools/e2e/src/emit-scenario";
import type { CatalogCase } from "../../tools/e2e/src/schema/case";
import { runHeadless } from "./catalog/lib/run-cli";
import { runAgent, buildCommand, AGENT_HARNESS_IDS } from "./catalog/lib/run-agent";
import { harnessVersion, readLoadedModel, readServedModel, warmUpOllama } from "./catalog/lib/run-context";
import { buildTraceForRun, thinkingForRun } from "./catalog/lib/land-trace";
import { captureShots } from "./judge/lib/render";
import { runChecks } from "./checks/lib/runner";
import { suiteFor } from "./checks/suites/index";
import { saveResultsAtomic } from "./judge/lib/store";
import { planTask, selectTasks, type BenchTask, type PlannableTask } from "../src/lib/catalog/bench-plan";
import { buildDeterministicJudge, type RenderEvidence } from "../src/lib/catalog/deterministic";
import { pickDeliverable } from "../src/lib/catalog/deliverable";
import {
  resolveHarnessRouting,
  refioConfigOverrides,
  refioThinking,
  permissionModeOf,
  ollamaModelName,
  DEFAULT_OLLAMA_CONTEXT,
  NATIVE_TOOLS_MODES,
  type NativeToolsMode,
} from "../src/lib/catalog/harness-routing";
import { limitsForTier, DEFAULT_AGENT_LIMITS } from "../src/lib/catalog/agent-limits";
import {
  parseRunJson,
  makeInboxId,
  sanitizeModelId,
  deterministicVerdict,
  buildInboxEntry,
} from "../src/lib/catalog/inbox";
import { ensureModel, ensureEnvironment, ensureHarness, upsertInbox } from "../src/lib/catalog/inbox-store";
import {
  InboxEntrySchema,
  type Attachment,
  type ChecksSummary,
  type InboxEntry,
  type RunContext,
  type Thinking,
  type TraceSummary,
} from "../src/schema/results";

interface Args {
  ids: string[];
  all: boolean;
  models: string[];
  env: string;
  harness: string;
  harnessModel?: string;
  ollamaHost: string;
  thinking: "on" | "off" | "unknown";
  thinkingLevel?: string;
  maxOutputTokens?: number;
  // Tokens the local model is loaded with. Pinned for every harness, because the same
  // model measured at two different windows is two different measurements.
  ollamaCtx: number;
  nativeTools?: NativeToolsMode;
  attempts: number;
  // Where the attempt numbering starts. Existing results for this task and model keep
  // their numbers, so a fresh sweep must continue above them rather than overwrite.
  startAttempt: number;
  fromRun?: string;
  artifact?: string;
  noRender: boolean;
  dryRun: boolean;
  maxCost?: number;
}

function parseArgs(argv: string[]): Args {
  const a: Args = {
    ids: [],
    all: false,
    models: [],
    env: "local",
    harness: "refio",
    ollamaHost: process.env.OLLAMA_HOST ?? "127.0.0.1",
    thinking: "unknown",
    ollamaCtx: DEFAULT_OLLAMA_CONTEXT,
    attempts: 1,
    startAttempt: 1,
    noRender: false,
    dryRun: false,
  };
  for (let i = 0; i < argv.length; i++) {
    const t = argv[i];
    if (t === "--all") a.all = true;
    else if (t === "--no-render") a.noRender = true;
    else if (t === "--dry-run") a.dryRun = true;
    else if (t === "--model") a.models.push(argv[++i]);
    else if (t === "--env") a.env = argv[++i];
    else if (t === "--harness") a.harness = argv[++i];
    else if (t === "--harness-model") a.harnessModel = argv[++i];
    else if (t === "--ollama-host") a.ollamaHost = argv[++i];
    else if (t === "--thinking") a.thinking = argv[++i] as Args["thinking"];
    else if (t === "--thinking-level") a.thinkingLevel = argv[++i];
    else if (t === "--max-output-tokens") a.maxOutputTokens = Number(argv[++i]);
    else if (t === "--ollama-ctx") a.ollamaCtx = Number(argv[++i]);
    else if (t === "--native-tools") {
      const v = argv[++i];
      if (!(NATIVE_TOOLS_MODES as readonly string[]).includes(v)) {
        throw new Error(`--native-tools must be one of ${NATIVE_TOOLS_MODES.join(", ")}, got ${v}`);
      }
      a.nativeTools = v as NativeToolsMode;
    } else if (t === "--attempts") a.attempts = Number(argv[++i]);
    else if (t === "--start-attempt") a.startAttempt = Number(argv[++i]);
    else if (t === "--from-run") a.fromRun = argv[++i];
    else if (t === "--artifact") a.artifact = argv[++i];
    else if (t === "--max-cost") a.maxCost = Number(argv[++i]);
    else if (t.startsWith("--")) throw new Error(`unknown flag: ${t}`);
    else a.ids.push(t);
  }
  return a;
}

interface Paths {
  repoRoot: string;
  benchmarkDir: string;
  e2eDir: string;
  dataDir: string;
}

interface RunOutcome {
  runJson: unknown;
  deliverablePath: string | null;
  workDir: string | null;
  trace?: TraceSummary;
  thinking?: Thinking;
  runContext?: RunContext;
}

function promptDigest(promptText: string): string {
  return createHash("sha256").update(promptText).digest("hex");
}

// The deliverable of a finished run: the file the case names, or, for a task without a
// case, the single html file that appeared in the work dir.
async function findDeliverable(task: BenchTask, outcome: RunOutcome): Promise<string | null> {
  if (outcome.deliverablePath) return outcome.deliverablePath;
  if (task.deliverable !== null || !outcome.workDir || !existsSync(outcome.workDir)) return null;
  const produced = await readdir(outcome.workDir);
  const picked = pickDeliverable(produced);
  if (!picked) console.error(`  no single html artifact in ${outcome.workDir} (found: ${produced.join(", ") || "nothing"})`);
  return picked ? join(outcome.workDir, picked) : null;
}

async function buildEntry(
  task: BenchTask,
  model: string,
  args: Args,
  attempt: number,
  outcome: RunOutcome,
  paths: Paths,
): Promise<InboxEntry> {
  const persist = !args.dryRun;
  const now = new Date().toISOString();
  const run = parseRunJson(outcome.runJson);
  const inboxId = makeInboxId(task.id, model, attempt, args.harness);
  const deliverablePath = await findDeliverable(task, outcome);

  const attachments: Attachment[] = [];
  let deliverableText: string | null = null;
  let rendered: boolean | null = null;
  let consoleErrors: string[] = [];
  let renderEvidence: RenderEvidence | null = null;
  let checks: ChecksSummary | null = null;
  const screenshots: string[] = [];
  const destDir = join(paths.dataDir, "attachments", inboxId);

  if (deliverablePath && existsSync(deliverablePath)) {
    deliverableText = await readFile(deliverablePath, "utf8");
    const rel = `attachments/${inboxId}/artifact.html`;
    attachments.push({ type: "html", src: rel });

    if (persist) {
      await mkdir(destDir, { recursive: true });
      const artifactDest = join(destDir, "artifact.html");
      await copyFile(deliverablePath, artifactDest);

      if (!args.noRender) {
        const suite = suiteFor(task.id);
        const judgeDir = join(destDir, "_judge");
        await mkdir(judgeDir, { recursive: true });
        const shot = join(judgeDir, "shot-full.png");
        // A browser missing from THIS machine says nothing about the artifact, so the
        // criterion is left unmeasured rather than scored zero, and the run, which cost
        // real tokens, is not thrown away over a local tooling gap.
        try {
          const shots = await captureShots(artifactDest, { motionPaths: [], fullPagePath: shot, gpu: suite?.gpu });
          rendered = shots.renderError === null;
          consoleErrors = shots.consoleErrors;
          renderEvidence = shots.evidence ?? null;
          if (existsSync(shot)) {
            const shotRel = `attachments/${inboxId}/_judge/shot-full.png`;
            screenshots.push(shotRel);
            attachments.push({ type: "image", src: shotRel });
          }
        } catch (e) {
          console.error(`  render skipped: ${String(e).split("\n")[0]}`);
        }
        if (suite) {
          checks = await runChecks(suite, artifactDest);
          console.error(checks ? `  checks: ${checks.passed}/${checks.total} passed` : "  checks could not run");
        }
      }
    }
  }

  const judge = buildDeterministicJudge({
    mode: task.mode,
    deliverableText,
    finalOutput: run.finalOutput,
    needles: task.assert.needles,
    needleInOutput: task.assert.needleInOutput,
    expectedToolOrder: task.assert.toolOrder,
    // The case says whether checking the work is part of the job; a task with nothing
    // to run must not cost every harness the same half point.
    expectsSelfVerification: task.assert.selfVerified,
    ...(outcome.trace?.classOrder !== undefined ? { classOrder: outcome.trace.classOrder } : {}),
    status: run.status,
    rendered,
    build: null,
    consoleErrors,
    renderEvidence,
    checks,
    // The same arithmetic for every harness: what the action log says the loop did.
    loop: outcome.trace
      ? {
          writes: outcome.trace.writes,
          toolCalls: outcome.trace.toolCalls,
          duplicateCalls: outcome.trace.duplicateCalls,
          toolErrors: outcome.trace.toolErrors,
          recoveredFromError: outcome.trace.recoveredFromError,
          selfVerified: outcome.trace.selfVerified,
        }
      : null,
    judgedAt: now,
    screenshots,
  });

  return buildInboxEntry({
    caseId: task.id,
    mode: task.mode,
    modelId: model,
    environmentId: args.env,
    harnessId: args.harness,
    attemptNumber: attempt,
    run,
    judge,
    attachments,
    autoVerdict: deterministicVerdict(judge.scores),
    now,
    ...(outcome.trace ? { trace: outcome.trace } : {}),
    ...(outcome.thinking ? { thinking: outcome.thinking } : {}),
    ...(outcome.runContext ? { runContext: outcome.runContext } : {}),
    ...(checks ? { checks } : {}),
  });
}

async function main(): Promise<void> {
  const args = parseArgs(process.argv.slice(2));
  const usage =
    "usage: npm run bench -- (--all | <taskId>...) --model <m> [--model <m2> ...] [--attempts N] [--dry-run] (see scripts/bench.ts)";
  if (args.models.length === 0 || (!args.all && args.ids.length === 0)) {
    console.error(usage);
    process.exit(2);
  }
  if (args.harness !== "refio" && !AGENT_HARNESS_IDS.includes(args.harness)) {
    console.error(`bench: unknown --harness ${args.harness} (known: refio, ${AGENT_HARNESS_IDS.join(", ")})`);
    process.exit(2);
  }

  const scriptDir = dirname(fileURLToPath(import.meta.url)); // benchmark/scripts
  const benchmarkDir = join(scriptDir, "..");
  const paths: Paths = {
    repoRoot: join(benchmarkDir, ".."),
    benchmarkDir,
    e2eDir: join(benchmarkDir, "..", "test_data", "e2e"),
    dataDir: join(benchmarkDir, "data"),
  };

  const tasksFile = JSON.parse(await readFile(join(paths.dataDir, "tasks.json"), "utf8")) as {
    tasks: PlannableTask[];
  };
  const selected = selectTasks(tasksFile.tasks, args.ids, args.all);
  const cases = new Map<string, CatalogCase>(
    (await loadCases(join(paths.repoRoot, "test_data", "e2e_catalog"))).map((l) => [l.case.id, l.case]),
  );
  const plans = selected.map((t) => planTask(t, cases.get(t.id)));
  if (plans.length === 0) {
    console.error("bench: no tasks selected");
    process.exit(1);
  }
  if (args.fromRun && (plans.length !== 1 || args.models.length !== 1)) {
    console.error("bench: --from-run expects exactly one task and one model");
    process.exit(2);
  }

  const count = args.fromRun ? 1 : Math.max(1, args.attempts);
  const lastAttempt = args.startAttempt + count - 1;
  console.error(
    `bench: ${plans.length} task(s) x ${args.models.length} model(s) x ${count} attempt(s), harness ${args.harness}`,
  );
  for (const p of plans) {
    const suite = suiteFor(p.id);
    const source = p.fromCase ? `checks from e2e case (${p.assert.needles.length} needles)` : "no e2e case, no needles";
    console.error(`  ${p.id}: ${suite ? `${suite.checks.length} behaviour checks` : source}`);
  }

  const resultsPath = join(paths.dataDir, "results.json");
  const version = await harnessVersion(args.harness);
  let written = 0;
  let planned = 0;

  for (const model of args.models) {
    // Load the local model with the window this sweep measures at, before anything runs.
    // Ollama allocates the key-value cache when a model loads, so this is what gives an
    // external agent, which has no way to ask for a window, the same one Refio asks for.
    const localModel = ollamaModelName(model);
    const contextWindow = localModel ? args.ollamaCtx : undefined;
    const live = !args.dryRun && !args.fromRun;
    let warmedUp = false;
    if (localModel && live) {
      warmedUp = await warmUpOllama(args.ollamaHost, localModel, args.ollamaCtx);
      console.error(
        warmedUp
          ? `  loaded ${localModel} at ${args.ollamaCtx} tokens of context`
          : `  WARNING: could not load ${localModel} at ${args.ollamaCtx} tokens; the window this run used is unknown`,
      );
    }
    // What exactly the server will serve under this tag: digest, version, sampling defaults.
    const served = localModel && live ? await readServedModel(args.ollamaHost, localModel) : {};

    // Everything a later reader needs to run this attempt again and get a comparable one.
    const runContextFor = (
      promptText: string,
      limits: { timeoutMs: number; maxTurns: number },
      commandLine?: string,
    ): RunContext => ({
      ...(version ? { harnessVersion: version } : {}),
      promptSha256: promptDigest(promptText),
      ...(contextWindow !== undefined && warmedUp ? { contextWindow } : {}),
      ...(args.maxOutputTokens !== undefined ? { maxOutputTokens: args.maxOutputTokens } : {}),
      ...(localModel ? { modelServer: args.ollamaHost } : {}),
      ...served,
      ...(permissionModeOf(args.harness) ? { permissionMode: permissionModeOf(args.harness) } : {}),
      timeoutMs: limits.timeoutMs,
      maxTurns: limits.maxTurns,
      ...(commandLine ? { commandLine } : {}),
      // Only Refio has a tool channel to choose; for the others the field would say nothing.
      ...(args.harness === "refio" && args.nativeTools !== undefined ? { nativeTools: args.nativeTools } : {}),
    });

    for (const task of plans) {
      // Refio keeps the limits every earlier Refio result was measured with; an external
      // agent gets the case's tier limits, or the default without a case.
      const limits = args.harness === "refio" ? DEFAULT_AGENT_LIMITS : limitsForTier(task.tier ?? undefined);
      // The token carries the harness too, so two harnesses running the same model do not
      // write the same filename into the same queue.
      const token = sanitizeModelId(args.harness === "refio" ? model : `${args.harness}-${model}`);
      const promptText = resolveModelTemplate(task.promptTemplate, token);
      const deliverable = task.deliverable ? resolveModelTemplate(task.deliverable, token) : null;
      const fixtureRoot = task.fixtureRoot === "e2e" ? paths.e2eDir : join(benchmarkDir, "fixtures");
      const fixtureDir = task.fixture ? join(fixtureRoot, task.fixture) : null;

      for (let attempt = args.startAttempt; attempt <= lastAttempt; attempt++) {
        console.error(`=== ${task.id} / ${args.harness} / ${model} / attempt ${attempt} ===`);
        const inboxId = makeInboxId(task.id, model, attempt, args.harness);

        // A dry run never starts an agent, for any harness: it says what would run.
        if (args.dryRun) {
          console.error(`  would write inbox entry ${inboxId}; prompt sha256 ${promptDigest(promptText).slice(0, 12)}`);
          console.error(`  deliverable: ${deliverable ?? "the single html file the run produces"}; starting files: ${fixtureDir ?? "none"}`);
          if (args.harness !== "refio") {
            const routing = resolveHarnessRouting(args.harness, model, args.harnessModel, args.ollamaHost, {
              thinking: args.thinking,
              maxOutputTokens: args.maxOutputTokens,
            });
            const agentOpts = { harnessId: args.harness, promptText, fixtureDir, deliverable, routing, limits, progress: true };
            console.error(`  ${buildCommand(agentOpts, "<workdir>", "<workdir>/agent-last-message.txt")}`);
            const envNames = Object.keys(routing.env);
            if (envNames.length > 0) console.error(`  env overrides: ${envNames.join(", ")}`);
          }
          planned++;
          continue;
        }

        let outcome: RunOutcome;
        if (args.fromRun) {
          const runJson: unknown = JSON.parse(await readFile(args.fromRun, "utf8"));
          outcome = {
            runJson,
            deliverablePath: args.artifact ?? null,
            workDir: null,
            trace: await buildTraceForRun({
              harnessId: "refio",
              entryId: inboxId,
              dataDir: paths.dataDir,
              persist: true,
              runJson,
              runJsonSrc: args.fromRun,
              loop: parseRunJson(runJson).loop,
            }),
            thinking: thinkingForRun({ harnessId: "refio", requested: args.thinking, runJson }),
          };
        } else if (args.harness === "refio") {
          const reasoning = refioThinking(args.thinking, args.thinkingLevel);
          const res = await runHeadless({
            repoRoot: paths.repoRoot,
            fixtureDir,
            promptText,
            mode: task.mode,
            model,
            deliverable,
            maxCost: args.maxCost,
            configOverrides: [
              ...refioConfigOverrides(model, args.ollamaHost, contextWindow, args.nativeTools),
              reasoning.override,
            ],
          });
          outcome = {
            runJson: res.runJson,
            deliverablePath: res.deliverablePath,
            workDir: res.workDir,
            runContext: runContextFor(promptText, limits),
            trace: await buildTraceForRun({
              harnessId: "refio",
              entryId: inboxId,
              dataDir: paths.dataDir,
              persist: true,
              runJson: res.runJson,
              runJsonSrc: res.runJsonPath,
              loop: parseRunJson(res.runJson).loop,
            }),
            thinking: thinkingForRun({
              harnessId: "refio",
              requested: reasoning.requested,
              level: reasoning.level,
              runJson: res.runJson,
            }),
          };
        } else {
          const routing = resolveHarnessRouting(args.harness, model, args.harnessModel, args.ollamaHost, {
            thinking: args.thinking,
            maxOutputTokens: args.maxOutputTokens,
          });
          const agentOpts = { harnessId: args.harness, promptText, fixtureDir, deliverable, routing, limits, progress: true };
          const res = await runAgent(agentOpts);
          outcome = {
            runJson: res.runJson,
            deliverablePath: res.deliverablePath,
            workDir: res.workDir,
            runContext: runContextFor(
              promptText,
              limits,
              buildCommand(agentOpts, res.workDir, "<workdir>/agent-last-message.txt"),
            ),
            trace: await buildTraceForRun({
              harnessId: args.harness,
              entryId: inboxId,
              dataDir: paths.dataDir,
              persist: true,
              timedLines: res.timedLines,
              rawLog: res.rawLog,
              source: res.traceSource,
            }),
            thinking: thinkingForRun({ harnessId: args.harness, requested: args.thinking, timedLines: res.timedLines }),
          };
          if (res.deliverablePath === null && res.stderr.trim() !== "") {
            console.error(`  ${args.harness} produced no deliverable; stderr: ${res.stderr.slice(0, 500)}`);
          }
        }
        // Read while the model is still resident: memory, GPU share and the loaded window.
        if (localModel && outcome.runContext) {
          outcome.runContext = { ...outcome.runContext, ...(await readLoadedModel(args.ollamaHost, localModel)) };
        }
        const entry = await buildEntry(task, model, args, attempt, outcome, paths);
        const parsed = InboxEntrySchema.safeParse(entry);
        if (!parsed.success) {
          console.error(`invalid inbox entry ${entry.id}:`, parsed.error.issues[0]?.message);
          process.exit(1);
        }
        console.error(`  built inbox entry: ${entry.id} (status ${parseRunJson(outcome.runJson).status}, verdict ${entry.autoVerdict?.verdict})`);

        // Persist each attempt as soon as it is built: a crash mid-sweep keeps every
        // finished attempt, and re-running redoes only the missing ones (upsertInbox is
        // keyed by id). Re-reading the file each time folds in any concurrent change.
        const file = JSON.parse(await readFile(resultsPath, "utf8"));
        ensureModel(file, entry.modelId);
        ensureEnvironment(file, entry.environmentId);
        ensureHarness(file, entry.harnessId);
        upsertInbox(file, entry);
        await saveResultsAtomic(benchmarkDir, file);
        written++;
      }
    }
  }

  if (args.dryRun) {
    console.error(`\ndry-run: ${planned} attempt(s) planned, no agent started, nothing written.`);
    return;
  }
  console.error(`\nwrote ${written} inbox entry(ies) to ${resultsPath}`);
  console.error("next: npm run judge -- --inbox (strong judges, on request), then review at /admin/queue");
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});
