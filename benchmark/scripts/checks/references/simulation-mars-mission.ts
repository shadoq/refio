// Approximate elements from JPL, universal variables for flying and for Lambert's problem.
import { bridged } from "./types";

type V = [number, number, number];
const AU = 149_597_870.7;
const MU = 1.32712440018e11;
const DAY = 86_400;
const MU_MARS = 42_828.37;

// a, e, i, L, long. of perihelion, long. of node; each with its change per century.
const ELEMENTS: Record<string, [number, number][]> = {
  mercury: [[0.38709927, 3.7e-7], [0.20563593, 1.906e-5], [7.00497902, -0.00594749], [252.2503235, 149472.67411175], [77.45779628, 0.16047689], [48.33076593, -0.12534081]],
  venus: [[0.72333566, 3.9e-6], [0.00677672, -4.107e-5], [3.39467605, -7.889e-4], [181.9790995, 58517.81538729], [131.60246718, 0.00268329], [76.67984255, -0.27769418]],
  earth: [[1.00000261, 5.62e-6], [0.01671123, -4.392e-5], [-1.531e-5, -0.01294668], [100.46457166, 35999.37244981], [102.93768193, 0.32327364], [0, 0]],
  mars: [[1.52371034, 1.847e-5], [0.0933941, 7.882e-5], [1.84969142, -0.00813131], [-4.55343205, 19140.30268499], [-23.94362959, 0.44441088], [49.55953891, -0.29257343]],
  jupiter: [[5.202887, -1.1607e-4], [0.04838624, -1.3253e-4], [1.30439695, -0.00183714], [34.39644051, 3034.74612775], [14.72847983, 0.21252668], [100.47390909, 0.20469106]],
};

const add = (a: V, b: V, ka = 1, kb = 1) => a.map((x, i) => ka * x + kb * b[i]) as V;
const dot = (a: V, b: V) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
const len = (a: V) => Math.sqrt(dot(a, a));

function planet(name: string, jd: number): { r: V; v: V } {
  const t = (jd - 2451545) / 36525;
  const [a, e, i, l, peri, node] = ELEMENTS[name].map(([x, d]) => x + d * t);
  const rad = Math.PI / 180;
  const m = (((l - peri) * rad) % (2 * Math.PI)) as number;
  let E = m;
  for (let k = 0; k < 20; k++) E -= (E - e * Math.sin(E) - m) / (1 - e * Math.cos(E));
  const [A, n] = [a * AU, Math.sqrt(MU / (a * AU) ** 3)];
  const edot = n / (1 - e * Math.cos(E));
  const b = A * Math.sqrt(1 - e * e);
  const turn = (x: number, y: number): V => {
    const [w, o, inc] = [(peri - node) * rad, node * rad, i * rad];
    const [cw, sw, co, so, ci, si] = [Math.cos(w), Math.sin(w), Math.cos(o), Math.sin(o), Math.cos(inc), Math.sin(inc)];
    return [(cw * co - sw * so * ci) * x + (-sw * co - cw * so * ci) * y, (cw * so + sw * co * ci) * x + (-sw * so + cw * co * ci) * y, sw * si * x + cw * si * y];
  };
  return { r: turn(A * (Math.cos(E) - e), b * Math.sin(E)), v: turn(-A * Math.sin(E) * edot, b * Math.cos(E) * edot) };
}

function stumpff(z: number): [number, number] {
  if (z > 1e-6) return [(1 - Math.cos(Math.sqrt(z))) / z, (Math.sqrt(z) - Math.sin(Math.sqrt(z))) / z ** 1.5];
  if (z < -1e-6) return [(1 - Math.cosh(Math.sqrt(-z))) / z, (Math.sinh(Math.sqrt(-z)) - Math.sqrt(-z)) / (-z) ** 1.5];
  return [0.5 - z / 24, 1 / 6 - z / 120];
}

function bisect(f: (x: number) => number, low: number, high: number): number {
  for (let i = 0; i < 200; i++) {
    const mid = (low + high) / 2;
    if (f(mid) < 0) low = mid;
    else high = mid;
  }
  return (low + high) / 2;
}

