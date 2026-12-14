import type { TasksFile, Criterion } from "@/schema/tasks";
import type { Result, ResultsFile, Model, Environment, Harness } from "@/schema/results";
import { estimateTokenProcessing } from "@/lib/tokenSpeed";
import { modelStability } from "@/lib/stabilityView";
import {
  aggregateJudgeScores,
  weightedNormalized,
  JUDGE_EXCLUDED_CRITERIA,
} from "@/lib/judge/scoring";

export interface LeaderboardRow {
  modelId: string;
  environmentId: string;
  harnessId: string;
  model: Model;
  environment: Environment;
  harness: Harness;
  attemptCount: number;
  tasksEvaluated: number;
  avgScore: number;
  totalCostUsd: number | null;
  avgCostUsd: number | null;
  avgDurationMs: number | null;
  avgEstimatedPrefillMs: number | null;
  avgEstimatedDecodeMs: number | null;
  avgEstimatedLlmMs: number | null;
  avgPrefillTokensPerSecond: number | null;
  avgDecodeTokensPerSecond: number | null;
  passRate: number;
  avgWorksOutOfBoxScore: number | null;
  avgComplianceScore: number | null;
  reliabilityScore: number | null;
  firstShotScore: number | null;
  firstShotSuccess: boolean | null;
  localViabilityScore: number | null;
  localQualityRatio: number | null;
  judgeAvgScore: number | null;
  judgedAttempts: number;
  stabilityScore: number | null;
  refioScore: number | null;
  // Quality (human and judge halves) per task the row ran, before stability.
  taskQuality: Record<string, number>;
}

// 3 of 6: it works, even if with visible defects.
const PASS_THRESHOLD = 0.5;
const FIRST_SHOT_CRITERION_ID = "works_out_of_box";
const COMPLIANCE_CRITERION_ID = "compliance";

export function normalizeScore(value: number, scaleValues: number[]): number {
  const max = Math.max(...scaleValues);
  if (max === 0) return 0;
  return value / max;
}

// A task flagged `hidden` is dropped from the public results view and from every
// measurement. Admin views keep the raw list so the flag stays toggleable.
export function visibleTasks<T extends { hidden?: boolean }>(tasks: T[]): T[] {
  return tasks.filter((task) => task.hidden !== true);
}

// The tasks more than half of the models have run, in task file order: the ground on
// which they can be compared. A majority rather than every model, so one model that
// skipped a task does not drop it for all, and a task run on one model alone stays
// out. Each (model, environment) pair counts on its own, as it is its own leaderboard
// row. Only the Refio track counts: external agents are a reference run
// on a few tasks and would otherwise shrink the set for every model.
export function commonTaskIds(
  results: { modelId: string; environmentId: string; harnessId: string; taskId: string }[],
  tasks: { id: string; hidden?: boolean }[],
): string[] {
  const byRow = new Map<string, Set<string>>();
  for (const r of results) {
    if (r.harnessId !== "refio") continue;
    const key = `${r.modelId}|${r.environmentId}`;
    const set = byRow.get(key) ?? new Set<string>();
    set.add(r.taskId);
    byRow.set(key, set);
  }
  if (byRow.size === 0) return [];
  const rows = [...byRow.values()];
  return visibleTasks(tasks)
    .map((t) => t.id)
    .filter((id) => rows.filter((set) => set.has(id)).length * 2 > rows.length);
}

// Drop results whose task is hidden so leaderboards and charts never count them.
// A result whose taskId is unknown is kept - only known-hidden tasks are excluded.
export function excludeHiddenResults(results: Result[], tasks: TasksFile): Result[] {
  const hidden = new Set(tasks.tasks.filter((t) => t.hidden === true).map((t) => t.id));
  if (hidden.size === 0) return results;
  return results.filter((r) => !hidden.has(r.taskId));
}

export function getResultCriterionScore(
  result: Result,
  tasks: TasksFile,
  criterionId: string,
): number | null {
  const task = tasks.tasks.find((t) => t.id === result.taskId);
  const criterion =
    tasks.coreCriteria.find((c) => c.id === criterionId) ??
    task?.extraCriteria.find((c) => c.id === criterionId);
  const score = result.scores.find((s) => s.criterionId === criterionId);
  if (!criterion || !score) return null;
  return normalizeScore(score.value, criterion.scale.values);
}

