import type { CheckContext, CheckSuite } from "../lib/types";
import { changedShare } from "../lib/pixels";
import { eq, ok } from "../lib/assert";

interface Cell {
  id: number;
  x: number;
  y: number;
  neighbors: number[];
  elevation: number;
  water: boolean;
  biome: string;
  temperature: number;
  rainfall: number;
  kingdom: number | null;
}

interface World {
  cells: Cell[];
  rivers: number[][];
  roads: number[][];
  cities: { name: string; cell: number; kingdom: number }[];
  kingdoms: { id: number; name: string }[];
}

const OPTIONS = { seed: 42, points: 5000, seaLevel: 0.5, temperature: 0.5, moisture: 0.5, kingdoms: 6 };

async function world({ call }: CheckContext, over: object = {}): Promise<World> {
  const w = await call<World>("generate", { ...OPTIONS, ...over });
  ok(Array.isArray(w?.cells) && w.cells.length > 0, "generate() returned no cells");
  ok(w.cells.every((c, i) => c.id === i), "a cell's id must be its position in the list");
  return w;
}

const mean = (values: number[]) => values.reduce((a, b) => a + b, 0) / Math.max(1, values.length);
const landShare = (w: World) => w.cells.filter((c) => !c.water).length / w.cells.length;
const GEOMETRY = 30_000;