function propagate(o: { r: V; v: V; dt: number; mu: number }): { r: V; v: V } {
  const { r, v, dt, mu } = o;
  const [r0, vr] = [len(r), dot(r, v) / len(r)];
  const alpha = 2 / r0 - dot(v, v) / mu;
  const time = (x: number) => {
    const [c, s] = stumpff(alpha * x * x);
    return ((r0 * vr) / Math.sqrt(mu)) * x * x * c + (1 - alpha * r0) * x ** 3 * s + r0 * x - Math.sqrt(mu) * dt;
  };
  let high = Math.sqrt(r0);
  while (time(high) < 0) high *= 2;
  const x = bisect(time, 0, high);
  const [c, s] = stumpff(alpha * x * x);
  const end = add(r, v, 1 - ((x * x) / r0) * c, dt - (x ** 3 * s) / Math.sqrt(mu));
  const r1 = len(end);
  return { r: end, v: add(r, v, (Math.sqrt(mu) / (r1 * r0)) * (alpha * x ** 3 * s - x), 1 - ((x * x) / r1) * c) };
}

function lambert(o: { r1: V; r2: V; dt: number; mu: number }): { v1: V; v2: V } {
  const { r1, r2, dt, mu } = o;
  const [a, b] = [len(r1), len(r2)];
  let theta = Math.acos(dot(r1, r2) / (a * b));
  if (r1[0] * r2[1] - r1[1] * r2[0] < 0) theta = 2 * Math.PI - theta;
  const A = Math.sin(theta) * Math.sqrt((a * b) / (1 - Math.cos(theta)));
  const y = (z: number) => {
    const [c, s] = stumpff(z);
    return a + b + (A * (z * s - 1)) / Math.sqrt(c);
  };
  const f = (z: number) => {
    const [c, s] = stumpff(z);
    const w = y(z);
    return w < 0 ? -1 : (w / c) ** 1.5 * s + A * Math.sqrt(w) - Math.sqrt(mu) * dt;
  };
  const z = bisect(f, -100, 4 * Math.PI ** 2 - 1e-6);
  if (Math.abs(f(z)) > 1e-3 * Math.sqrt(mu) * dt) throw new Error("no transfer");
  const [ff, g, gdot] = [1 - y(z) / a, A * Math.sqrt(y(z) / mu), 1 - y(z) / b];
  return { v1: add(r2, r1, 1 / g, -ff / g), v2: add(r2, r1, gdot / g, -1 / g) };
}

function transfer(depart: number, arrive: number): { c3: number; vInfArrival: number } {
  const [from, to] = [planet("earth", depart), planet("mars", arrive)];
  const { v1, v2 } = lambert({ r1: from.r, r2: to.r, dt: (arrive - depart) * DAY, mu: MU });
  return { c3: len(add(v1, from.v, 1, -1)) ** 2, vInfArrival: len(add(v2, to.v, 1, -1)) };
}

export const reference = bridged(
  ["planetState", "propagate", "lambert", "transfer", "porkchop", "deltaV", "insertion"],
  (method, args) => {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const [a, b] = args as any[];
    switch (method) {
      case "planetState": return planet(a, b);
      case "propagate": return propagate(a);
      case "lambert": return lambert(a);
      case "transfer": return transfer(a.depart, a.arrive);
      case "porkchop": {
        const axis = (from: number, to: number) => Array.from({ length: a.steps }, (_, i) => from + ((to - from) * i) / (a.steps - 1));
        const [departures, arrivals] = [axis(a.departFrom, a.departTo), axis(a.arriveFrom, a.arriveTo)];
        const cell = (d: number, t: number) => {
          try {
            return transfer(d, t).c3;
          } catch {
            return null;
          }
        };
        return { departures, arrivals, c3: departures.map((d) => arrivals.map((t) => cell(d, t))) };
      }
      case "deltaV": return (a.isp * 9.80665 * Math.log((a.dryMass + a.fuelMass) / a.dryMass)) / 1000;
      default: {
        const semi = (a.periapsis + a.apoapsis) / 2;
        return {
          deltaV: Math.sqrt(a.vInf ** 2 + (2 * MU_MARS) / a.periapsis) - Math.sqrt(MU_MARS * (2 / a.periapsis - 1 / semi)),
          period: 2 * Math.PI * Math.sqrt(semi ** 3 / MU_MARS),
        };
      }
    }
  },
  `<canvas id="view" width="700" height="700" style="background:#000"></canvas><script>
bench.setDate = async (jd) => {
  const g = document.getElementById("view").getContext("2d");
  g.clearRect(0, 0, 700, 700);
  g.fillStyle = "#fff";
  for (const name of ["mercury", "venus", "earth", "mars", "jupiter"]) {
    const { r } = await bench.planetState(name, jd);
    g.fillRect(340 + r[0] / 2.6e6, 340 + r[1] / 2.6e6, 20, 20);
  }
};
</script>`,
);
