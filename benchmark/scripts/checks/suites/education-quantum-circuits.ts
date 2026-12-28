import type { CheckContext, CheckSuite } from "../lib/types";
import { fidelity, probability, simulate, type Amplitude, type Gate } from "../lib/quantum";
import { eq, near, ok } from "../lib/assert";

const g = (gate: string, target: number, angle?: number): Gate => (angle === undefined ? { gate, targets: [target] } : { gate, targets: [target], angle });
const cnot = (control: number, target: number): Gate => ({ gate: "CNOT", controls: [control], targets: [target] });

const BELL = [g("H", 0), cnot(0, 1)];

async function stateOf({ call }: CheckContext, qubits: number, gates: Gate[]): Promise<Amplitude[]> {
  await call("setCircuit", { qubits, gates });
  const state = await call<Amplitude[]>("state");
  ok(Array.isArray(state) && state.length === 2 ** qubits, `state() should return ${2 ** qubits} amplitudes`);
  return state;
}

// Compares with an independent simulation, allowing any global phase.
async function matches(c: CheckContext, qubits: number, gates: Gate[], label: string): Promise<void> {
  const state = await stateOf(c, qubits, gates);
  near(state.reduce((s, a) => s + probability(a), 0), 1, 1e-6, `${label}: sum of probabilities`);
  near(fidelity(state, simulate(qubits, gates)), 1, 1e-6, `${label}: overlap with the correct state`);
}