// Criteria a strong judge scores for a task: human core + task extra + judge-only,
// minus criteria a judge cannot assess from a static artifact.
export function judgeCriteriaForTask(tasks: TasksFile, taskId: string): Criterion[] {
  const task = tasks.tasks.find((t) => t.id === taskId);
  return [...tasks.coreCriteria, ...(task?.extraCriteria ?? []), ...tasks.judgeCriteria].filter(
    (c) => !JUDGE_EXCLUDED_CRITERIA.includes(c.id),
  );
}

// Overall judge score for one result: the judge aggregate (median per criterion),
// weighted-normalized like the human score. Null when no judge scored it.
export function getResultJudgeScore(result: Result, tasks: TasksFile): number | null {
  const sets = (result.judgeScores ?? []).filter((s) => s.error == null);
  if (sets.length === 0) return null;
  const aggregate = aggregateJudgeScores(sets);
  return weightedNormalized(aggregate, judgeCriteriaForTask(tasks, result.taskId));
}

export function normalizeResult(result: Result, tasks: TasksFile): number {
  const task = tasks.tasks.find((t) => t.id === result.taskId);
  const allCriteria = new Map<string, Criterion>([
    ...tasks.coreCriteria.map((c): [string, Criterion] => [c.id, c]),
    ...(task?.extraCriteria ?? []).map((c): [string, Criterion] => [c.id, c]),
  ]);

  const weightedScores: Array<{ value: number; weight: number }> = [];
  for (const score of result.scores) {
    const criterion = allCriteria.get(score.criterionId);
    if (!criterion) continue;
    weightedScores.push({
      value: normalizeScore(score.value, criterion.scale.values),
      weight: criterion.weight,
    });
  }

  const totalWeight = weightedScores.reduce((sum, score) => sum + score.weight, 0);
  if (totalWeight === 0) return 0;
  return (
    weightedScores.reduce((sum, score) => sum + score.value * score.weight, 0) /
    totalWeight
  );
}

function standardDeviation(values: number[]): number {
  if (values.length < 2) return 0;
  const mean = values.reduce((a, b) => a + b, 0) / values.length;
  const variance =
    values.reduce((sum, value) => sum + (value - mean) ** 2, 0) / values.length;
  return Math.sqrt(variance);
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value));
}

function avgNullable(values: Array<number | null>): number | null {
  const nums = values.filter((value): value is number => value != null);
  if (nums.length === 0) return null;
  return nums.reduce((a, b) => a + b, 0) / nums.length;
}

function compareNullableDesc(a: number | null, b: number | null): number {
  return (b ?? -1) - (a ?? -1);
}

// How much of the quality an entirely unstable model keeps. Stability can take away
// at most the rest, and never adds to the quality itself.
const REFIO_STABILITY_FLOOR = 0.8;
// The human score is the owner's own verdict; the judges are a second opinion.
const REFIO_HUMAN_WEIGHT = 2 / 3;

// Single 0-1 indicator: human quality weighted 2/3 and judge quality 1/3 (human alone
// when no judge scored the row), scaled by cross-attempt stability. Multiplying keeps a
// model that fails the same way every time from earning points for consistency.
// Null without a stability measurement - a missing one is not a perfect one.
export function refioScore(
  human: number,
  judge: number | null,
  stability: number | null,
): number | null {
  if (stability == null) return null;
  return blendQuality(human, judge) * stabilityFactor(stability);
}

function blendQuality(human: number, judge: number | null): number {
  return judge == null
    ? human
    : human * REFIO_HUMAN_WEIGHT + judge * (1 - REFIO_HUMAN_WEIGHT);
}

function stabilityFactor(stability: number): number {
  return REFIO_STABILITY_FLOOR + (1 - REFIO_STABILITY_FLOOR) * stability;
}

export function leaderboardRowKey(
  row: Pick<LeaderboardRow, "modelId" | "environmentId" | "harnessId">,
): string {
  return `${row.modelId}::${row.environmentId}::${row.harnessId}`;
}

