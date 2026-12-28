import { bloch, probability, simulate, type Amplitude, type Gate } from "../lib/quantum";
import { bridged } from "./types";

const QASM: Record<string, string> = { CNOT: "cx", CZ: "cz", SWAP: "swap", TOFFOLI: "ccx" };
const FROM_QASM = Object.fromEntries(Object.entries(QASM).map(([k, v]) => [v, k]));
const CONTROLS: Record<string, number> = { CNOT: 1, CZ: 1, TOFFOLI: 2 };

let qubits = 1;
let gates: Gate[] = [];
let state: Amplitude[] = [];

function setCircuit(n: number, list: Gate[]): null {
  state = simulate(n, list);
  [qubits, gates] = [n, list];
  return null;
}

function exportQasm(): string {
  const lines = gates.map((g) => {
    const name = QASM[g.gate] ?? g.gate.toLowerCase();
    const angle = g.angle === undefined ? "" : `(${g.angle})`;
    return `${name}${angle} ${[...(g.controls ?? []), ...g.targets].map((q) => `q[${q}]`).join(",")};`;
  });
  return ["OPENQASM 2.0;", 'include "qelib1.inc";', `qreg q[${qubits}];`, ...lines].join("\n");
}

function importQasm(text: string): null {
  let n = 0;
  const list: Gate[] = [];
  for (const raw of text.replace(/\/\/.*/g, "").split(";")) {
    const s = raw.trim();
    if (!s || /^(OPENQASM|include|creg)/.test(s)) continue;
    const qreg = /^qreg \w+\[(\d+)\]/.exec(s);
    if (qreg) {
      n = Number(qreg[1]);
      continue;
    }
    const [, name, angle, operands] = /^(\w+)(?:\(([^)]*)\))?\s+(.+)$/.exec(s)!;
    const gate = FROM_QASM[name] ?? name.toUpperCase();
    const q = [...operands.matchAll(/\[(\d+)\]/g)].map((m) => Number(m[1]));
    const split = CONTROLS[gate] ?? 0;
    const [top, bottom] = (angle ?? "0").replace("pi", String(Math.PI)).split("/").map(Number);
    list.push({ gate, controls: q.slice(0, split), targets: q.slice(split), ...(angle ? { angle: top / (bottom ?? 1) } : {}) });
  }
  return setCircuit(n, list);
}

const one = (gate: string, target: number): Gate => ({ gate, targets: [target] });
const all = (gate: string) => [0, 1, 2].map((q) => one(gate, q));

function grover(marked: number): Gate[] {
  const ccz: Gate[] = [one("H", 2), { gate: "TOFFOLI", controls: [0, 1], targets: [2] }, one("H", 2)];
  const mask = [0, 1, 2].filter((q) => !((marked >> q) & 1)).map((q) => one("X", q));
  const round = [...mask, ...ccz, ...mask, ...all("H"), ...all("X"), ...ccz, ...all("X"), ...all("H")];
  return [...all("H"), ...round, ...round];
}

function measure(q: number): number {
  const p1 = state.reduce((s, a, i) => s + ((i >> q) & 1 ? probability(a) : 0), 0);
  const outcome = Math.random() < p1 ? 1 : 0;
  const scale = 1 / Math.sqrt(outcome ? p1 : 1 - p1);
  state = state.map((a, i) => (((i >> q) & 1) === outcome ? { re: a.re * scale, im: a.im * scale } : { re: 0, im: 0 }));
  return outcome;
}

function sample(shots: number): Record<string, number> {
  const counts: Record<string, number> = {};
  for (let s = 0; s < shots; s++) {
    let r = Math.random();
    const i = Math.max(0, state.findIndex((a) => (r -= probability(a)) < 0));
    const key = i.toString(2).padStart(qubits, "0");
    counts[key] = (counts[key] ?? 0) + 1;
  }
  return counts;
}

export const reference = bridged(
  ["setCircuit", "state", "probabilities", "bloch", "sample", "measure", "loadPreset", "exportQasm", "importQasm"],
  (method, args) => {
    const [a, b] = args as never[];
    switch (method) {
      case "setCircuit": return setCircuit((a as { qubits: number }).qubits, (a as { gates: Gate[] }).gates);
      case "state": return state;
      case "probabilities": return state.map(probability);
      case "bloch": return bloch(state, a);
      case "sample": return sample(a);
      case "measure": return measure(a);
      // From |000> the transform is a Hadamard on each qubit: its phases are all trivial.
      case "loadPreset": return setCircuit(3, a === "grover" ? grover((b as { marked: number }).marked) : all("H"));
      case "exportQasm": return exportQasm();
      default: return importQasm(a);
    }
  },
);
