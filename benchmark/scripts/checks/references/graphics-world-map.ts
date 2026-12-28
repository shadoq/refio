// A world on a grid of hexagons, which is the Voronoi diagram of evenly spaced points.
import type { Reference } from "./types";

/* eslint-disable */
function forge(): void {
  let cells: any[] = [], style = "relief";
  function generate(o: any) {
    let s = (o.seed * 7919 + 1) % 2147483647;
    const random = () => (s = (s * 48271) % 2147483647) / 2147483647;
    const cols = Math.round(Math.sqrt(o.points * 1.5)), rows = Math.round(o.points / cols);
    const waves = Array.from({ length: 24 }, (_, i) => [random() * 6.28, (random() - 0.5) * (1 + i), (random() - 0.5) * (1 + i), 1 / (1 + i / 2)]);
    cells = Array.from({ length: cols * rows }, (_, id) => {
      const [c, r] = [id % cols, Math.floor(id / cols)];
      const [x, y] = [c + (r % 2) / 2, r * 0.866];
      const [u, v] = [x / cols, r / rows];
      const noise = waves.reduce((sum, [p, a, b, k]) => sum + k * Math.sin(p + 9 * (a * u + b * v)), 0) / 12;
      const shift = r % 2 ? 0 : -1;
      const around = [[c - 1, r], [c + 1, r], [c + shift, r - 1], [c + shift + 1, r - 1], [c + shift, r + 1], [c + shift + 1, r + 1]];
      const neighbors = around.filter(([a, b]) => a >= 0 && a < cols && b >= 0 && b < rows).map(([a, b]) => b * cols + a);
      return { id, x, y, neighbors, elevation: 0.62 + noise - 1.6 * ((u - 0.5) ** 2 + (v - 0.5) ** 2), water: false, kingdom: null as number | null, v };
    });
    // Flooding inwards from the sea gives every land cell a way down.
    const down: Record<number, number> = {}, order: number[] = [];
    for (const c of cells) c.water = c.elevation < o.seaLevel;
    const open = cells.filter((c) => c.water);
    const seen = new Set(open.map((c) => c.id));
    while (open.length) {
      let k = 0;
      for (let i = Math.max(0, open.length - 60); i < open.length; i++) if (open[i].elevation < open[k].elevation) k = i;
      const c = open.splice(k, 1)[0];
      order.push(c.id);
      for (const n of c.neighbors) {
        if (seen.has(n)) continue;
        seen.add(n);
        down[n] = c.id;
        cells[n].elevation = Math.max(cells[n].elevation, c.elevation + 1e-6);
        open.push(cells[n]);
      }
    }
    for (const c of cells) {
      c.temperature = 35 * (1 - Math.abs(c.v - 0.5) * 2) - 5 + 20 * (o.temperature - 0.5) - (c.water ? 0 : 40 * (c.elevation - o.seaLevel));
      c.rainfall = o.moisture * (1 + Math.sin(c.x / 9) * 0.8);
      const wet = c.rainfall > 0.5, t = c.temperature;
      c.biome = c.water ? "ocean" : t < -8 ? "ice" : t < 0 ? "tundra" : t < 8 ? "taiga" : t < 18 ? (wet ? "temperate forest" : "grassland") : wet ? "rainforest" : c.rainfall > 0.3 ? "savanna" : "desert";
      delete c.v;
    }
    const flow = new Array(cells.length).fill(1);
    for (const id of order.reverse()) if (id in down) flow[down[id]] += flow[id];
    const strong = (c: any) => !c.water && flow[c.id] > 25;
    const rivers = cells.filter((c) => strong(c) && !c.neighbors.some((n: number) => down[n] === c.id && strong(cells[n]))).map((c) => {
      const path = [c.id];
      while (path[path.length - 1] in down) path.push(down[path[path.length - 1]]);
      return path;
    });
    // The largest continent hosts the kingdoms, so that every pair of cities has a road.
    let continent: number[] = [];
    const visited = new Set<number>();
    for (const c of cells) {
      if (c.water || visited.has(c.id)) continue;
      const part = [c.id];
      visited.add(c.id);
      for (const id of part) for (const n of cells[id].neighbors) if (!cells[n].water && !visited.has(n)) { visited.add(n); part.push(n); }
      if (part.length > continent.length) continent = part;
    }
    const kingdoms = Array.from({ length: o.kingdoms }, (_, id) => ({ id, name: "Kingdom " + "ABCDEFGHIJKLMNOPQRSTUVWXYZ"[id] }));
    const cities = kingdoms.map((k) => ({ name: `City ${k.id}`, cell: continent[Math.floor(((k.id + 0.5) / o.kingdoms) * continent.length)], kingdom: k.id }));
    for (const c of cities) cells[c.cell].kingdom = c.kingdom;
    const front = cities.map((c) => c.cell);
    for (const id of front) for (const n of cells[id].neighbors) if (!cells[n].water && cells[n].kingdom === null) { cells[n].kingdom = cells[id].kingdom; front.push(n); }
    const roads = cities.slice(1).map((city, i) => {
      const from: Record<number, number> = { [city.cell]: -1 }, queue = [city.cell];
      for (const id of queue) for (const n of cells[id].neighbors) if (!cells[n].water && !(n in from)) { from[n] = id; queue.push(n); }
      const path = [cities[i].cell];
      while (from[path[path.length - 1]] !== -1) path.push(from[path[path.length - 1]]);
      return path;
    });
    draw();
    return { cells, rivers, roads, cities, kingdoms };
  }
  const canvas = document.querySelector("canvas")!, g = canvas.getContext("2d")!;
  function draw() {
    const k = 1200 / Math.sqrt(cells.length * 1.5);
    for (const c of cells) {
      const e = Math.floor(c.elevation * 255);
      g.fillStyle = style === "relief" ? (c.water ? "#135" : `rgb(${e},200,${e})`) : style === "parchment" ? (c.water ? "#dcb" : "#a86") : c.water ? "#eef" : `hsl(${(c.kingdom ?? 9) * 40},90%,50%)`;
      g.fillRect(c.x * k, c.y * k, k + 1, k + 1);
    }
  }
  (window as any).bench = { generate, setStyle(s: string) { style = s; draw(); }, exportPng: () => canvas.toDataURL("image/png") };
}
/* eslint-enable */

export const reference: Reference = {
  html: `<!doctype html><title>reference</title><body style="margin:0"><canvas width="1280" height="800"></canvas><script>const __name = (f) => f;(${forge.toString()})();</script>`,
};
