// Positions are from JPL's ephemerides, the Lambert case is Vallado's textbook example,
// and the rest follows from two-body mechanics.
import type { CheckSuite } from "../lib/types";
import { changedShare } from "../lib/pixels";
import { eq, near, ok } from "../lib/assert";

type Vector = [number, number, number];

const AU = 149_597_870.7;
const MU_SUN = 1.32712440018e11;
const MU_MARS = 42_828.37;
const J2000 = 2451545.0;
const DAY = 86_400;

const size = (v: Vector) => Math.hypot(...v);
const distance = (a: Vector, b: Vector) => size([a[0] - b[0], a[1] - b[1], a[2] - b[2]]);

function vectorNear(actual: unknown, expected: Vector, tolerance: number, label: string): void {
  ok(Array.isArray(actual) && actual.length === 3 && actual.every(Number.isFinite), `${label} is not a vector: ${JSON.stringify(actual)}`);
  const off = distance(actual as Vector, expected);
  ok(off <= tolerance, `${label} is off by ${off.toPrecision(4)} (allowed ${tolerance.toPrecision(3)})`);
}

interface State {
  r: Vector;
  v: Vector;
}

export const suite: CheckSuite = {
  taskId: "simulation-mars-mission",
  version: 1,
  usesBench: true,
  checks: [
    {
      id: "planets-j2000",
      name: "Planet positions on 1 January 2000 agree with JPL within 1%",
      async run({ call }) {
        const expected: Record<string, Vector> = {
          mercury: [-0.1301, -0.4473, -0.0246],
          venus: [-0.7183, -0.0327, 0.041],
          earth: [-0.1771, 0.9672, 0],
          mars: [1.3907, -0.0134, -0.0345],
          jupiter: [4.0012, 2.9386, -0.1018],
        };
        for (const [name, at] of Object.entries(expected)) {
          const state = await call<State>("planetState", name, J2000);
          const km = at.map((x) => x * AU) as Vector;
          vectorNear(state.r, km, size(km) * 0.01, name);
        }
      },
    },
    {
      id: "opposition-2003",
      name: "Earth and Mars were 0.373 AU apart at the close approach of 27 August 2003",
      async run({ call }) {
        const jd = 2452878.9;
        const [earth, mars] = [await call<State>("planetState", "earth", jd), await call<State>("planetState", "mars", jd)];
        near(distance(earth.r, mars.r) / AU, 0.3727, 0.006, "distance in AU");
      },
    },
    {
      id: "planet-velocity",
      name: "Planet velocities match how the positions change",
      async run({ call }) {
        for (const name of ["earth", "mars"]) {
          const jd = 2459000.5;
          const [before, now, after] = [
            await call<State>("planetState", name, jd - 0.5),
            await call<State>("planetState", name, jd),
            await call<State>("planetState", name, jd + 0.5),
          ];
          vectorNear(now.v, after.r.map((x, i) => (x - before.r[i]) / DAY) as Vector, 0.1, `velocity of ${name} in km/s`);
          ok(size(now.v) > 20, `${name} moves at ${size(now.v)} km/s`);
        }
      },
    },
    {
      id: "propagate-circle",
      name: "A circular orbit is back at its start after one period and opposite after half of it",
      async run({ call }) {
        const r: Vector = [AU, 0, 0];
        const v: Vector = [0, Math.sqrt(MU_SUN / AU), 0];
        const period = 2 * Math.PI * Math.sqrt(AU ** 3 / MU_SUN);
        const half = await call<State>("propagate", { r, v, dt: period / 2, mu: MU_SUN });
        vectorNear(half.r, [-AU, 0, 0], AU * 1e-3, "position after half a period");
        const full = await call<State>("propagate", { r, v, dt: period, mu: MU_SUN });
        vectorNear(full.r, r, AU * 2e-3, "position after a period");
      },
    },
    {
      id: "propagate-ellipse",
      name: "An eccentric orbit keeps its energy and angular momentum and reaches its aphelion",
      async run({ call }) {
        // Perihelion 0.4 AU, aphelion 2 AU.
        const [rp, ra] = [0.4 * AU, 2 * AU];
        const a = (rp + ra) / 2;
        const v = Math.sqrt(MU_SUN * (2 / rp - 1 / a));
        const end = await call<State>("propagate", { r: [rp, 0, 0], v: [0, v * 0.8, v * 0.6], dt: Math.PI * Math.sqrt(a ** 3 / MU_SUN), mu: MU_SUN });
        near(size(end.r) / AU, 2, 0.002, "aphelion in AU");
        near((size(end.r) * size(end.v)) / (rp * v), 1, 1e-3, "angular momentum");
      },
    },
    {
      id: "lambert-textbook",
      name: "The Lambert solver reproduces the textbook case",
      async run({ call }) {
        const out = await call<{ v1: Vector; v2: Vector }>("lambert", { r1: [15945.34, 0, 0], r2: [12214.83899, 10249.46731, 0], dt: 76 * 60, mu: 398600.4418 });
        vectorNear(out.v1, [2.058913, 2.915965, 0], 0.002, "v1");
        vectorNear(out.v2, [-3.451565, 0.910315, 0], 0.002, "v2");
      },
    },
    {
      id: "lambert-closes",
      name: "Flying a Lambert solution arrives at the target, for short and long arcs",
      async run({ call }) {
        for (const [angle, days, tilt] of [[70, 120, 0.02], [160, 210, 0.05], [200, 330, 0.05], [280, 500, 0.02]]) {
          const t = (angle * Math.PI) / 180;
          const r1: Vector = [AU, 0, 0];
          const r2: Vector = [1.52 * AU * Math.cos(t), 1.52 * AU * Math.sin(t), tilt * AU];
          const { v1 } = await call<{ v1: Vector }>("lambert", { r1, r2, dt: days * DAY, mu: MU_SUN });
          ok(v1[1] > 0, `the ${angle} degree transfer does not fly in the direction of the planets`);
          const end = await call<State>("propagate", { r: r1, v: v1, dt: days * DAY, mu: MU_SUN });
          vectorNear(end.r, r2, AU * 0.005, `arrival after ${angle} degrees`);
        }
      },
    },
    {
      id: "transfer-2020",
      name: "The July 2020 launch window needs a C3 near 14 km2/s2",
      async run({ call }) {
        // Perseverance: launched 30 July 2020, landed 18 February 2021.
        const t = await call<{ c3: number; vInfArrival: number }>("transfer", { depart: 2459060.5, arrive: 2459263.5 });
        near(t.c3, 14, 3, "C3");
        near(t.vInfArrival, 2.6, 0.5, "arrival speed");
      },
    },
    {
      id: "porkchop",
      name: "The porkchop plot has its minimum in the 2020 window and agrees with single transfers",
      timeoutMs: 40_000,
      async run({ call }) {
        const grid = await call<{ departures: number[]; arrivals: number[]; c3: (number | null)[][] }>("porkchop", {
          departFrom: 2458970.5, departTo: 2459150.5, arriveFrom: 2459180.5, arriveTo: 2459420.5, steps: 25,
        });
        eq([grid.departures.length, grid.arrivals.length, grid.c3.length, grid.c3[0].length], [25, 25, 25, 25], "grid size");
        let best = { c3: Infinity, i: 0, j: 0 };
        grid.c3.forEach((row, i) => row.forEach((c3, j) => { if (typeof c3 === "number" && c3 < best.c3) best = { c3, i, j }; }));
        ok(best.c3 > 11 && best.c3 < 17, `lowest C3 is ${best.c3}`);
        near(grid.departures[best.i], 2459050, 25, "departure date of the minimum");
        const single = await call<{ c3: number }>("transfer", { depart: grid.departures[best.i], arrive: grid.arrivals[best.j] });
        near(single.c3, best.c3, 0.05, "the same transfer computed alone");
      },
    },
    {
      id: "rocket-equation",
      name: "Available delta-v follows the rocket equation",
      async run({ call }) {
        near(await call("deltaV", { isp: 320, dryMass: 1000, fuelMass: 2000 }), 3.4476, 0.005, "delta-v in km/s");
        near(await call("deltaV", { isp: 450, dryMass: 500, fuelMass: 0 }), 0, 1e-9, "delta-v without fuel");
      },
    },
    {
      id: "orbit-insertion",
      name: "The Mars insertion burn ends in the requested orbit",
      async run({ call }) {
        const [vInf, rp, ra] = [2.6, 3700, 40_000];
        const out = await call<{ deltaV: number; period: number }>("insertion", { vInf, periapsis: rp, apoapsis: ra });
        const a = (rp + ra) / 2;
        near(out.deltaV, Math.sqrt(vInf ** 2 + (2 * MU_MARS) / rp) - Math.sqrt(MU_MARS * (2 / rp - 1 / a)), 0.005, "burn in km/s");
        near(out.period / 3600, (2 * Math.PI * Math.sqrt(a ** 3 / MU_MARS)) / 3600, 0.05, "period in hours");
      },
    },
    {
      id: "view",
      name: "Changing the date moves the planets in the view",
      async run(c) {
        await c.call("setDate", J2000);
        await c.page.waitForTimeout(500);
        const before = await c.shot();
        await c.call("setDate", J2000 + 200);
        await c.page.waitForTimeout(500);
        const share = changedShare(before, await c.shot());
        ok(share > 0.0005, `only ${(share * 100).toFixed(3)}% of the picture changed`);
      },
    },
  ],
};
