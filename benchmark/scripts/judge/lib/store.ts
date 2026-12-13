// Load/save helpers that preserve the raw results.json shape so a judge run only
// adds judgeScores to the targeted result (and stability entries), never rewrites
// the whole file with schema defaults.
import { readFile, writeFile, copyFile } from "node:fs/promises";
import { join } from "node:path";
import { TasksFileSchema, type TasksFile, type Criterion } from "../../../src/schema/tasks";
import {
  ResultsFileSchema,
  type JudgeScoreSet,
  type StabilityEntry,
} from "../../../src/schema/results";
import {
  JUDGE_EXCLUDED_CRITERIA,
  mayRecordJudgeError,
} from "../../../src/lib/judge/scoring";
import { mergeStabilityJudges, stabilityKey } from "../../../src/lib/judge/stability-merge";
import { retryWhileLocked } from "../../../src/lib/judge/pool";

export interface RawResult {
  id: string;
  taskId: string;
  modelId: string;
  environmentId: string;
  attachments: Array<{ type: string; src: string }>;
  judgeScores?: JudgeScoreSet[];
  [key: string]: unknown;
}

export interface RawResultsFile {
  results: RawResult[];
  stability?: StabilityEntry[];
  [key: string]: unknown;
}

export async function loadTasks(benchmarkDir: string): Promise<TasksFile> {
  const raw = JSON.parse(await readFile(join(benchmarkDir, "data/tasks.json"), "utf8"));
  return TasksFileSchema.parse(raw);
}

export async function loadRawResults(benchmarkDir: string): Promise<RawResultsFile> {
  return JSON.parse(await readFile(join(benchmarkDir, "data/results.json"), "utf8"));
}

// Active criteria a judge scores: human core + task extra + judge-only criteria,
// minus criteria a judge cannot assess from a static artifact (see
// JUDGE_EXCLUDED_CRITERIA).
export function resolveCriteria(tasks: TasksFile, taskId: string): Criterion[] {
  const task = tasks.tasks.find((t) => t.id === taskId);
  const extra = task?.extraCriteria ?? [];
  return [...tasks.coreCriteria, ...extra, ...tasks.judgeCriteria].filter(
    (c) => !JUDGE_EXCLUDED_CRITERIA.includes(c.id),
  );
}

// Replace this judge's entry on the result (one entry per judge) or append it.
export function upsertJudgeScore(
  result: RawResult,
  set: JudgeScoreSet,
): void {
  const list = result.judgeScores ?? [];
  const filtered = list.filter((s) => s.judgeId !== set.judgeId);
  filtered.push(set);
  result.judgeScores = filtered;
}

// Record a judge failure without destroying a verdict an earlier run produced.
// Returns true if the error entry was written, false if a prior successful entry
// for this judge was kept intact (so a transient CLI failure cannot erase a good
// score). Callers should skip the file write when this returns false.
export function recordJudgeError(result: RawResult, set: JudgeScoreSet): boolean {
  if (!mayRecordJudgeError(result.judgeScores ?? [], set.judgeId)) return false;
  upsertJudgeScore(result, set);
  return true;
}

// Replace a stability entry with the same logical key, or append it. Verdicts
// from judges the new run did not use are carried over (see mergeStabilityJudges).
export function upsertStability(file: RawResultsFile, entry: StabilityEntry): void {
  const list = file.stability ?? [];
  const key = stabilityKey(entry);
  const sameKey = (s: StabilityEntry) => stabilityKey(s) === key;
  const existing = list.find(sameKey);
  const filtered = list.filter((s) => !sameKey(s));
  filtered.push(mergeStabilityJudges(existing, entry));
  file.stability = filtered;
}

// Find a row by id among promoted results and the review queue.
export function findRow(file: RawResultsFile, id: string): RawResult | undefined {
  const inbox = (file.inbox as RawResult[] | undefined) ?? [];
  return file.results.find((r) => r.id === id) ?? inbox.find((r) => r.id === id);
}

// Read results.json again, apply one change to that fresh copy and write it back.
// A judge run lasts hours while other writers (the bench runner appending attempts,
// the review UI promoting rows) keep changing the file; writing back the copy loaded
// at start would erase everything they added in between. Returns what `change`
// returned; nothing is written when it returns false.
export async function updateResults(
  benchmarkDir: string,
  change: (fresh: RawResultsFile) => boolean | void,
): Promise<boolean> {
  const fresh = await loadRawResults(benchmarkDir);
  if (change(fresh) === false) return false;
  await saveResultsAtomic(benchmarkDir, fresh);
  return true;
}

// Validate against the full schema, back up the current file, then write.
export async function saveResultsAtomic(
  benchmarkDir: string,
  file: RawResultsFile,
): Promise<void> {
  ResultsFileSchema.parse(file);
  const path = join(benchmarkDir, "data/results.json");
  try {
    await retryWhileLocked(() => copyFile(path, `${path}.bak`));
  } catch {
    // No existing file to back up (first write) - ignore.
  }
  // A reader such as the dev server can hold the file open for a moment on Windows.
  await retryWhileLocked(() => writeFile(path, `${JSON.stringify(file, null, 2)}\n`));
}
