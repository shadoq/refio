// @vitest-environment node
import { describe, it, expect } from "vitest";
import { commonTaskIds } from "@/lib/stats";

const run = (
  modelId: string,
  taskId: string,
  harnessId = "refio",
  environmentId = "dgx-local",
) => ({
  modelId,
  environmentId,
  harnessId,
  taskId,
});

const tasks = [
  { id: "snake" },
  { id: "todo-app" },
  { id: "chess" },
  { id: "secret", hidden: true },
];

describe("commonTaskIds", () => {
  // A model that skipped one task must not knock that task out for everybody, while a
  // task only one model has run must not count as ground they share.
  it("keeps the tasks most models have run, in task file order", () => {
    const results = [
      run("a", "todo-app"),
      run("a", "snake"),
      run("a", "chess"),
      run("b", "snake"),
      run("b", "todo-app"),
      run("c", "snake"),
    ];
    expect(commonTaskIds(results, tasks)).toEqual(["snake", "todo-app"]);
  });

  it("does not count a task run by exactly half of the models", () => {
    const results = [run("a", "snake"), run("a", "chess"), run("b", "snake")];
    expect(commonTaskIds(results, tasks)).toEqual(["snake"]);
  });

  // The same model on two machines is two rows in the leaderboard, so each must
  // have the task for it to count as common.
  it("treats each environment of a model as its own row", () => {
    const results = [
      run("a", "snake"),
      run("a", "chess"),
      run("a", "snake", "refio", "cloud"),
      run("b", "snake"),
    ];
    expect(commonTaskIds(results, tasks)).toEqual(["snake"]);
  });

  // External agents are a reference track run on a handful of tasks; letting them
  // shrink the set would hide tasks every Refio model has.
  it("ignores runs of external harnesses", () => {
    const results = [run("a", "snake"), run("a", "chess"), run("a", "snake", "claude-code")];
    expect(commonTaskIds(results, tasks)).toEqual(["snake", "chess"]);
  });

  it("never counts a hidden task", () => {
    const results = [run("a", "snake"), run("a", "secret")];
    expect(commonTaskIds(results, tasks)).toEqual(["snake"]);
  });

  it("is empty when there are no runs", () => {
    expect(commonTaskIds([], tasks)).toEqual([]);
  });
});
