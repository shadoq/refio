// Runs behaviour checks without an agent and without any model, so it costs nothing.
//
//   npm run checks -- <taskId> <page.html>     check one page, exit 1 when a check fails
//   npm run checks -- --self-test [taskId...]  check the checks themselves
//
// The self-test runs each suite on a page known to be right, where every check must pass,
// and on hollow pages, where every check must fail. A suite that rejects a correct page
// would punish good models, and one that accepts a hollow page measures nothing.
import { mkdtemp, writeFile, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import type { ChecksSummary } from "../../src/schema/results";
import { runChecks, type RunOptions } from "./lib/runner";
import type { CheckSuite } from "./lib/types";
import type { Reference } from "./references/types";
import { SUITES, suiteFor } from "./suites/index";

const PARALLEL_SUITES = 3;

// Pages that look alive to a careless check: one answers every call with nothing, one
// accepts every call and hands back an empty object, one throws whatever it is asked.
const HOLLOW: Record<string, string> = {
  silent: "() => undefined",
  empty: "() => ({})",
  throwing: "() => { throw new Error('not implemented') }",
};

function hollowPage(body: string): string {
  return `<!doctype html><body>nothing here<script>window.bench = new Proxy({}, { get: () => ${body} });</script></body>`;
}

function report(title: string, checks: ChecksSummary): void {
  console.log(`${title}: ${checks.passed}/${checks.total} passed`);
  for (const item of checks.items) console.log(`  ${item.ok ? "ok  " : "FAIL"} ${item.id}${item.note ? ` - ${item.note}` : ""}`);
}

// Set CHECKS_VERBOSE=1 to see each check as it finishes.
async function checkHtml(suite: CheckSuite, html: string, options?: RunOptions): Promise<ChecksSummary> {
  const dir = await mkdtemp(join(tmpdir(), "checks-"));
  try {
    const path = join(dir, "page.html");
    await writeFile(path, html);
    const out = await runChecks(suite, path, options);
    if (!out) throw new Error("no browser available");
    return out;
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
}

async function selfTest(suite: CheckSuite): Promise<boolean> {
  const { reference } = (await import(`./references/${suite.taskId}.ts`)) as { reference: Reference };
  const started = Date.now();
  const good = await checkHtml(suite, reference.html, { prepare: reference.prepare });
  await reference.dispose?.();
  const hollow = await Promise.all(
    Object.entries(HOLLOW).map(async ([name, body]) => {
      const bad = await checkHtml(suite, hollowPage(body));
      return bad.items.filter((item) => item.ok).map((item) => `${name}: ${item.id}`);
    }),
  );
  const accepted = hollow.flat();
  let fine = good.passed === good.total && accepted.length === 0;
  report(`${suite.taskId} [reference]`, good);
  console.log(`  ${accepted.length === 0 ? "ok  " : "FAIL"} hollow pages pass nothing${accepted.length ? ` - accepted ${accepted.join(", ")}` : ""} (${Math.round((Date.now() - started) / 1000)} s)`);
  if (reference.broken) {
    const failed = (await checkHtml(suite, reference.broken.html)).items.filter((item) => !item.ok).map((item) => item.id);
    const exact = failed.sort().join() === [...reference.broken.fails].sort().join();
    console.log(`  ${exact ? "ok  " : "FAIL"} the starting file fails exactly its defects${exact ? "" : ` - failed ${failed.join(", ")}`}`);
    fine = fine && exact;
  }
  return fine;
}

async function main(): Promise<void> {
  const args = process.argv.slice(2);
  if (args[0] === "--self-test") {
    const ids = args.slice(1);
    const suites = ids.length > 0 ? ids.map((id) => suiteFor(id) ?? fail(`no checks for task ${id}`)) : [...SUITES];
    let allFine = true;
    await Promise.all(
      Array.from({ length: PARALLEL_SUITES }, async () => {
        for (let suite = suites.shift(); suite; suite = suites.shift()) if (!(await selfTest(suite))) allFine = false;
      }),
    );
    console.log(allFine ? "self-test OK" : "self-test FAILED");
    process.exit(allFine ? 0 : 1);
  }
  const [taskId, html] = args;
  if (!taskId || !html) fail("usage: npm run checks -- (<taskId> <page.html> | --self-test [taskId...])");
  const suite = suiteFor(taskId) ?? fail(`no checks for task ${taskId}; known: ${SUITES.map((s) => s.taskId).join(", ")}`);
  const checks = await runChecks(suite, resolve(html));
  if (!checks) process.exit(2);
  report(taskId, checks);
  process.exit(checks.passed === checks.total ? 0 : 1);
}

function fail(message: string): never {
  console.error(message);
  process.exit(2);
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});
