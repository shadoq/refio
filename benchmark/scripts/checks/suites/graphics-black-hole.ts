// Lengths are in Schwarzschild radii of a hole of mass 1. The deflection angles are the
// known series for weak fields and the strong-field limit near the photon sphere.
import type { CheckContext, CheckSuite } from "../lib/types";
import { changedShare, meanColor, type Pixels } from "../lib/pixels";
import { eq, near, ok } from "../lib/assert";

const SCENE = { mass: 1, diskInner: 3, diskOuter: 12, dopplerStrength: 0, exposure: 1, bloom: 0, steps: 300 };

// Freezes the page on one frame, seen from a known place, without the control panel.
async function frame(c: CheckContext, settings: object, camera: object, seconds = 0): Promise<Pixels> {
  await c.call("setUiVisible", false);
  await c.call("configure", { ...SCENE, ...settings });
  await c.call("setCamera", { distance: 25, elevation: 80, azimuth: 0, ...camera });
  await c.call("renderAt", seconds);
  return c.shot();
}

function luma(p: Pixels, x: number, y: number): number {
  const patch = { x0: x - 0.004, x1: x + 0.004, y0: y - 0.006, y1: y + 0.006 };
  return meanColor(p, patch).luma;
}

const BRIGHT = 40;

// How far from the centre the picture stays dark, in fractions of its width.
function darkRadius(p: Pixels): number {
  for (let r = 0; r < 0.49; r += 0.002) if (luma(p, 0.5 + r, 0.5) > BRIGHT && luma(p, 0.5 - r, 0.5) > BRIGHT) return r;
  return NaN;
}

const SLOW = 60_000;