// Refio Score as a share of the leader, keyed by leaderboardRowKey. Each task's
// quality is first divided by the best quality any row reached on that task, so a
// hard task lowers nobody who did as well as possible on it. Unlike the absolute
// score this moves whenever a stronger model or a new task arrives. Rows without a
// stability measurement are left out, as they are from the absolute score.
export function leaderRelativeScores(
  rows: Array<
    Pick<LeaderboardRow, "modelId" | "environmentId" | "harnessId" | "taskQuality" | "stabilityScore">
  >,
): Map<string, number> {
  const bestByTask = new Map<string, number>();
  for (const row of rows) {
    for (const [taskId, q] of Object.entries(row.taskQuality)) {
      bestByTask.set(taskId, Math.max(bestByTask.get(taskId) ?? 0, q));
    }
  }

  const raw = new Map<string, number>();
  for (const row of rows) {
    const tasks = Object.entries(row.taskQuality);
    if (row.stabilityScore == null || tasks.length === 0) continue;
    const adjusted =
      tasks.reduce((sum, [taskId, q]) => {
        const best = bestByTask.get(taskId) ?? 0;
        return sum + (best > 0 ? q / best : 0);
      }, 0) / tasks.length;
    raw.set(leaderboardRowKey(row), adjusted * stabilityFactor(row.stabilityScore));
  }

  const leader = Math.max(0, ...raw.values());
  const out = new Map<string, number>();
  for (const [key, value] of raw) out.set(key, leader > 0 ? value / leader : 0);
  return out;
}

export type RefioMode = "absolute" | "relative";

// Local viability is measured against the best cloud run, so the leaderboard is
// built with cloud runs in and the local-only view drops them afterwards.
export function localRowsOnly<T extends { environment: { type: string } }>(
  rows: T[],
  localOnly: boolean,
): T[] {
  return localOnly ? rows.filter((row) => row.environment.type === "local") : rows;
}

// Pages read row.refioScore directly, so the chosen view is applied once to the rows
// instead of in every place that shows the score.
export function withRefioMode<
  T extends Parameters<typeof leaderRelativeScores>[0][number] & {
    refioScore: number | null;
  },
>(rows: T[], mode: RefioMode): T[] {
  if (mode === "absolute") return rows;
  const relative = leaderRelativeScores(rows);
  return rows.map((row) => ({ ...row, refioScore: relative.get(leaderboardRowKey(row)) ?? null }));
}

export function compareLeaderboardRows(a: LeaderboardRow, b: LeaderboardRow): number {
  return (
    b.avgScore - a.avgScore ||
    compareNullableDesc(a.avgWorksOutOfBoxScore, b.avgWorksOutOfBoxScore) ||
    compareNullableDesc(a.avgComplianceScore, b.avgComplianceScore) ||
    compareNullableDesc(a.firstShotScore, b.firstShotScore)
  );
}

// A harness an import produced before anyone added it to the registry still carries
// a real measurement, so it gets a stand-in record rather than being dropped. Only
// the id "refio" means our own CLI; anything else came from an external agent.
function fallbackHarness(id: string): Harness {
  return { id, name: id, kind: id === "refio" ? "refio" : "external" };
}

export interface LeaderboardOptions {
  // Drop a judge's verdict on a result its own harness produced (Claude Code judging
  // a Claude Code run). Off by default, so every existing view keeps its numbers.
  excludeSelfJudge?: boolean;
}

// A result whose judge is the agent that produced it, with that verdict removed.
function withoutSelfJudge(result: Result, options: LeaderboardOptions): Result {
  if (!options.excludeSelfJudge) return result;
  const kept = (result.judgeScores ?? []).filter((s) => s.judgeId !== result.harnessId);
  return kept.length === (result.judgeScores ?? []).length
    ? result
    : { ...result, judgeScores: kept };
}

