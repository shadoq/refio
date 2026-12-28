#!/usr/bin/env node
// Runs the same e2e scenarios with the same model on two (or more) model servers, strictly one after
// the other, and compares how the servers behaved. For each scenario: the first server loads the
// model, runs the scenario and frees the model; then the next one does the same. A recording proxy
// between Refio and the server keeps every request, answer and its timing.
//
// CONSENT: every run spends GPU time and writes into throwaway projects (via e2e-run.sh). A person
// approves the concrete command first; --dry-run only prints the order of the runs.
//
// Usage:
//   node tools/e2e/compare-providers.mjs --target <provider>/<model>@<host[:port]> --target ... \
//        [options] (<scenario id>... | --category C [--filter ERE] | --filter ERE)
//
//   --target T        a server and a model, in the order they run; provider: infergenic or ollama
//   --runs N          repeat every scenario N times on each server (default 1)
//   --ctx N           context window for all of them (default 65536)
//   --reasoning R     off, low, medium or high, set explicitly for all of them (default off): left
//                     alone, one server may think and the other not
//   --out DIR         where results go (default: a new folder in the temp directory)
//   --max-cost, --cli, --auto-approve, --config   passed on to e2e-run.sh
//   --dry-run         print the order of the runs and stop; contacts no server
//
// Output in DIR: compare.md, compare.json, and per server <n>-<provider>/ with results.jsonl and
// run.json files (as from e2e-run.sh) and calls/<scenario>__<run>.jsonl - every request and answer in
// full, prompts included. An Infergenic with an API key: set INFERGENIC_API_KEY, and the key in Refio.
//
// Example:
//   node tools/e2e/compare-providers.mjs --target infergenic/qwen4:35b-a3b@192.168.5.60 \
//        --target ollama/qwen4:35b-a3b@192.168.5.60 --category showcase --filter '^showcase-game-'
import { spawn, execFileSync } from "node:child_process";
import { appendFileSync, existsSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { basename, dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { startRecorder } from "./lib/provider-recorder.mjs";
import { free, parseTarget, SERVERS } from "./lib/model-servers.mjs";
import { report } from "./lib/provider-report.mjs";

const HERE = dirname(fileURLToPath(import.meta.url));
const REASONING = ["off", "low", "medium", "high"];

export function parseArgs(argv) {
  const o = { targets: [], scenarios: [], runs: 1, contextTokens: 65536, reasoning: "off", extra: [], select: [], dryRun: false };
  for (let i = 0; i < argv.length; i++) {
    const flag = argv[i];
    const value = () => {
      if (argv[i + 1] === undefined) throw new Error(`${flag} needs a value`);
      return argv[++i];
    };
    const count = () => {
      const n = Number(value());
      if (!Number.isInteger(n) || n < 1) throw new Error(`${flag} needs a whole number above 0`);
      return n;
    };
    if (flag === "--target") o.targets.push(parseTarget(value()));
    else if (flag === "--runs") o.runs = count();
    else if (flag === "--ctx") o.contextTokens = count();
    else if (flag === "--reasoning") o.reasoning = value().toLowerCase();
    else if (flag === "--out") o.out = resolve(value());
    else if (flag === "--category" || flag === "--filter") o.select.push(flag, value());
    else if (["--max-cost", "--cli", "--auto-approve", "--config"].includes(flag)) {
      o.extra.push(flag, value());
      if (/context_size=/.test(o.extra.at(-1))) throw new Error("set the context window with --ctx, so that every server gets the same one");
    }
    else if (flag === "--dry-run") o.dryRun = true;
    else if (flag === "-h" || flag === "--help") o.help = true;
    else if (flag.startsWith("-")) throw new Error(`unknown flag: ${flag}`);
    else o.scenarios.push(flag);
  }
  if (o.help) return o;
  if (o.targets.length < 2) throw new Error("give at least two --target");
  if (!REASONING.includes(o.reasoning)) throw new Error(`--reasoning is one of ${REASONING.join(", ")}`);
  if (!o.scenarios.length === !o.select.length) throw new Error("choose scenarios: ids, or --category / --filter");
  o.targets.forEach((t, i) => (t.label = `${i + 1}-${t.provider}`));
  return o;
}

/** Every run in order: a scenario goes through all servers before the next one starts. */
export function schedule({ targets, scenarios, runs }) {
  const order = [];
  for (let run = 1; run <= runs; run++) {
    for (const scenario of scenarios) for (const target of targets) order.push({ scenario, run, target });
  }
  return order;
}

export async function compare(o, runScenario, log = (line) => console.error(line)) {
  for (const t of o.targets) {
    const { id, names, details } = await SERVERS[t.provider].find(t);
    if (!id) throw new Error(`${t.label} (${t.url}) has no model ${t.model}. It has: ${names.join(", ") || "none"}`);
    Object.assign(t, { id, details });
  }
  for (const t of o.targets) await free(t, o.wait);

  const rows = [];
  for (const { scenario, run, target: t } of schedule(o)) {
    log(`> ${scenario} run ${run} on ${t.label} (${t.model} at ${t.url})`);
    const dir = join(o.out, t.label);
    const name = `${basename(scenario, ".json")}__${run}`;
    mkdirSync(join(dir, "calls"), { recursive: true });
    const row = { scenario, run, target: t.label, loadMs: null, verdict: "FAIL", calls: [] };
    try {
      const others = await SERVERS[t.provider].loaded(t);
      if (others.length) row.note = `also in memory: ${others.join(", ")}`;
      const started = performance.now();
      const warning = await SERVERS[t.provider].load(t, o.contextTokens);
      row.loadMs = Math.round(performance.now() - started);
      if (warning) row.note = [row.note, warning].filter(Boolean).join("; ");
      if (row.note) log(`  WARN ${row.note}`);

      const recorder = await startRecorder({
        target: t.url,
        onCall: (call) => {
          row.calls.push(call);
          appendFileSync(join(dir, "calls", `${name}.jsonl`), JSON.stringify(call) + "\n");
        },
      });
      try {
        const { note, ...outcome } = await runScenario({ ...o, target: t, scenario, run, dir, url: recorder.url });
        Object.assign(row, outcome, { note: [row.note, note].filter(Boolean).join("; ") });
      } finally {
        await recorder.close();
      }
    } catch (e) {
      row.reasons = [e.message];
      log(`  ${e.message}`);
    }
    rows.push(row);
    const result = { targets: o.targets, contextTokens: o.contextTokens, reasoning: o.reasoning, rows };
    writeFileSync(join(o.out, "compare.md"), report(result));
    // The full requests and answers are in calls/; here only their numbers.
    writeFileSync(join(o.out, "compare.json"),
      JSON.stringify(result, (key, value) => (key === "request" || key === "answer" ? undefined : value), 2) + "\n");
    // Not in the try: with the model still in memory the next server would not get the whole card.
    await free(t, o.wait);
  }
  return rows;
}

/** Git's own bash: on Windows a plain `bash` may be the Linux subsystem, without this checkout's tools. */
function bash() {
  if (process.platform !== "win32") return "bash";
  const git = execFileSync("git", ["--exec-path"], { encoding: "utf8" }).trim();
  const found = resolve(git, "../../../bin/bash.exe");
  return existsSync(found) ? found : "bash";
}

function runE2e({ target, scenario, run, dir, url, contextTokens, reasoning, extra }) {
  const args = [
    join(HERE, "e2e-run.sh").replaceAll("\\", "/"), "--model", `${target.provider}/${target.model}`, "--ollama-ctx", String(contextTokens),
    ...SERVERS[target.provider].runnerArgs(url, contextTokens),
    "--config", `general.reasoning_effort=${reasoning.toUpperCase()}`, ...extra, scenario,
  ];
  const env = { ...process.env, E2E_OUT_DIR: dir.replaceAll("\\", "/"), E2E_RUN_INDEX: String(run) };
  return new Promise((done, failed) => {
    const results = join(dir, "results.jsonl");
    const lines = () => (existsSync(results) ? readFileSync(results, "utf8").split("\n").filter(Boolean) : []);
    const before = lines().length;
    const child = spawn(bash(), args, { env, stdio: ["ignore", 2, 2] });
    child.on("error", failed);
    child.on("close", (code) => {
      const record = lines()[before];
      if (!record) return done({ verdict: "FAIL", reasons: [`e2e-run.sh ended with ${code} and no result`] });
      const { verdict, reasons, durationMs, failure_mode, iterations, scenario: id } = JSON.parse(record);
      const elsewhere = otherProviders(join(dir, `${id}__${args[2].replace(/[/:]/g, "-")}__${run}.run.json`), target.provider);
      if (elsewhere) console.error(`  WARN ${elsewhere}`);
      done({ ...(elsewhere && { note: elsewhere }), verdict, reasons: [reasons].flat().filter(Boolean), durationMs, failureMode: failure_mode, iterations });
    });
  });
}

/** Refio can ask another server for a side job (vectors, a judge); on the same card that spoils the timing. */
function otherProviders(runJson, provider) {
  if (!existsSync(runJson)) return "";
  const others = (JSON.parse(readFileSync(runJson, "utf8")).apiLogs ?? []).filter((c) => c.provider !== provider);
  return others.length ? `Refio also called ${[...new Set(others.map((c) => `${c.provider}/${c.model}`))].join(", ")}` : "";
}

function selected(select) {
  const args = [join(HERE, "e2e-run.sh").replaceAll("\\", "/"), "--list", "--json", ...select];
  const ids = JSON.parse(execFileSync(bash(), args, { encoding: "utf8", maxBuffer: 1 << 26 })).map((s) => s.id);
  if (!ids.length) throw new Error(`no scenario matches ${select.join(" ")}`);
  return ids;
}

async function main() {
  const o = parseArgs(process.argv.slice(2));
  if (o.help) {
    const head = readFileSync(fileURLToPath(import.meta.url), "utf8").split("\n").slice(1);
    console.log(head.slice(0, head.findIndex((l) => !l.startsWith("//"))).map((l) => l.replace(/^\/\/ ?/, "")).join("\n"));
    return;
  }
  if (o.select.length) o.scenarios = selected(o.select);
  if (o.dryRun) {
    for (const { scenario, run, target } of schedule(o)) console.log(`${scenario} run ${run}: ${target.provider}/${target.model} at ${target.url}`);
    return;
  }
  o.out ??= mkdtempSync(join(tmpdir(), "refio-compare-"));
  mkdirSync(o.out, { recursive: true });
  // Rows of an earlier comparison would mix with these.
  if (existsSync(join(o.out, "compare.json"))) throw new Error(`${o.out} already holds a comparison, choose another --out`);
  await compare(o, runE2e);
  console.log(readFileSync(join(o.out, "compare.md"), "utf8"));
  console.log(`Saved in ${o.out}`);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch((e) => {
    console.error(`ERROR: ${e.message}`);
    process.exit(2);
  });
}