export const suite: CheckSuite = {
  taskId: "graphics-black-hole",
  version: 1,
  usesBench: true,
  gpu: true,
  checks: [
    {
      id: "weak-deflection",
      name: "Far from the hole light bends by 2/b, with the right second-order term",
      async run({ call }) {
        near(await call("deflection", 100), 0.0203, 0.0005, "deflection at b = 100");
        near(await call("deflection", 20), 0.108, 0.003, "deflection at b = 20");
      },
    },
    {
      id: "strong-deflection",
      name: "Close to the hole light bends far more than the weak-field formula says",
      async run({ call }) {
        near(await call("deflection", 5), 0.589, 0.02, "deflection at b = 5");
        near(await call("deflection", 2.65), 3.51, 0.2, "deflection at b = 2.65");
      },
    },
    {
      id: "capture",
      name: "Light closer than 2.598 radii is captured, light just outside escapes",
      async run({ call }) {
        ok(((await call<number>("deflection", 2.62)) ?? 0) > 3, "light at b = 2.62 should escape after going around");
        eq(await call("deflection", 2.57), null, "deflection at b = 2.57");
        eq(await call("deflection", 1), null, "deflection at b = 1");
      },
    },
    {
      id: "shadow",
      name: "From above, a dark shadow sits in the centre of a bright disk",
      timeoutMs: SLOW,
      async run(c) {
        const p = await frame(c, {}, {});
        ok(luma(p, 0.5, 0.5) < 15, `the centre has brightness ${luma(p, 0.5, 0.5).toFixed(0)}`);
        const r = darkRadius(p);
        ok(r > 0.02 && r < 0.3, `no bright ring around the shadow (radius ${r})`);
      },
    },
    {
      id: "camera-distance",
      name: "Twice the distance makes the picture about half the size",
      timeoutMs: SLOW,
      async run(c) {
        const close = darkRadius(await frame(c, { diskOuter: 20 }, { distance: 22 }));
        const far = darkRadius(await frame(c, { diskOuter: 20 }, { distance: 44 }));
        near(close / far, 2.05, 0.4, "ratio of the dark radii");
      },
    },
    {
      id: "disk-radius",
      name: "A larger inner radius opens the disk",
      timeoutMs: SLOW,
      async run(c) {
        // Bent light keeps a thin bright ring around the shadow whatever the disk does, so
        // look just outside that ring: disk with the small radius, empty with the large one.
        const narrow = await frame(c, { diskInner: 3 }, {});
        const r = darkRadius(narrow);
        ok(r > 0.02 && r < 0.3, `no bright ring around the shadow (radius ${r})`);
        const beside = (p: Pixels) =>
          (meanColor(p, { x0: 0.5 - r * 1.7, x1: 0.5 - r * 1.25, y0: 0.49, y1: 0.51 }).luma +
            meanColor(p, { x0: 0.5 + r * 1.25, x1: 0.5 + r * 1.7, y0: 0.49, y1: 0.51 }).luma) / 2;
        const [disk, gap] = [beside(narrow), beside(await frame(c, { diskInner: 6 }, {}))];
        ok(disk > gap * 2 && disk > BRIGHT, `brightness beside the shadow: ${disk.toFixed(0)} and ${gap.toFixed(0)}`);
      },
    },
    {
      id: "lensed-image",
      name: "Seen from the side, the far part of the disk appears both above and below the shadow",
      timeoutMs: SLOW,
      async run(c) {
        const p = await frame(c, {}, { elevation: 6 });
        const column = (from: number, to: number) => {
          let best = 0;
          for (let y = from; y < to; y += 0.004) best = Math.max(best, luma(p, 0.5, y));
          return best;
        };
        ok(column(0.2, 0.45) > BRIGHT, "nothing bright above the shadow");
        ok(column(0.5, 0.8) > BRIGHT, "nothing bright below the shadow");
        let darkest = 255;
        for (let y = 0.4; y < 0.6; y += 0.004) darkest = Math.min(darkest, luma(p, 0.5, y));
        ok(darkest < 15, "no shadow between the two images");
      },
    },
    {
      id: "doppler",
      name: "Doppler beaming makes one side of the disk brighter, and only when it is on",
      timeoutMs: SLOW,
      async run(c) {
        const ratio = (p: Pixels) => {
          const [left, right] = [meanColor(p, { x0: 0.05, x1: 0.45, y0: 0.3, y1: 0.7 }).luma, meanColor(p, { x0: 0.55, x1: 0.95, y0: 0.3, y1: 0.7 }).luma];
          return Math.max(left, right) / Math.max(1, Math.min(left, right));
        };
        const off = ratio(await frame(c, { dopplerStrength: 0, exposure: 0.4 }, { elevation: 12 }));
        const on = ratio(await frame(c, { dopplerStrength: 1, exposure: 0.4 }, { elevation: 12 }));
        ok(off < 1.4, `without beaming one side is ${off.toFixed(2)} times brighter`);
        ok(on > 1.5 && on > off * 1.25, `with beaming one side is only ${on.toFixed(2)} times brighter`);
      },
    },
    {
      id: "exposure",
      name: "Exposure changes the brightness of the picture",
      timeoutMs: SLOW,
      async run(c) {
        const [dim, normal] = [meanColor(await frame(c, { exposure: 0.2 }, {})).luma, meanColor(await frame(c, { exposure: 1 }, {})).luma];
        ok(normal > dim * 1.3 && dim > 0.2, `brightness ${dim.toFixed(1)} and ${normal.toFixed(1)}`);
      },
    },
    {
      id: "motion",
      name: "The disk turns with time, and one moment always looks the same",
      timeoutMs: SLOW,
      async run(c) {
        const [a, later, again] = [await frame(c, {}, {}, 1), await frame(c, {}, {}, 4), await frame(c, {}, {}, 1)];
        ok(changedShare(a, later) > 0.01, "the picture does not change with time");
        ok(changedShare(a, again) < 0.01, "the same moment looks different the second time");
      },
    },
    {
      id: "stars",
      name: "The background has stars that move when the camera turns",
      timeoutMs: SLOW,
      async run(c) {
        const sky = { x0: 0, x1: 1, y0: 0, y1: 0.2 };
        const a = await frame(c, { exposure: 2 }, { elevation: 5, distance: 60 });
        const b = await frame(c, { exposure: 2 }, { elevation: 5, distance: 60, azimuth: 40 });
        ok(meanColor(a, sky).luma > 0.3, "the sky is black");
        ok(changedShare(a, b) > 0.002, "turning the camera changes nothing");
      },
    },
    {
      id: "controls",
      name: "The panel has working sliders and the page reports its frame rate and scale",
      timeoutMs: SLOW,
      async run(c) {
        await c.page.waitForTimeout(3000);
        const stats = await c.call<{ fps: number; scale: number }>("stats");
        ok(stats.fps > 0 && stats.scale > 0 && stats.scale <= 2, `stats: ${JSON.stringify(stats)}`);
        const sliders = await c.page.locator('input[type="range"]').count();
        ok(sliders >= 6, `${sliders} sliders`);
      },
    },
  ],
};