export function leaderboard(
  results: Result[],
  resultsFile: Pick<ResultsFile, "models" | "environments"> &
    Partial<Pick<ResultsFile, "harnesses" | "stability">>,
  tasks: TasksFile,
  options: LeaderboardOptions = {},
): LeaderboardRow[] {
  const measured = excludeHiddenResults(results, tasks);
  const modelById = new Map(resultsFile.models.map((m) => [m.id, m]));
  const envById = new Map(resultsFile.environments.map((e) => [e.id, e]));
  const harnessById = new Map((resultsFile.harnesses ?? []).map((h) => [h.id, h]));

  // Group by (modelId, environmentId, harnessId): the same model under two harnesses
  // is two measurements, and averaging them together would hide both.
  const groups = new Map<string, Result[]>();
  for (const r of measured) {
    const key = `${r.modelId}::${r.environmentId}::${r.harnessId}`;
    const group = groups.get(key) ?? [];
    group.push(r);
    groups.set(key, group);
  }

  const rows: LeaderboardRow[] = [];
  for (const [, group] of groups) {
    const { modelId, environmentId, harnessId } = group[0];
    const model = modelById.get(modelId);
    const environment = envById.get(environmentId);
    const harness = harnessById.get(harnessId) ?? fallbackHarness(harnessId);
    if (!model || !environment) continue;

    const scores = group.map((r) => normalizeResult(r, tasks));
    const avgScore = scores.reduce((a, b) => a + b, 0) / scores.length;
    const judgeVals = group
      .map((r) => getResultJudgeScore(withoutSelfJudge(r, options), tasks))
      .filter((v): v is number => v != null);
    const judgeAvgScore =
      judgeVals.length > 0 ? judgeVals.reduce((a, b) => a + b, 0) / judgeVals.length : null;
    // Judges score blind, so the Refio Score always counts every verdict, whatever a
    // page chooses to hide in its own judge column.
    const blindJudgeScore = avgNullable(group.map((r) => getResultJudgeScore(r, tasks)));
    const taskQuality: Record<string, number> = {};
    for (const taskId of new Set(group.map((r) => r.taskId))) {
      const own = group.filter((r) => r.taskId === taskId);
      const human = own.reduce((sum, r) => sum + normalizeResult(r, tasks), 0) / own.length;
      taskQuality[taskId] = blendQuality(
        human,
        avgNullable(own.map((r) => getResultJudgeScore(r, tasks))),
      );
    }
    // The row's own stability groups, limited to the tasks it was measured on, so
    // hidden or filtered-out tasks drop out exactly as they do from the scores.
    const groupTasks = new Set(group.map((r) => r.taskId));
    const stabilityScore =
      modelStability(
        (resultsFile.stability ?? []).filter(
          (e) =>
            e.environmentId === environmentId &&
            (e.harnessId ?? "refio") === harnessId &&
            groupTasks.has(e.taskId),
        ),
        modelId,
      )?.overall ?? null;
    const avgWorksOutOfBoxScore = avgNullable(
      group.map((r) => getResultCriterionScore(r, tasks, FIRST_SHOT_CRITERION_ID)),
    );
    const avgComplianceScore = avgNullable(
      group.map((r) => getResultCriterionScore(r, tasks, COMPLIANCE_CRITERION_ID)),
    );
    const passCount = scores.filter((s) => s >= PASS_THRESHOLD).length;
    const scoreStdDev = standardDeviation(scores);
    const reliabilityScore =
      scores.length >= 2 ? clamp(1 - scoreStdDev / 0.5, 0, 1) : null;
    const firstShot = group
      .slice()
      .sort((a, b) => a.attemptNumber - b.attemptNumber)
      .find((r) => r.attemptNumber === 1) ?? null;
    const firstShotScore = firstShot ? normalizeResult(firstShot, tasks) : null;
    const firstShotWorks = firstShot
      ? getResultCriterionScore(firstShot, tasks, FIRST_SHOT_CRITERION_ID)
      : null;
    const firstShotSuccess =
      firstShotScore == null
        ? null
        : (firstShotWorks ?? firstShotScore) >= PASS_THRESHOLD;

    const costs = group.map((r) => r.costUsd).filter((c): c is number => c != null);
    const durations = group.map((r) => r.durationMs).filter((d): d is number => d != null);
    const tokenProcessing = group.map((r) =>
      estimateTokenProcessing(r.tokensIn, r.tokensOut, r.durationMs),
    );
    const estimatedPrefillMs = tokenProcessing
      .map((estimate) => estimate.prefillMs)
      .filter((value): value is number => value != null);
    const estimatedDecodeMs = tokenProcessing
      .map((estimate) => estimate.decodeMs)
      .filter((value): value is number => value != null);
    const estimatedLlmMs = tokenProcessing
      .map((estimate) => estimate.totalMs)
      .filter((value): value is number => value != null);
    const prefillTps = tokenProcessing
      .map((estimate) => estimate.prefillTokensPerSecond)
      .filter((value): value is number => value != null);
    const decodeTps = tokenProcessing
      .map((estimate) => estimate.decodeTokensPerSecond)
      .filter((value): value is number => value != null);

    rows.push({
      modelId,
      environmentId,
      harnessId,
      model,
      environment,
      harness,
      attemptCount: group.length,
      tasksEvaluated: new Set(group.map((r) => r.taskId)).size,
      avgScore,
      totalCostUsd: costs.length > 0 ? costs.reduce((a, b) => a + b, 0) : null,
      avgCostUsd: costs.length > 0 ? costs.reduce((a, b) => a + b, 0) / costs.length : null,
      avgDurationMs: durations.length > 0 ? durations.reduce((a, b) => a + b, 0) / durations.length : null,
      avgEstimatedPrefillMs:
        estimatedPrefillMs.length > 0
          ? estimatedPrefillMs.reduce((a, b) => a + b, 0) / estimatedPrefillMs.length
          : null,
      avgEstimatedDecodeMs:
        estimatedDecodeMs.length > 0
          ? estimatedDecodeMs.reduce((a, b) => a + b, 0) / estimatedDecodeMs.length
          : null,
      avgEstimatedLlmMs:
        estimatedLlmMs.length > 0
          ? estimatedLlmMs.reduce((a, b) => a + b, 0) / estimatedLlmMs.length
          : null,
      avgPrefillTokensPerSecond:
        prefillTps.length > 0 ? prefillTps.reduce((a, b) => a + b, 0) / prefillTps.length : null,
      avgDecodeTokensPerSecond:
        decodeTps.length > 0 ? decodeTps.reduce((a, b) => a + b, 0) / decodeTps.length : null,
      passRate: passCount / group.length,
      avgWorksOutOfBoxScore,
      avgComplianceScore,
      reliabilityScore,
      firstShotScore,
      firstShotSuccess,
      localViabilityScore: null,
      localQualityRatio: null,
      judgeAvgScore,
      judgedAttempts: judgeVals.length,
      stabilityScore,
      refioScore: refioScore(avgScore, blindJudgeScore, stabilityScore),
      taskQuality,
    });
  }

  const bestCloudScore = Math.max(
    0,
    ...rows
      .filter((row) => row.environment.type === "cloud")
      .map((row) => row.avgScore),
  );
  for (const row of rows) {
    if (row.environment.type !== "local") continue;
    const localQualityRatio =
      bestCloudScore > 0 ? row.avgScore / bestCloudScore : row.avgScore;
    const stability = row.reliabilityScore ?? row.passRate;
    row.localQualityRatio = localQualityRatio;
    row.localViabilityScore = clamp(localQualityRatio * 0.7 + stability * 0.3, 0, 1.2);
  }

  return rows.sort(compareLeaderboardRows);
}

