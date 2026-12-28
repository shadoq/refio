// @vitest-environment node
// A check may only use what the prompt promised: a model cannot implement a function it
// was never told about, and would lose points for it.
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, it, expect } from "vitest";
import { TasksFileSchema } from "@/schema/tasks";
import { SUITES } from "../suites/index";

const root = join(__dirname, "../../..");
const { tasks } = TasksFileSchema.parse(JSON.parse(readFileSync(join(root, "data/tasks.json"), "utf8")));

describe.each(SUITES.map((suite) => [suite.taskId, suite] as const))("behaviour checks of %s", (taskId, suite) => {
  const task = tasks.find((t) => t.id === taskId);
  const source = readFileSync(join(root, `scripts/checks/suites/${taskId}.ts`), "utf8");

  it("belong to a task of the benchmark that names its deliverable", () => {
    expect(task?.deliverable).toMatch(/\.html$/);
    expect(task?.systemPrompt).toContain(task?.deliverable);
  });

  it("have unique ids, which results refer to", () => {
    expect(new Set(suite.checks.map((c) => c.id)).size).toBe(suite.checks.length);
  });

  it("call only functions that the prompt describes", () => {
    const called = [...source.matchAll(/\b(?:call|fails)(?:<[^(]*>)?\(\s*"(\w+)"/g)].map((m) => m[1]);
    expect(called.length > 0).toBe(suite.usesBench);
    expect([...new Set(called)].filter((name) => !task?.systemPrompt.includes(`\`${name}(`))).toEqual([]);
  });

  it("find the task's starting files", () => {
    if (task?.fixture) expect(existsSync(join(root, "fixtures", task.fixture, task.deliverable!))).toBe(true);
  });
});