export const suite: CheckSuite = {
  taskId: "education-quantum-circuits",
  version: 1,
  usesBench: true,
  checks: [
    {
      id: "bit-order",
      name: "X on qubit 1 of three gives basis state 2 (qubit 0 is the lowest bit)",
      async run(c) {
        const state = await stateOf(c, 3, [g("X", 1)]);
        eq(state.map((a) => Math.round(probability(a))), [0, 0, 1, 0, 0, 0, 0, 0], "probabilities");
      },
    },
    {
      id: "single-gates",
      name: "H, X, Y, Z, S, T and their daggers act correctly",
      async run(c) {
        for (const name of ["H", "X", "Y", "Z", "S", "T", "SDG", "TDG"]) {
          await matches(c, 1, [g("RY", 0, 0.7), g("RZ", 0, 1.1), g(name, 0)], name);
        }
      },
    },
    {
      id: "rotations",
      name: "RX, RY and RZ use the half-angle convention",
      async run(c) {
        const [zero, one] = await stateOf(c, 1, [g("RX", 0, Math.PI / 3)]);
        near(probability(zero), 0.75, 1e-9, "P(0) after RX(pi/3)");
        near(probability(one), 0.25, 1e-9, "P(1) after RX(pi/3)");
        for (const name of ["RX", "RY", "RZ"]) await matches(c, 1, [g("H", 0), g("T", 0), g(name, 0, 0.9)], name);
      },
    },
    {
      id: "controlled",
      name: "CNOT, CZ, SWAP and Toffoli respect the roles of their qubits",
      async run(c) {
        const spread = [g("RY", 0, 0.5), g("RY", 1, 1.2), g("RY", 2, 2.1), g("T", 1)];
        await matches(c, 3, [...spread, cnot(2, 0)], "CNOT 2 -> 0");
        await matches(c, 3, [...spread, { gate: "CZ", controls: [0], targets: [2] }], "CZ");
        await matches(c, 3, [...spread, { gate: "SWAP", targets: [0, 2] }], "SWAP");
        await matches(c, 3, [...spread, { gate: "TOFFOLI", controls: [0, 2], targets: [1] }], "Toffoli");
      },
    },
    {
      id: "bell-ghz",
      name: "Bell and GHZ circuits give the two expected outcomes with probability one half",
      async run(c) {
        await stateOf(c, 2, BELL);
        const bell = await c.call<number[]>("probabilities");
        [0.5, 0, 0, 0.5].forEach((p, i) => near(bell[i], p, 1e-9, `Bell P(${i})`));
        await stateOf(c, 3, [...BELL, cnot(1, 2)]);
        const ghz = await c.call<number[]>("probabilities");
        [0.5, 0, 0, 0, 0, 0, 0, 0.5].forEach((p, i) => near(ghz[i], p, 1e-9, `GHZ P(${i})`));
      },
    },
    {
      id: "random-circuits",
      name: "Long random circuits on five qubits match an independent simulator",
      async run(c) {
        let seed = 12345;
        const random = (n: number) => (seed = (seed * 1103515245 + 12345) % 2147483648) % n;
        for (let round = 0; round < 5; round++) {
          const gates = Array.from({ length: 40 }, (): Gate => {
            const target = random(5);
            const other = (target + 1 + random(4)) % 5;
            const kind = random(6);
            if (kind === 0) return cnot(other, target);
            if (kind === 1) return { gate: "SWAP", targets: [target, other] };
            if (kind === 2) return { gate: "CZ", controls: [other], targets: [target] };
            if (kind === 3) return g(["RX", "RY", "RZ"][random(3)], target, random(628) / 100);
            return g(["H", "X", "Y", "Z", "S", "T", "SDG", "TDG"][random(8)], target);
          });
          await matches(c, 5, gates, `circuit ${round + 1}`);
        }
      },
    },
    {
      id: "eight-qubits",
      name: "Eight qubits are supported and stay fast",
      async run(c) {
        const gates = Array.from({ length: 200 }, (_, i) => (i % 3 ? g("H", i % 8) : cnot(i % 8, (i + 3) % 8)));
        const started = Date.now();
        await matches(c, 8, gates, "200 gates");
        ok(Date.now() - started < 3000, `200 gates took ${Date.now() - started} ms`);
      },
    },
    {
      id: "bloch",
      name: "Bloch vectors are right, and shrink to zero for entangled qubits",
      async run(c) {
        const expectVector = async (q: number, [x, y, z]: number[], label: string) => {
          const v = await c.call<{ x: number; y: number; z: number }>("bloch", q);
          near(v.x, x, 1e-6, `${label} x`);
          near(v.y, y, 1e-6, `${label} y`);
          near(v.z, z, 1e-6, `${label} z`);
        };
        await stateOf(c, 2, [g("H", 0), g("S", 0), g("X", 1)]);
        await expectVector(0, [0, 1, 0], "S H |0>");
        await expectVector(1, [0, 0, -1], "|1>");
        await stateOf(c, 2, BELL);
        await expectVector(0, [0, 0, 0], "half of a Bell pair");
      },
    },
    {
      id: "sampling",
      name: "Sampling returns the requested number of shots, spread like the probabilities",
      async run(c) {
        await stateOf(c, 2, [g("RY", 0, Math.PI / 3), g("X", 1)]);
        const counts = await c.call<Record<string, number>>("sample", 4000);
        eq(Object.values(counts).reduce((a, b) => a + b, 0), 4000, "shots");
        ok(Object.keys(counts).every((k) => k === "10" || k === "11" || counts[k] === 0), `outcomes: ${Object.keys(counts)}`);
        near(counts["11"], 1000, 200, "count of 11 (qubit 1 is the left digit)");
      },
    },
    {
      id: "measurement",
      name: "Measuring one qubit of a Bell pair collapses both, and both outcomes occur",
      async run(c) {
        const seen = new Set<number>();
        for (let i = 0; i < 30 && seen.size < 2; i++) {
          await stateOf(c, 2, BELL);
          const outcome = await c.call<number>("measure", 0);
          ok(outcome === 0 || outcome === 1, `outcome: ${outcome}`);
          seen.add(outcome);
          near((await c.call<number[]>("probabilities"))[outcome === 1 ? 3 : 0], 1, 1e-9, "probability of the matching pair afterwards");
        }
        eq(seen.size, 2, "different outcomes in 30 attempts");
      },
    },
    {
      id: "grover",
      name: "The Grover preset finds whichever state is marked",
      async run(c) {
        for (const marked of [5, 2]) {
          await c.call("loadPreset", "grover", { marked });
          const p = await c.call<number[]>("probabilities");
          eq(p.length, 8, "number of basis states");
          ok(p[marked] > 0.75, `P(${marked}) is ${p[marked]}`);
        }
      },
    },
    {
      id: "qft",
      name: "The QFT preset is a real Fourier transform: uniform from |000>",
      async run(c) {
        await c.call("loadPreset", "qft");
        const p = await c.call<number[]>("probabilities");
        eq(p.length, 8, "number of basis states");
        p.forEach((v, i) => near(v, 1 / 8, 1e-6, `P(${i})`));
      },
    },
    {
      id: "qasm-export",
      name: "Exported OpenQASM 2.0 describes the circuit and imports back to the same state",
      async run(c) {
        const gates = [g("H", 0), g("T", 1), g("RX", 2, 0.5), cnot(0, 2), { gate: "TOFFOLI", controls: [0, 1], targets: [2] }];
        const before = await stateOf(c, 3, gates);
        const text = await c.call<string>("exportQasm");
        ok(/OPENQASM 2\.0;/.test(text) && /qreg \w+\[3\];/.test(text) && /\bh \w+\[0\];/.test(text) && /\bccx /.test(text), `text: ${text.slice(0, 80)}`);
        await stateOf(c, 1, []);
        await c.call("importQasm", text);
        near(fidelity(before, await c.call<Amplitude[]>("state")), 1, 1e-6, "overlap after the import");
      },
    },
    {
      id: "qasm-import",
      name: "Foreign OpenQASM with comments, pi expressions and dagger gates is understood",
      async run(c) {
        const text = `OPENQASM 2.0;
include "qelib1.inc";
qreg q[2];
creg c[2];
// superposition
h q[0]; sdg q[0];
rz(pi/2) q[0];
ry(-pi/4) q[1];
cx q[0],q[1];`;
        await c.call("importQasm", text);
        const expected = simulate(2, [g("H", 0), g("SDG", 0), g("RZ", 0, Math.PI / 2), g("RY", 1, -Math.PI / 4), cnot(0, 1)]);
        near(fidelity(expected, await c.call<Amplitude[]>("state")), 1, 1e-6, "overlap with the correct state");
      },
    },
    {
      id: "errors",
      name: "Unknown gates, qubits out of range and broken QASM are errors",
      async run(c) {
        await matches(c, 2, BELL, "a valid circuit");
        await c.fails("setCircuit", { qubits: 2, gates: [g("FOO", 0)] });
        await c.fails("setCircuit", { qubits: 2, gates: [g("H", 5)] });
        await c.fails("importQasm", "OPENQASM 2.0;\nqreg q[1];\nfrobnicate q[0];");
      },
    },
  ],
};