export interface HarnessDeltaRow {
  modelId: string;
  environmentId: string;
  // Average normalized score of the baseline harness (Refio) over the paired tasks,
  // or null when it never ran any of them - a missing baseline is not a zero.
  baselineScore: number | null;
  byHarness: Record<string, number>;
  delta: Record<string, number>;
  // How many tasks both harnesses actually ran. A delta computed over one shared task
  // is a different claim from one computed over eighteen, and the reader must see which.
  pairedTasks: Record<string, number>;
}

const mean = (values: number[]): number => values.reduce((a, b) => a + b, 0) / values.length;

// Pair the same model across harnesses for one task, so "Refio with model X" and
// "Claude Code with model X" can be read side by side with the difference spelled out.
//
// The comparison is made task by task and only over tasks BOTH harnesses ran. Averaging
// each harness over everything it happened to attempt compared an average over eighteen
// tasks with an average over one, and called the difference a result.
export function harnessDelta(
  results: Result[],
  tasks: TasksFile,
  baselineHarnessId: string,
): HarnessDeltaRow[] {
  // model::environment -> harness -> task -> scores
  const groups = new Map<string, Map<string, Map<string, number[]>>>();
  for (const r of results) {
    const key = `${r.modelId}::${r.environmentId}`;
    const byHarness = groups.get(key) ?? new Map<string, Map<string, number[]>>();
    const byTask = byHarness.get(r.harnessId) ?? new Map<string, number[]>();
    byTask.set(r.taskId, [...(byTask.get(r.taskId) ?? []), normalizeResult(r, tasks)]);
    byHarness.set(r.harnessId, byTask);
    groups.set(key, byHarness);
  }

  const rows: HarnessDeltaRow[] = [];
  for (const [key, byHarness] of groups) {
    const others = [...byHarness.keys()].filter((h) => h !== baselineHarnessId);
    if (others.length === 0) continue;

    const [modelId, environmentId] = key.split("::");
    const baselineByTask = byHarness.get(baselineHarnessId);

    // Every harness's headline number is its own average over everything it ran, which
    // is what "how did this agent do" means. The DELTA is the stricter figure: only the
    // tasks the baseline ran too, averaged per task first.
    const scoresByHarness: Record<string, number> = {};
    for (const [harnessId, byTask] of byHarness) {
      scoresByHarness[harnessId] = mean([...byTask.values()].map(mean));
    }

    const delta: Record<string, number> = {};
    const pairedTasks: Record<string, number> = {};
    let baselinePaired: number[] = [];
    for (const harnessId of others) {
      const byTask = byHarness.get(harnessId);
      if (!byTask || !baselineByTask) continue;
      const shared = [...byTask.keys()].filter((taskId) => baselineByTask.has(taskId));
      pairedTasks[harnessId] = shared.length;
      if (shared.length === 0) continue;
      const perTaskDelta = shared.map(
        (taskId) => mean(byTask.get(taskId)!) - mean(baselineByTask.get(taskId)!),
      );
      delta[harnessId] = mean(perTaskDelta);
      baselinePaired = shared.map((taskId) => mean(baselineByTask.get(taskId)!));
    }

    const baselineScore = baselineByTask
      ? mean(baselinePaired.length > 0 ? baselinePaired : [...baselineByTask.values()].map(mean))
      : null;

    rows.push({ modelId, environmentId, baselineScore, byHarness: scoresByHarness, delta, pairedTasks });
  }
  return rows;
}

