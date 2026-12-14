import { create } from "zustand";

// The main table answers "which model for Refio", so it shows the Refio track only.
// The reference track (external coding agents) is opt-in, and clearing filters must
// return here rather than open the table to everything.
export const DEFAULT_HARNESS_IDS = ["refio"];

const LOCAL_ONLY_STORAGE_KEY = "benchmark-local-only";
const TASK_SCOPE_STORAGE_KEY = "benchmark-task-scope";

// "all" shows every task; "common" only the tasks most models have run, so models
// measured on more tasks are compared with the rest on the same ground.
export type TaskScope = "all" | "common";

function initialLocalOnly(): boolean {
  try {
    return localStorage.getItem(LOCAL_ONLY_STORAGE_KEY) === "1";
  } catch {
    return false;
  }
}

function initialTaskScope(): TaskScope {
  try {
    return localStorage.getItem(TASK_SCOPE_STORAGE_KEY) === "common" ? "common" : "all";
  } catch {
    return "all";
  }
}

interface FiltersState {
  modelIds: string[];
  environmentIds: string[];
  taskIds: string[];
  harnessIds: string[];
  dateRange: [string, string] | null;
  // Header switch, kept apart from the pickers: "Clear" leaves it as it is.
  localOnly: boolean;
  // Which environments count as local; filled from the environment registry.
  localEnvironmentIds: string[];
  // Header switch, kept apart from the pickers like localOnly.
  taskScope: TaskScope;
  // The tasks most models have run; filled from the results.
  commonTaskIds: string[];
  setModelIds: (ids: string[]) => void;
  setEnvironmentIds: (ids: string[]) => void;
  setTaskIds: (ids: string[]) => void;
  setHarnessIds: (ids: string[]) => void;
  setDateRange: (range: [string, string] | null) => void;
  setLocalOnly: (on: boolean) => void;
  setLocalEnvironmentIds: (ids: string[]) => void;
  setTaskScope: (scope: TaskScope) => void;
  setCommonTaskIds: (ids: string[]) => void;
  clear: () => void;
}

export const useFilters = create<FiltersState>((set) => ({
  modelIds: [],
  environmentIds: [],
  taskIds: [],
  harnessIds: DEFAULT_HARNESS_IDS,
  dateRange: null,
  localOnly: initialLocalOnly(),
  localEnvironmentIds: [],
  taskScope: initialTaskScope(),
  commonTaskIds: [],
  setModelIds: (ids) => set({ modelIds: ids }),
  setEnvironmentIds: (ids) => set({ environmentIds: ids }),
  setTaskIds: (ids) => set({ taskIds: ids }),
  setHarnessIds: (ids) => set({ harnessIds: ids }),
  setDateRange: (range) => set({ dateRange: range }),
  setLocalOnly: (on) => {
    try {
      localStorage.setItem(LOCAL_ONLY_STORAGE_KEY, on ? "1" : "0");
    } catch {
      // Storage blocked: the choice still holds for this visit.
    }
    set({ localOnly: on });
  },
  setLocalEnvironmentIds: (ids) => set({ localEnvironmentIds: ids }),
  setTaskScope: (scope) => {
    try {
      localStorage.setItem(TASK_SCOPE_STORAGE_KEY, scope);
    } catch {
      // Storage blocked: the choice still holds for this visit.
    }
    set({ taskScope: scope });
  },
  setCommonTaskIds: (ids) => set({ commonTaskIds: ids }),
  clear: () =>
    set({
      modelIds: [],
      environmentIds: [],
      taskIds: [],
      harnessIds: DEFAULT_HARNESS_IDS,
      dateRange: null,
    }),
}));

export function applyFilters<
  T extends {
    modelId: string;
    environmentId: string;
    taskId: string;
    harnessId: string;
    runAt: string;
  },
>(
  results: T[],
  f: Pick<
    FiltersState,
    "modelIds" | "environmentIds" | "taskIds" | "harnessIds" | "dateRange"
  > &
    Partial<
      Pick<FiltersState, "localOnly" | "localEnvironmentIds" | "taskScope" | "commonTaskIds">
    >,
): T[] {
  return results.filter((r) => {
    if (f.modelIds.length && !f.modelIds.includes(r.modelId)) return false;
    if (f.environmentIds.length && !f.environmentIds.includes(r.environmentId)) return false;
    if (f.taskIds.length && !f.taskIds.includes(r.taskId)) return false;
    if (f.harnessIds.length && !f.harnessIds.includes(r.harnessId)) return false;
    if (f.localOnly && !(f.localEnvironmentIds ?? []).includes(r.environmentId)) return false;
    if (!inTaskScope(r.taskId, f)) return false;
    if (f.dateRange && (r.runAt < f.dateRange[0] || r.runAt > f.dateRange[1])) return false;
    return true;
  });
}

// The common set is empty until the results have loaded; filtering on it then would
// blank every page for a moment, so an empty set lets everything through.
export function inTaskScope(
  taskId: string,
  f: Partial<Pick<FiltersState, "taskScope" | "commonTaskIds">>,
): boolean {
  if (f.taskScope !== "common" || !f.commonTaskIds?.length) return true;
  return f.commonTaskIds.includes(taskId);
}
