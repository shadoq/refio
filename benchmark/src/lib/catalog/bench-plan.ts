// What one benchmark run of a task needs, decided before anything runs. The task list and
// the prompt always come from data/tasks.json: that file is the benchmark. An e2e catalog
// case with the same id only contributes what the automatic score checks (needles, the
// expected tool order), the starting files and the expected deliverable
// name; its own prompt is never sent. A task without a case names its deliverable and
// starting files itself; one that names no deliverable has its artifact found by what
// appeared in the work dir. Pure, no IO.
import type { CatalogCase } from "@e2e/schema/case";

export interface PlannableTask {
  id: string;
  systemPrompt: string;
  hidden?: boolean;
  deliverable?: string;
  fixture?: string;
  tier?: CatalogCase["tier"];
}

export interface BenchTask {
  id: string;
  // The prompt with {{MODEL_ID}} still in it.
  promptTemplate: string;
  mode: "AGENT" | "PLAN" | "CHAT";
  // Expected deliverable filename with {{MODEL_ID}}, or null when the case names none.
  deliverable: string | null;
  // Starting files, relative to the root named by fixtureRoot, or null for an empty work
  // dir. A case keeps its files with the e2e tests, a task without one in benchmark/fixtures.
  fixture: string | null;
  fixtureRoot: "e2e" | "benchmark";
  tier: CatalogCase["tier"] | null;
  assert: {
    needles: CatalogCase["assert"]["needles"];
    needleInOutput: CatalogCase["assert"]["needleInOutput"];
    toolOrder: string[];
    selfVerified: boolean;
  };
  // Whether an e2e case supplied the checks above.
  fromCase: boolean;
}

// The tasks a run covers: the ids asked for, in that order, or with `all` every task that
// is not hidden. An unknown id is an error, so a typo never silently measures nothing.
export function selectTasks<T extends PlannableTask>(tasks: T[], ids: string[], all: boolean): T[] {
  if (all) return tasks.filter((t) => t.hidden !== true);
  const unknown = ids.filter((id) => !tasks.some((t) => t.id === id));
  if (unknown.length > 0) throw new Error(`unknown task id(s) in data/tasks.json: ${unknown.join(", ")}`);
  return ids.map((id) => tasks.find((t) => t.id === id)!);
}

export function planTask(task: PlannableTask, c: CatalogCase | undefined): BenchTask {
  if (!c) {
    return {
      id: task.id,
      promptTemplate: task.systemPrompt,
      mode: "AGENT",
      deliverable: task.deliverable ?? null,
      fixture: task.fixture ?? null,
      fixtureRoot: "benchmark",
      tier: task.tier ?? null,
      assert: { needles: [], needleInOutput: null, toolOrder: [], selfVerified: false },
      fromCase: false,
    };
  }
  // Every benchmark result is something a person can open: an html page and its
  // screenshots. A case scored only by a test suite, or a read-only analysis, leaves
  // nothing to look at, so it belongs to the e2e tests, not to the benchmark.
  if (c.mode !== "AGENT" || !c.deliverable || !/\.html?$/i.test(c.deliverable)) {
    throw new Error(
      `task ${task.id}: its e2e case produces ${c.deliverable ?? "no file"} in ${c.mode} mode, ` +
        "but a benchmark task must produce one html page",
    );
  }
  return {
    id: task.id,
    promptTemplate: task.systemPrompt,
    mode: c.mode,
    deliverable: c.deliverable ?? null,
    fixture: c.fixture,
    fixtureRoot: "e2e",
    tier: c.tier,
    assert: {
      needles: c.assert.needles,
      needleInOutput: c.assert.needleInOutput,
      toolOrder: c.assert.toolOrder,
      selfVerified: c.assert.selfVerified === true,
    },
    fromCase: true,
  };
}