export interface TaskHarnessCell {
  avgScore: number;
  attempts: number;
}

export interface TaskHarnessRow {
  taskId: string;
  taskName: string;
  byHarness: Record<string, TaskHarnessCell>;
}

// One row per visible task, one cell per harness that ran it: the view that answers
// "which agent handles which kind of task", where a single overall average cannot.
export function taskHarnessMatrix(results: Result[], tasks: TasksFile): TaskHarnessRow[] {
  const measured = excludeHiddenResults(results, tasks);
  const byTask = new Map<string, Map<string, number[]>>();
  for (const r of measured) {
    const harnesses = byTask.get(r.taskId) ?? new Map<string, number[]>();
    const scores = harnesses.get(r.harnessId) ?? [];
    scores.push(normalizeResult(r, tasks));
    harnesses.set(r.harnessId, scores);
    byTask.set(r.taskId, harnesses);
  }

  const rows: TaskHarnessRow[] = [];
  for (const task of visibleTasks(tasks.tasks)) {
    const harnesses = byTask.get(task.id);
    if (!harnesses) continue;
    const byHarness: Record<string, TaskHarnessCell> = {};
    for (const [harnessId, scores] of harnesses) {
      byHarness[harnessId] = {
        avgScore: scores.reduce((a, b) => a + b, 0) / scores.length,
        attempts: scores.length,
      };
    }
    rows.push({ taskId: task.id, taskName: task.name, byHarness });
  }
  return rows;
}
