// @vitest-environment node
import { describe, it, expect, beforeEach } from "vitest";
import { mkdtemp, mkdir, readFile, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { loadRawResults, updateResults, findRow, upsertJudgeScore, recordJudgeError } from "../store";

const entry = (id: string) => ({
  id,
  taskId: "todo",
  modelId: "ollama/qwen4:latest",
  environmentId: "dgx-local",
  attemptNumber: 1,
  durationMs: 1000,
  attachments: [{ type: "html", src: `attachments/${id}/artifact.html` }],
  judgeScores: [],
  runAt: "2026-12-09T12:00:00.000Z",
  createdAt: "2026-12-09T12:00:00.000Z",
});

const judgeSet = (judgeId: string, error: string | null = null) => ({
  judgeId,
  judgeModel: error ? "" : "m",
  judgedAt: "2026-12-09T13:00:00.000Z",
  scores: error ? [] : [{ criterionId: "compliance", value: 4 }],
  error,
});

let dir: string;

async function writeResults(inbox: unknown[]) {
  await writeFile(
    join(dir, "data/results.json"),
    JSON.stringify({
      version: 1,
      models: [{ id: "ollama/qwen4:latest", name: "Qwen", provider: "ollama" }],
      environments: [{ id: "dgx-local", name: "DGX", type: "local" }],
      results: [],
      inbox,
    }),
  );
}

beforeEach(async () => {
  dir = await mkdtemp(join(tmpdir(), "judge-store-"));
  await mkdir(join(dir, "data"));
});

// A judge run takes hours while the bench runner keeps appending attempts to the
// same file. Each verdict must land in the file as it is now, not in the copy the
// judge loaded at start, or the attempts added meanwhile disappear.
describe("updateResults", () => {
  it("keeps attempts another writer appended after the judge loaded the file", async () => {
    await writeResults([entry("a")]);
    const atStart = await loadRawResults(dir);

    // The bench runner appends attempt "b" while the judge is still scoring "a".
    await writeResults([entry("a"), entry("b")]);

    const set = judgeSet("codex");
    upsertJudgeScore(findRow(atStart, "a")!, set);
    await updateResults(dir, (fresh) => upsertJudgeScore(findRow(fresh, "a")!, set));

    const saved = JSON.parse(await readFile(join(dir, "data/results.json"), "utf8"));
    expect(saved.inbox.map((r: { id: string }) => r.id)).toEqual(["a", "b"]);
    expect(saved.inbox[0].judgeScores[0].judgeId).toBe("codex");
  });

  it("writes nothing when the change declines, such as an error over a good score", async () => {
    await writeResults([{ ...entry("a"), judgeScores: [judgeSet("codex")] }]);
    const before = await readFile(join(dir, "data/results.json"), "utf8");

    const wrote = await updateResults(dir, (fresh) =>
      recordJudgeError(findRow(fresh, "a")!, judgeSet("codex", "timeout")),
    );

    expect(wrote).toBe(false);
    expect(await readFile(join(dir, "data/results.json"), "utf8")).toBe(before);
  });
});