export const suite: CheckSuite = {
  taskId: "graphics-world-map",
  version: 1,
  usesBench: true,
  checks: [
    {
      id: "same-seed",
      name: "The same seed gives the same world, another seed a different one",
      timeoutMs: GEOMETRY,
      async run(c) {
        const [a, b, other] = [await world(c), await world(c), await world(c, { seed: 43 })];
        eq(JSON.stringify(a) === JSON.stringify(b), true, "two worlds from seed 42 are equal");
        ok(JSON.stringify(a.cells) !== JSON.stringify(other.cells), "seed 43 gives the same cells as seed 42");
      },
    },
    {
      id: "point-count",
      name: "The number of cells follows the setting and points keep their distance",
      timeoutMs: GEOMETRY,
      async run(c) {
        const w = await world(c);
        ok(Math.abs(w.cells.length - 5000) <= 750, `${w.cells.length} cells for 5000 points`);
        const xs = w.cells.map((q) => q.x), ys = w.cells.map((q) => q.y);
        const area = (Math.max(...xs) - Math.min(...xs)) * (Math.max(...ys) - Math.min(...ys));
        const spacing = Math.sqrt(area / w.cells.length);
        const tooClose = w.cells.filter((q) => q.neighbors.some((n) => Math.hypot(q.x - w.cells[n].x, q.y - w.cells[n].y) < spacing * 0.45));
        ok(tooClose.length < w.cells.length * 0.01, `${tooClose.length} cells sit too close to a neighbour`);
      },
    },
    {
      id: "voronoi",
      name: "Neighbours form a real Voronoi diagram: mutual, about six each, always including the nearest cell",
      timeoutMs: GEOMETRY,
      async run(c) {
        const w = await world(c);
        ok(w.cells.every((q) => q.neighbors.every((n) => w.cells[n]?.neighbors.includes(q.id) && n !== q.id)), "a neighbour relation is not mutual");
        const average = mean(w.cells.map((q) => q.neighbors.length));
        ok(average > 5.5 && average <= 6, `${average.toFixed(2)} neighbours on average`);
        for (let i = 0; i < w.cells.length; i += 23) {
          const q = w.cells[i];
          const d = (n: Cell) => Math.hypot(n.x - q.x, n.y - q.y);
          let nearest = Infinity;
          for (const n of w.cells) if (n !== q) nearest = Math.min(nearest, d(n));
          ok(q.neighbors.some((n) => d(w.cells[n]) <= nearest + 1e-6), `the nearest cell to cell ${i} is not its neighbour`);
        }
      },
    },
    {
      id: "sea-level",
      name: "Raising the sea level floods land",
      timeoutMs: GEOMETRY,
      async run(c) {
        const [low, normal, high] = [landShare(await world(c, { seaLevel: 0.3 })), landShare(await world(c)), landShare(await world(c, { seaLevel: 0.7 }))];
        ok(low > normal && normal > high, `land shares: ${[low, normal, high].map((s) => s.toFixed(2))}`);
        ok(normal > 0.1 && normal < 0.9, `land share at the default level: ${normal.toFixed(2)}`);
      },
    },
    {
      id: "rivers",
      name: "Rivers run through neighbouring cells, never uphill, and end in water",
      timeoutMs: GEOMETRY,
      async run(c) {
        const w = await world(c);
        ok(w.rivers.length >= 3, `only ${w.rivers.length} rivers`);
        for (const river of w.rivers) {
          ok(river.length >= 2, "a river of a single cell");
          for (let i = 1; i < river.length; i++) {
            const [from, to] = [w.cells[river[i - 1]], w.cells[river[i]]];
            ok(from.neighbors.includes(to.id), "a river jumps between cells that do not touch");
            ok(to.elevation <= from.elevation + 1e-9, "a river flows uphill");
          }
          const mouth = w.cells[river[river.length - 1]];
          const joins = w.rivers.some((other) => other !== river && other.slice(0, -1).includes(mouth.id));
          ok(mouth.water || joins, "a river ends on dry land");
        }
      },
    },
    {
      id: "climate",
      name: "High ground is colder than low ground at the same latitude",
      timeoutMs: GEOMETRY,
      async run(c) {
        const w = await world(c);
        const ys = w.cells.map((q) => q.y);
        const [top, height] = [Math.min(...ys), Math.max(...ys) - Math.min(...ys)];
        let colder = 0, bands = 0;
        for (let b = 0; b < 10; b++) {
          const band = w.cells.filter((q) => !q.water && Math.floor(((q.y - top) / height) * 9.999) === b).sort((p, q) => p.elevation - q.elevation);
          if (band.length < 40) continue;
          const quarter = Math.floor(band.length / 4);
          bands++;
          if (mean(band.slice(-quarter).map((q) => q.temperature)) < mean(band.slice(0, quarter).map((q) => q.temperature))) colder++;
        }
        ok(bands >= 3 && colder >= bands * 0.8, `high ground is colder in ${colder} of ${bands} latitude bands`);
      },
    },
    {
      id: "biomes",
      name: "There are at least five land biomes and they fit the climate",
      timeoutMs: GEOMETRY,
      async run(c) {
        const land = (await world(c)).cells.filter((q) => !q.water);
        const names = new Set(land.map((q) => q.biome.toLowerCase()));
        ok(names.size >= 5, `biomes: ${[...names].join(", ")}`);
        const temperature = (pattern: RegExp) => land.filter((q) => pattern.test(q.biome)).map((q) => q.temperature);
        const [cold, hot] = [temperature(/ice|tundra|taiga/i), temperature(/desert|savann|rainforest/i)];
        ok(cold.length > 0 && hot.length > 0, `biomes: ${[...names].join(", ")}`);
        ok(mean(cold) < mean(hot), "cold biomes are warmer than hot ones");
      },
    },
    {
      id: "moisture",
      name: "The moisture setting makes the land wetter and the temperature setting warmer",
      timeoutMs: GEOMETRY,
      async run(c) {
        const land = async (over: object) => (await world(c, over)).cells.filter((q) => !q.water);
        const rain = (cells: Cell[]) => mean(cells.map((q) => q.rainfall));
        const heat = (cells: Cell[]) => mean(cells.map((q) => q.temperature));
        ok(rain(await land({ moisture: 0.9 })) > rain(await land({ moisture: 0.1 })), "rainfall does not follow the setting");
        ok(heat(await land({ temperature: 0.9 })) > heat(await land({ temperature: 0.1 })), "temperature does not follow the setting");
      },
    },
    {
      id: "kingdoms",
      name: "Kingdoms have the requested number, distinct names and own only land",
      timeoutMs: GEOMETRY,
      async run(c) {
        const w = await world(c);
        eq(w.kingdoms.length, 6, "kingdoms");
        eq(new Set(w.kingdoms.map((k) => k.name)).size, 6, "distinct names");
        const owned = new Set(w.cells.flatMap((q) => (q.kingdom === null ? [] : [q.kingdom])));
        ok(w.kingdoms.every((k) => owned.has(k.id)), "a kingdom owns no cells");
        ok(w.cells.every((q) => !q.water || q.kingdom === null), "a kingdom owns water");
      },
    },
    {
      id: "cities-roads",
      name: "Cities stand on their kingdom's land and roads join them over neighbouring land cells",
      timeoutMs: GEOMETRY,
      async run(c) {
        const w = await world(c);
        ok(w.cities.length >= 6, `${w.cities.length} cities`);
        for (const city of w.cities) ok(!w.cells[city.cell].water && w.cells[city.cell].kingdom === city.kingdom, `${city.name} is not on its kingdom's land`);
        const places = new Set(w.cities.map((q) => q.cell));
        ok(w.roads.length >= 3, `${w.roads.length} roads`);
        for (const road of w.roads) {
          ok(places.has(road[0]) && places.has(road[road.length - 1]), "a road does not start and end in a city");
          ok(road.every((id, i) => i === 0 || w.cells[id].neighbors.includes(road[i - 1])), "a road jumps between cells that do not touch");
          ok(road.every((id) => !w.cells[id].water), "a road crosses water");
        }
      },
    },
    {
      id: "speed",
      name: "Ten thousand cells are generated within 6 seconds",
      timeoutMs: GEOMETRY,
      async run(c) {
        const started = Date.now();
        const w = await world(c, { points: 10_000 });
        ok(w.cells.length > 8000, `${w.cells.length} cells`);
        ok(Date.now() - started < 6000, `it took ${Date.now() - started} ms`);
      },
    },
    {
      id: "styles",
      name: "The three map styles look clearly different and PNG export works",
      timeoutMs: GEOMETRY,
      async run(c) {
        await world(c);
        const shots = [];
        for (const style of ["relief", "parchment", "political"]) {
          await c.call("setStyle", style);
          await c.page.waitForTimeout(1200);
          shots.push(await c.shot());
        }
        for (const [a, b] of [[0, 1], [1, 2], [0, 2]]) ok(changedShare(shots[a], shots[b]) > 0.1, `styles ${a + 1} and ${b + 1} look alike`);
        const png = await c.call<string>("exportPng");
        ok(typeof png === "string" && png.startsWith("data:image/png;base64,") && png.length > 5000, "exportPng() did not return a PNG data URL");
      },
    },
  ],
};
