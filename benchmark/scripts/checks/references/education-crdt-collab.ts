// A replicated growable array: every character names the one it was typed after, and
// characters typed after the same one are ordered by their ids.
import type { Reference } from "./types";

/* eslint-disable */
function collab(): void {
  type Id = [clock: number, site: string];
  type Op = { id: Id; site: string; kind: "insert" | "delete"; char?: string; after?: string | null; target?: string; index: number };
  type Node = { id: Id; char: string; dead: boolean };
  const SITES = ["alice", "bob", "carol"];
  const key = (id: Id) => id.join("@");
  let replicas: Record<string, { nodes: Node[]; naive: string; waiting: Op[]; clock: number; seen: Set<string> }>;
  let wire: { to: string; from: string; op: Op; due: number }[], cuts: Set<string>, log: Op[], mode: string, net: any;

  const link = (a: string, b: string) => [a, b].sort().join("-");
  const visible = (site: string) => replicas[site].nodes.filter((n) => !n.dead);
  const text = (site: string) => (mode === "naive" ? replicas[site].naive : visible(site).map((n) => n.char).join(""));

  function apply(site: string, op: Op): void {
    const r = replicas[site];
    if (r.seen.has(key(op.id))) return;
    if (mode === "naive") {
      r.seen.add(key(op.id));
      r.naive = op.kind === "insert" ? r.naive.slice(0, op.index) + op.char + r.naive.slice(op.index) : r.naive.slice(0, op.index) + r.naive.slice(op.index + 1);
      return;
    }
    const at = (k: string | null | undefined) => r.nodes.findIndex((n) => key(n.id) === k);
    const needs = op.kind === "insert" ? op.after : op.target;
    if (needs && at(needs) < 0) { r.waiting.push(op); return; }
    r.seen.add(key(op.id));
    r.clock = Math.max(r.clock, op.id[0]);
    if (op.kind === "delete") r.nodes[at(op.target)].dead = true;
    else {
      let i = needs ? at(needs) + 1 : 0;
      const newer = (a: Id, b: Id) => a[0] > b[0] || (a[0] === b[0] && a[1] > b[1]);
      while (i < r.nodes.length && newer(r.nodes[i].id, op.id)) i++;
      r.nodes.splice(i, 0, { id: op.id, char: op.char!, dead: false });
    }
    for (const w of r.waiting.splice(0)) apply(site, w);
  }

  function publish(site: string, op: Omit<Op, "id" | "site">): void {
    const full: Op = { ...op, site, id: [++replicas[site].clock, site] };
    log.push(full);
    apply(site, full);
    for (const to of SITES) if (to !== site) wire.push({ to, from: site, op: full, due: Date.now() + net.latency + Math.random() * net.jitter });
    draw();
  }

  function deliver(now: number): void {
    const due = wire.filter((m) => m.due <= now && !cuts.has(link(m.from, m.to)));
    wire = wire.filter((m) => !due.includes(m));
    if (net.reorder) due.sort(() => Math.random() - 0.5);
    for (const m of due) {
      if (Math.random() < net.loss) wire.push({ ...m, due: m.due + 100 });
      else apply(m.to, m.op);
    }
    draw();
  }

  const box = document.querySelector("textarea")!;
  const draw = () => { if (document.activeElement !== box) box.value = text("alice"); };
  const bench = {
    reset() {
      replicas = Object.fromEntries(SITES.map((s) => [s, { nodes: [], naive: "", waiting: [], clock: 0, seen: new Set<string>() }]));
      [wire, log, cuts, mode, net] = [[], [], new Set(), "crdt", { latency: 50, jitter: 0, loss: 0, reorder: 0 }];
      box.value = "";
    },
    setNetwork(n: any) { net = n; },
    setPartition(a: string, b: string, cut: boolean) { cut ? cuts.add(link(a, b)) : cuts.delete(link(a, b)); },
    setMode(m: string) { mode = m; },
    text,
    pending: () => wire.length,
    operations: () => log.map((o) => ({ id: key(o.id), site: o.site, kind: o.kind })),
    insert(site: string, index: number, value: string) {
      [...value].forEach((char, i) => {
        const before = visible(site)[index + i - 1];
        publish(site, { kind: "insert", char, after: before ? key(before.id) : null, index: index + i });
      });
    },
    delete(site: string, index: number, count: number) {
      const targets = visible(site).slice(index, index + count);
      for (let i = 0; i < count; i++) publish(site, { kind: "delete", target: targets[i] && key(targets[i].id), index });
    },
    settle() { while (wire.some((m) => !cuts.has(link(m.from, m.to)))) deliver(Infinity); },
  };
  bench.reset();
  setInterval(() => deliver(Date.now()), 50);
  box.addEventListener("keypress", (e) => bench.insert("alice", box.selectionStart, e.key));
  (window as any).bench = bench;
}
/* eslint-enable */

export const reference: Reference = {
  html: `<!doctype html><title>reference</title><textarea></textarea><script>const __name = (f) => f;(${collab.toString()})();</script>`,
};
