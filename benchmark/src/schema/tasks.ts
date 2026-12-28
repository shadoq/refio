import { z } from "zod";

// A criterion is shared with the e2e case catalog (a case carries its own extra
// criteria), so its definition lives with the e2e toolchain and is re-exported here.
// One definition, two consumers.
export { RatingScaleSchema, CriterionSchema } from "@e2e/schema/criterion";
export type { RatingScale, Criterion } from "@e2e/schema/criterion";
import { CriterionSchema } from "@e2e/schema/criterion";

export const TaskSchema = z.object({
  id: z.string().regex(/^[a-z0-9_-]+$/),
  name: z.string(),
  description: z.string(),
  systemPrompt: z.string(),
  extraCriteria: z.array(CriterionSchema).default([]),
  // How the LLM judge should score this task: what to check, what matters most, what
  // caps a score. Passed to the judge as its own section of the instructions; a human
  // reviewer edits it in the task editor. Absent = criterion descriptions alone.
  judgeInstructions: z.string().optional(),
  // Name of the page the prompt asks for, with {{MODEL_ID}}. Absent = the single html
  // file the run leaves behind.
  deliverable: z.string().optional(),
  // Starting files the agent gets, a directory under benchmark/fixtures.
  fixture: z.string().regex(/^[a-z0-9_-]+$/).optional(),
  // How long an external agent may work on it, see agent-limits.ts.
  tier: z.enum(["easy", "medium", "hard", "stress"]).optional(),
  // When true, the task and its results are hidden from the public results view
  // and excluded from all measurements. Admin editors still see it. Absent = visible.
  hidden: z.boolean().optional(),
  createdAt: z.string().datetime(),
  updatedAt: z.string().datetime(),
});

export const TasksFileSchema = z.object({
  version: z.literal(1),
  coreCriteria: z.array(CriterionSchema).min(1),
  // Criteria scored only by strong-judge agents (global, applied to every task)
  // on top of coreCriteria and a task's extraCriteria.
  judgeCriteria: z.array(CriterionSchema).default([]),
  tasks: z.array(TaskSchema),
});

export type Task = z.infer<typeof TaskSchema>;
export type TasksFile = z.infer<typeof TasksFileSchema>;
