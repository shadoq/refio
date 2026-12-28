// A small state-vector simulator the quantum checks compare against. Qubit 0 is the least
// significant bit of a basis state's index.
export interface Gate {
  gate: string;
  targets: number[];
  controls?: number[];
  angle?: number;
}

export interface Amplitude {
  re: number;
  im: number;
}

type M = [Amplitude, Amplitude, Amplitude, Amplitude];

const c = (re: number, im = 0): Amplitude => ({ re, im });
const phase = (t: number) => c(Math.cos(t), Math.sin(t));

function matrix(name: string, t = 0): M | null {
  const h = Math.SQRT1_2;
  const [cos, sin] = [Math.cos(t / 2), Math.sin(t / 2)];
  switch (name) {
    case "H": return [c(h), c(h), c(h), c(-h)];
    case "X": case "CNOT": case "TOFFOLI": return [c(0), c(1), c(1), c(0)];
    case "Y": return [c(0), c(0, -1), c(0, 1), c(0)];
    case "Z": case "CZ": return [c(1), c(0), c(0), c(-1)];
    case "S": return [c(1), c(0), c(0), c(0, 1)];
    case "SDG": return [c(1), c(0), c(0), c(0, -1)];
    case "T": return [c(1), c(0), c(0), phase(Math.PI / 4)];
    case "TDG": return [c(1), c(0), c(0), phase(-Math.PI / 4)];
    case "RX": return [c(cos), c(0, -sin), c(0, -sin), c(cos)];
    case "RY": return [c(cos), c(-sin), c(sin), c(cos)];
    case "RZ": return [phase(-t / 2), c(0), c(0), phase(t / 2)];
    default: return null;
  }
}

export function simulate(qubits: number, gates: Gate[]): Amplitude[] {
  let state = Array.from({ length: 2 ** qubits }, (_, i) => c(i === 0 ? 1 : 0));
  for (const g of gates) {
    if (g.targets.concat(g.controls ?? []).some((q) => !(q >= 0 && q < qubits))) throw new Error("qubit out of range");
    if (g.gate === "SWAP") {
      const [a, b] = g.targets;
      state = state.map((_, i) => state[((i >> a) & 1) === ((i >> b) & 1) ? i : i ^ (1 << a) ^ (1 << b)]);
      continue;
    }
    const m = matrix(g.gate, g.angle);
    if (!m) throw new Error(`unknown gate ${g.gate}`);
    const bit = 1 << g.targets[0];
    const mul = (x: Amplitude, y: Amplitude) => c(x.re * y.re - x.im * y.im, x.re * y.im + x.im * y.re);
    state = state.map((amplitude, i) => {
      if ((g.controls ?? []).some((q) => !((i >> q) & 1))) return amplitude;
      const row = i & bit ? 2 : 0;
      const zero = mul(m[row], state[i & ~bit]);
      const one = mul(m[row + 1], state[i | bit]);
      return c(zero.re + one.re, zero.im + one.im);
    });
  }
  return state;
}

export const probability = (a: Amplitude) => a.re * a.re + a.im * a.im;

// |<a|b>|^2, which is 1 exactly when the two states differ by a global phase at most.
export function fidelity(a: Amplitude[], b: Amplitude[]): number {
  let [re, im] = [0, 0];
  a.forEach((x, i) => {
    re += x.re * b[i].re + x.im * b[i].im;
    im += x.re * b[i].im - x.im * b[i].re;
  });
  return re * re + im * im;
}

export function bloch(state: Amplitude[], q: number): { x: number; y: number; z: number } {
  let [x, y, z] = [0, 0, 0];
  state.forEach((a, i) => {
    z += ((i >> q) & 1 ? -1 : 1) * probability(a);
    if ((i >> q) & 1) return;
    const b = state[i | (1 << q)];
    x += 2 * (a.re * b.re + a.im * b.im);
    y += 2 * (a.re * b.im - a.im * b.re);
  });
  return { x, y, z };
}
