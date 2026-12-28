// Runs a suite of behaviour checks on one html page. Every check gets its own freshly
// loaded page, so a check that breaks or freezes the page costs only itself.
import type { Browser, BrowserContext, Page } from "playwright";
import { pathToFileURL } from "node:url";
import { summarizeChecks, type CheckOutcome } from "../../../src/lib/checks/summary";
import { withDeadline } from "../../../src/lib/judge/deadline";
import type { ChecksSummary } from "../../../src/schema/results";
import { launchBrowser } from "./browser";
import { screenshotPixels } from "./pixels";
import type { Check, CheckContext, CheckSuite } from "./types";

const VIEWPORT = { width: 1280, height: 800 };
const LOAD_TIMEOUT_MS = 20_000;
const BENCH_TIMEOUT_MS = 10_000;
const CHECK_TIMEOUT_MS = 20_000;
const SUITE_DEADLINE_MS = 8 * 60_000;

const NO_BENCH = "window.bench did not appear within 10 s";

export interface RunOptions {
  // Installs what a reference page needs before it loads. Real artifacts get nothing.
  prepare?: (context: BrowserContext) => Promise<unknown>;
  only?: string[];
}

function brief(e: unknown): string {
  return String((e as Error)?.message ?? e)
    .split("\n")[0]
    .replace(/^page\.evaluate: (Error: )?/, "")
    .slice(0, 300);
}

function contextFor(page: Page): CheckContext {
  const invoke = (method: string, args: unknown[]) =>
    page.evaluate(
      async ([name, params]) => {
        // eslint-disable-next-line @typescript-eslint/no-explicit-any
        const bench = (window as any).bench;
        if (typeof bench?.[name as string] !== "function") return { error: `bench.${name} is not a function`, missing: true };
        try {
          return { value: await bench[name as string](...(params as unknown[])) };
        } catch (e) {
          return { error: String((e as Error)?.message ?? e), missing: false };
        }
      },
      [method, args] as const,
    ) as Promise<{ value?: unknown; error?: string; missing?: boolean }>;

  return {
    page,
    async call<T>(method: string, ...args: unknown[]): Promise<T> {
      const out = await invoke(method, args);
      if (out.error !== undefined) throw new Error(`bench.${method} threw: ${out.error}`);
      return out.value as T;
    },
    async fails(method, ...args) {
      const out = await invoke(method, args);
      if (out.missing) throw new Error(out.error);
      if (out.error === undefined) throw new Error(`bench.${method} should have thrown an error`);
      return out.error;
    },
    shot: () => screenshotPixels(page),
  };
}

async function openPage(browser: Browser, htmlPath: string, options: RunOptions): Promise<Page> {
  const context = await browser.newContext({ viewport: VIEWPORT, acceptDownloads: true });
  await options.prepare?.(context);
  // The tasks ask for self-contained pages, so nothing outside the file may be reached.
  await context.setOffline(true);
  const page = await context.newPage();
  page.on("dialog", (d) => void d.accept().catch(() => undefined));
  await page.goto(pathToFileURL(htmlPath).href, { waitUntil: "load", timeout: LOAD_TIMEOUT_MS });
  return page;
}

async function runOne(browser: Browser, check: Check, suite: CheckSuite, htmlPath: string, options: RunOptions): Promise<CheckOutcome> {
  const base = { id: check.id, name: check.name };
  let page: Page;
  try {
    page = await openPage(browser, htmlPath, options);
  } catch (e) {
    return { ...base, ok: false, note: `the page did not load: ${brief(e)}` };
  }
  try {
    if (suite.usesBench) {
      try {
        await page.waitForFunction("typeof window.bench === 'object' && window.bench !== null", undefined, { timeout: BENCH_TIMEOUT_MS });
      } catch {
        return { ...base, ok: false, note: NO_BENCH };
      }
    }
    await check.run(contextFor(page));
    return { ...base, ok: true };
  } catch (e) {
    return { ...base, ok: false, note: brief(e) };
  } finally {
    await page.context().close().catch(() => undefined);
  }
}

// Null when no browser could be started: that says something about this machine and
// nothing about the page, so it must not read as a page that failed every check.
export async function runChecks(suite: CheckSuite, htmlPath: string, options: RunOptions = {}): Promise<ChecksSummary | null> {
  let browser: Browser;
  try {
    browser = await launchBrowser(suite.gpu);
  } catch (e) {
    console.error(`  checks skipped: ${brief(e)}`);
    return null;
  }
  const checks = options.only ? suite.checks.filter((c) => options.only!.includes(c.id)) : suite.checks;
  const outcomes: CheckOutcome[] = [];
  const startedAt = Date.now();
  let giveUp: string | null = null;
  try {
    for (const check of checks) {
      if (!giveUp && Date.now() - startedAt > SUITE_DEADLINE_MS) giveUp = "not reached: the checks ran out of time";
      if (giveUp) {
        outcomes.push({ id: check.id, name: check.name, ok: false, note: giveUp });
        continue;
      }
      const limit = (check.timeoutMs ?? CHECK_TIMEOUT_MS) + LOAD_TIMEOUT_MS + BENCH_TIMEOUT_MS;
      const { result, timedOut } = await withDeadline(runOne(browser, check, suite, htmlPath, options), limit, () => ({
        id: check.id,
        name: check.name,
        ok: false,
        note: "the page stopped responding",
      }));
      outcomes.push(result);
      if (process.env.CHECKS_VERBOSE) console.error(`    ${result.ok ? "ok  " : "FAIL"} ${check.id} at ${Date.now() - startedAt} ms${result.note ? ` - ${result.note}` : ""}`);
      // Without its interface no later check can do better, so do not wait for each.
      if (result.note === NO_BENCH) giveUp = NO_BENCH;
      if (timedOut) {
        // A frozen page keeps its renderer busy; the only sure way out is a new browser.
        await withDeadline(browser.close().catch(() => undefined), 5_000, () => undefined);
        browser = await launchBrowser(suite.gpu);
      }
    }
  } finally {
    await withDeadline(browser.close().catch(() => undefined), 5_000, () => undefined);
  }
  return summarizeChecks(suite.version, outcomes, new Date().toISOString());
}
