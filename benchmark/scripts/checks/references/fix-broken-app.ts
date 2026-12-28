// The task's starting file with its eight defects repaired. Keeping the repairs next to
// the file they apply to leaves one copy of the application to maintain.
import { readFileSync } from "node:fs";
import type { Reference } from "./types";

const broken = readFileSync(new URL("../../../fixtures/fix-broken-app/tracker.html", import.meta.url), "utf8").replace(/\r\n/g, "\n");

// The check each defect must fail, the broken text and its repair.
const DEFECTS: [check: string, from: string, to: string][] = [
  ["cents", "parseInt(clean, 10) * 100", "Math.round(Number(clean) * 100)"],
  ["edit-saved", "entry);\n  }\n  resetForm", "entry);\n    save();\n  }\n  resetForm"],
  ["delete-filtered", "const [removed] = state.entries.splice(index, 1);", "const removed = visibleEntries()[index];\n  state.entries = state.entries.filter((e) => e !== removed);"],
  ["search-case", "e.description.includes(query)", "e.description.toLowerCase().includes(query.toLowerCase())"],
  ["plain-text", 'description">${e.description}<', 'description">${e.description.replace(/&/g, "&amp;").replace(/</g, "&lt;")}<'],
  ["month-end", "entry.date < to", "entry.date <= to"],
  ["csv-quotes", 'return /[,\\n]/.test(value) ? `"${value}"` : value;', 'return /[",\\n]/.test(value) ? `"${value.replace(/"/g, \'""\')}"` : value;'],
  ["budget-near", "spent * 100 > state.budget * 80", "spent * 100 >= state.budget * 80"],
];

const fixed = DEFECTS.reduce((html, [check, from, to]) => {
  if (html.split(from).length !== 2) throw new Error(`the defect behind ${check} is not in the starting file exactly once`);
  return html.replace(from, () => to);
}, broken);

export const reference: Reference = { html: fixed, broken: { html: broken, fails: DEFECTS.map(([check]) => check) } };
