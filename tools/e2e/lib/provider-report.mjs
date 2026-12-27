// The report of a provider comparison: the numbers of both servers side by side.
import { round1 } from "./provider-recorder.mjs";

/**
 * Whether two servers were asked the same thing in the request where that can hold: the first one
 * with tools, before the answers send the two runs apart. The project folder has a random name.
 */
export function firstRequest(calls) {
  return calls.find((c) => c.request?.tools?.length) ?? calls[0];
}

function plainMessages(call) {
  const text = (content) => (Array.isArray(content) ? content.map((p) => p.text ?? "").join("\n") : content ?? "");
  return (call?.request?.messages ?? []).map((m) =>
    `${m.role}: ${text(m.content)}`.replace(/(refio-e2e-[\w.-]+?-)[A-Za-z0-9]{6}(?![A-Za-z0-9])/g, "$1XXXXXX").trim());
}

/** null when the first requests carry the same messages, else what differs, in a few words. */
export function inputDifference(a, b) {
  if (!a || !b) return "a request is missing";
  const [x, y] = [plainMessages(a), plainMessages(b)];
  if (x.length !== y.length) return `${x.length} and ${y.length} messages`;
  const at = x.findIndex((m, i) => m !== y[i]);
  if (at < 0) return null;
  let from = 0;
  while (x[at][from] === y[at][from]) from++;
  const cut = (s) => JSON.stringify(s.slice(Math.max(0, from - 20), from + 40));
  return `message ${at + 1}: ${cut(x[at])} and ${cut(y[at])}`;
}

/** What a request sets besides the conversation: sampling, limits, thinking. */
export function settings(call) {
  const { messages: _m, tools, options, model: _n, ...rest } = call?.request ?? {};
  return { ...rest, ...options, tools: tools?.length ?? 0 };
}

const median = (values) => {
  const v = values.filter((x) => x != null).sort((a, b) => a - b);
  if (!v.length) return null;
  const mid = v.length >> 1;
  return v.length % 2 ? v[mid] : (v[mid - 1] + v[mid]) / 2;
};
const sum = (values) => values.reduce((a, b) => a + (b ?? 0), 0);
const show = (x) => (x == null || x === "" ? "-" : String(x).replace(/\|/g, "\\|").replace(/\s+/g, " "));
const seconds = (ms) => (ms == null ? null : round1(ms / 1000));
const counts = (values) => {
  const n = {};
  for (const v of values) n[v] = (n[v] ?? 0) + 1;
  return Object.entries(n).map(([k, c]) => `${k} ${c}`).join(", ");
};
const table = (head, rows) => [`| ${head.join(" | ")} |`, `|${head.map(() => "---").join("|")}|`,
  ...rows.map((r) => `| ${r.map(show).join(" | ")} |`)];

/** `rows`: one per run, `{ scenario, run, target, loadMs, verdict, reasons, durationMs, calls, note }`. */
export function report({ targets, rows, contextTokens, reasoning }) {
  const labels = targets.map((t) => t.label);
  const pairs = [...new Set(rows.map((r) => JSON.stringify([r.scenario, r.run])))].map((k) => {
    const [scenario, run] = JSON.parse(k);
    return { scenario, run, sides: labels.map((l) => rows.find((r) => r.scenario === scenario && r.run === run && r.target === l)) };
  });
  const out = [
    "# Provider comparison", "",
    `Same prompt, one server at a time, model freed in between. Context ${contextTokens} tokens, reasoning ${reasoning}.`, "",
    ...table(["server", "model", "address", "size GB", "format"], targets.map((t) => [
      t.label, t.model, t.url, t.details?.size ? round1(t.details.size / 1e9) : null,
      [t.details?.format, t.details?.quantization_level, t.details?.engine].filter(Boolean).join(" "),
    ])), "",
    "## Whole runs", "",
    "After the first answer the two runs go their own way, so these totals show the outcome, not equal work.", "",
    ...table(["server", "runs", "passed", "median load s", "calls", "failed calls", "cancelled", "median first token s",
      "median output tok/s", "tokens in", "tokens out", "finish reasons"], labels.map((l) => {
      const mine = rows.filter((r) => r.target === l);
      const calls = mine.flatMap((r) => r.calls);
      return [l, mine.length, mine.filter((r) => r.verdict === "PASS").length, seconds(median(mine.map((r) => r.loadMs))),
        calls.length, calls.filter((c) => c.error).length, calls.filter((c) => c.cancelled).length,
        seconds(median(calls.map((c) => c.firstTokenMs))), median(calls.map((c) => c.outputTokensPerSec)),
        sum(calls.map((c) => c.promptTokens)), sum(calls.map((c) => c.outputTokens)),
        counts(calls.map((c) => c.finishReason ?? "none"))];
    })), "",
    "## First request", "",
    "The fair comparison: both servers get the same messages with an empty cache. A different number of prompt tokens for the same input means a different chat template or tokenizer.", "",
    ...table(["scenario", "run", "same input", "server", "prompt tokens", "first token s", "output tokens", "output tok/s", "total s", "finish", "tool calls"],
      pairs.flatMap((p) => {
        const first = p.sides.map((s) => s && firstRequest(s.calls));
        const other = first.slice(1).map((c) => inputDifference(first[0], c)).find(Boolean);
        return first.map((c, i) => [p.scenario, p.run, other ? `no, ${other}` : "yes", labels[i], c?.promptTokens,
          seconds(c?.firstTokenMs), c?.outputTokens, c?.outputTokensPerSec, seconds(c?.totalMs), c?.finishReason,
          c?.answer.toolCalls.map((t) => t.name).join(", ")]);
      })), "",
    "## Each run", "",
    ...table(["scenario", "run", "server", "verdict", "total s", "load s", "calls", "tokens in", "tokens out", "remarks"],
      pairs.flatMap((p) => p.sides.map((s, i) => s && [p.scenario, p.run, labels[i], s.verdict, seconds(s.durationMs),
        seconds(s.loadMs), s.calls.length, sum(s.calls.map((c) => c.promptTokens)), sum(s.calls.map((c) => c.outputTokens)),
        [...(s.reasons ?? []), s.note, ...new Set(s.calls.map((c) => c.error).filter(Boolean).map((e) => e.slice(0, 200)))]
          .filter(Boolean).join("; ")]).filter(Boolean))), "",
    "## Settings sent with the first request", "",
    "A server fills in what is not listed (for Ollama also from the model's own file), so sampling can still differ.", "",
    ...labels.map((l) => {
      const row = rows.find((r) => r.target === l && r.calls.length);
      return `- ${l}: \`${JSON.stringify(settings(row && firstRequest(row.calls)))}\``;
    }), "",
  ];
  return out.join("\n");
}
