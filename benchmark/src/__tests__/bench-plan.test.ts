// @vitest-environment node
import { describe, it, expect } from "vitest";
import { CatalogCaseSchema } from "@e2e/schema/case";
import { planTask, selectTasks } from "@/lib/catalog/bench-plan";

const chip8Case = CatalogCaseSchema.parse({
  id: "games-chip8-emulator",
  title: "CHIP-8",
  category: "games",
  tier: "hard",
  mode: "AGENT",
  deliverable: "chip8_{{MODEL_ID}}_01.html",
  fixture: "fixtures/chip8-emulator",
  assert: { toolOrder: ["create_new_file"], needles: [{ regex: "<canvas" }] },
  judge: { criteria: ["a CHIP-8 emulator"] },
  review: { description: "CHIP-8" },
});

const tasks = [
  { id: "snake", systemPrompt: "Write snake to snake_{{MODEL_ID}}_01.html" },
  { id: "games-chip8-emulator", systemPrompt: "The prompt as edited in tasks.json" },
  { id: "voxel-frontier", systemPrompt: "voxel", hidden: true },
];

describe("planTask", () => {
  it("sends the prompt from tasks.json even when the e2e case has its own", () => {
    const plan = planTask(tasks[1], chip8Case);
    expect(plan.promptTemplate).toBe("The prompt as edited in tasks.json");
  });

  it("takes the automatic checks, starting files and deliverable from the e2e case", () => {
    const plan = planTask(tasks[1], chip8Case);
    expect(plan.fromCase).toBe(true);
    expect(plan.assert.needles).toEqual([{ regex: "<canvas" }]);
    expect(plan.assert.toolOrder).toEqual(["create_new_file"]);
    expect(plan.fixture).toBe("fixtures/chip8-emulator");
    expect(plan.deliverable).toBe("chip8_{{MODEL_ID}}_01.html");
    expect(plan.tier).toBe("hard");
  });

  it("runs a task without an e2e case with no checks, an empty work dir and no named deliverable", () => {
    const plan = planTask(tasks[0], undefined);
    expect(plan).toMatchObject({
      fromCase: false,
      mode: "AGENT",
      deliverable: null,
      fixture: null,
      tier: null,
      assert: { needles: [], needleInOutput: null, toolOrder: [], selfVerified: false },
    });
  });
});

describe("planTask on a task that describes itself", () => {
  const repair = { id: "repair", systemPrompt: "Repair tracker.html", deliverable: "tracker.html", fixture: "repair", tier: "stress" as const };

  it("uses the task's own deliverable, starting files and tier when there is no e2e case", () => {
    expect(planTask(repair, undefined)).toMatchObject({ deliverable: "tracker.html", fixture: "repair", fixtureRoot: "benchmark", tier: "stress" });
  });

  it("looks for the starting files of an e2e case next to the e2e tests", () => {
    expect(planTask(tasks[1], chip8Case).fixtureRoot).toBe("e2e");
  });
});

describe("planTask refuses a task with nothing to look at", () => {
  const base = { title: "t", category: "multi-file", tier: "medium", judge: { criteria: ["x"] }, review: { description: "d" } };

  it("refuses a case whose deliverable is not an html page", () => {
    const moduleCase = CatalogCaseSchema.parse({
      ...base,
      id: "multi-file-x",
      mode: "AGENT",
      deliverable: "src/server.js",
      fixture: "fixtures/notes-api",
      assert: { buildCmd: "node --test" },
    });
    expect(() => planTask({ id: "multi-file-x", systemPrompt: "p" }, moduleCase)).toThrow(/html/);
  });

  it("refuses a read-only case that produces no file at all", () => {
    const planCase = CatalogCaseSchema.parse({ ...base, id: "analysis", mode: "PLAN", fixture: "fixtures/a", assert: {} });
    expect(() => planTask({ id: "analysis", systemPrompt: "p" }, planCase)).toThrow(/html/);
  });
});

describe("selectTasks", () => {
  it("keeps the order the ids were given in", () => {
    expect(selectTasks(tasks, ["games-chip8-emulator", "snake"], false).map((t) => t.id)).toEqual([
      "games-chip8-emulator",
      "snake",
    ]);
  });

  it("with all takes every task that is not hidden", () => {
    expect(selectTasks(tasks, [], true).map((t) => t.id)).toEqual(["snake", "games-chip8-emulator"]);
  });

  it("refuses an id that is not in tasks.json instead of measuring nothing", () => {
    expect(() => selectTasks(tasks, ["snake", "snak"], false)).toThrow(/snak/);
  });
});
