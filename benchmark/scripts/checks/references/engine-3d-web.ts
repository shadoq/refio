// A small engine that casts one ray per pixel on a coarse canvas. Bodies do not rotate,
// which none of the checks needs.
import type { Reference } from "./types";

/* eslint-disable */
function engine(game: string | null): void {
  type V = number[];
  const add = (a: V, b: V, k = 1) => a.map((x, i) => x + k * b[i]);
  const dot = (a: V, b: V) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
  const unit = (a: V) => a.map((x) => x / Math.hypot(...a));
  // Matrices are three columns and a translation.
  type M = { c: V[]; t: V };
  const turn = (m: V[], v: V) => add(add(m[0].map((x) => x * v[0]), m[1], v[1]), m[2], v[2]);
  const transpose = (m: V[]) => [0, 1, 2].map((i) => m.map((c) => c[i]));
  const cross = (a: V, b: V) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
  const invert = (m: V[]) => {
    const d = dot(m[0], cross(m[1], m[2]));
    return transpose([cross(m[1], m[2]), cross(m[2], m[0]), cross(m[0], m[1])].map((r) => r.map((x) => x / d)));
  };
  const DEFAULTS: any = {
    Transform: { position: [0, 0, 0], rotation: [0, 0, 0], scale: [1, 1, 1] },
    MeshRenderer: { mesh: "cube", color: [1, 1, 1], metallic: 0, roughness: 0.5, emissive: [0, 0, 0] },
    Light: { type: "directional", color: [1, 1, 1], intensity: 1 },
    Camera: { fov: 60 },
    RigidBody: { mass: 1, velocity: [0, 0, 0], useGravity: true, isKinematic: false, restitution: 0 },
    Collider: { shape: "box", size: [1, 1, 1], radius: 0.5, isTrigger: false },
    Script: { source: "" },
  };
  const clone = (x: any) => JSON.parse(JSON.stringify(x));
  let scene: any = { next: 1, entities: {}, prefabs: {} }, past: string[] = [], future: string[] = [], before: string | null = null;
  let running: Record<string, any> = {}, touching = new Set<string>();
  const keys = new Set<string>();
  const all = (): any[] => Object.values(scene.entities);
  const get = (id: string) => scene.entities[id] ?? (() => { throw new Error(`no entity ${id}`); })();
  const edit = () => { if (before === null) { past.push(JSON.stringify(scene)); future = []; } };

  function world(e: any): M {
    const { position, rotation, scale } = e.components.Transform;
    const [x, y, z] = rotation.map((d: number) => (d * Math.PI) / 180);
    const [cx, sx, cy, sy, cz, sz] = [Math.cos(x), Math.sin(x), Math.cos(y), Math.sin(y), Math.cos(z), Math.sin(z)];
    const about = [[[1, 0, 0], [0, cx, sx], [0, -sx, cx]], [[cy, 0, -sy], [0, 1, 0], [sy, 0, cy]], [[cz, sz, 0], [-sz, cz, 0], [0, 0, 1]]];
    const c = [0, 1, 2].map((i) => turn(about[0], turn(about[1], about[2][i].map((v) => v * scale[i]))));
    if (!e.parent) return { c, t: position };
    const p = world(get(e.parent));
    return { c: c.map((v) => turn(p.c, v)), t: add(p.t, turn(p.c, position)) };
  }

  function destroy(id: string) {
    const e = get(id);
    for (const child of [...e.children]) destroy(child);
    if (e.parent) get(e.parent).children = get(e.parent).children.filter((c: string) => c !== id);
    delete scene.entities[id];
    delete running[id];
  }
  function create(name: string, parent: string | null) {
    const id = `e${scene.next++}`;
    scene.entities[id] = { id, name, parent, children: [], components: { Transform: clone(DEFAULTS.Transform) } };
    if (parent) get(parent).children.push(id);
    return id;
  }
  const tree = (id: string): any => ({ name: get(id).name, components: clone(get(id).components), children: get(id).children.map(tree) });
  function plant(t: any, parent: string | null): string {
    const id = create(t.name, parent);
    get(id).components = clone(t.components);
    for (const child of t.children) plant(child, id);
    return id;
  }
  function instantiate(prefab: string, o: any = {}) {
    const id = plant(scene.prefabs[prefab], null);
    if (o.position) get(id).components.Transform.position = o.position;
    return id;
  }

  const handle = (id: string) => ({
    id,
    get name() { return get(id).name; },
    get position() { return [...get(id).components.Transform.position]; },
    set position(p) { get(id).components.Transform.position = p; },
    get velocity() { return [...get(id).components.RigidBody.velocity]; },
    set velocity(v) { get(id).components.RigidBody.velocity = v; },
  });
  const api = { find: (name: string) => { const e = all().find((x) => x.name === name); return e ? handle(e.id) : null; }, destroy, instantiate };
  const emit = (id: string, event: string, ...args: any[]) => { try { running[id]?.[event]?.(...args); } catch (e) { console.warn(String(e)); } };

  // The bodies' shapes as axis-aligned boxes or spheres.
  const shape = (e: any) => {
    const m = world(e), k = e.components.Collider, s = m.c.map((v) => Math.hypot(...v));
    return { e, t: m.t, ball: k.shape === "sphere" ? k.radius * s[0] : 0, half: k.size.map((x: number, i: number) => (x * s[i]) / 2) };
  };
  // Direction from b to a and depth of the overlap, or null.
  function overlap(a: any, b: any): { n: V; depth: number } | null {
    if (!a.ball && b.ball) { const o = overlap(b, a); return o && { n: o.n.map((x) => -x), depth: o.depth }; }
    const d = add(a.t, b.t, -1);
    if (a.ball) {
      const nearest = b.ball ? [0, 0, 0] : d.map((x, i) => Math.max(-b.half[i], Math.min(b.half[i], x)));
      const gap = add(d, nearest, -1), l = Math.hypot(...gap), depth = a.ball + b.ball - l;
      if (l === 0) return { n: [0, 1, 0], depth };
      return depth > 0 ? { n: gap.map((x) => x / l), depth } : null;
    }
    const depths = d.map((x, i) => a.half[i] + b.half[i] - Math.abs(x)), i = depths.indexOf(Math.min(...depths));
    return depths[i] > 0 ? { n: [0, 1, 2].map((k) => (k === i ? Math.sign(d[i]) || 1 : 0)), depth: depths[i] } : null;
  }
  function tick(dt: number) {
    for (const e of all()) {
      const source = e.components.Script?.source;
      if (source === undefined || e.id in running) continue;
      running[e.id] = null;
      try { running[e.id] = new Function("entity", "scene", "input", source)(handle(e.id), api, { isDown: (k: string) => keys.has(k) }); } catch (x) { console.warn(String(x)); }
      emit(e.id, "start");
    }
    for (const id of Object.keys(running)) emit(id, "update", dt);
    const mobile = (e: any) => e.components.RigidBody && !e.components.RigidBody.isKinematic;
    for (const e of all().filter(mobile)) {
      const b = e.components.RigidBody;
      if (b.useGravity) b.velocity = add(b.velocity, [0, -9.81 * dt, 0]);
      e.components.Transform.position = add(e.components.Transform.position, b.velocity, dt);
    }
    const now = new Map<string, [any, any, boolean]>();
    for (let round = 0; round < 8; round++) {
      const list = all().filter((e) => e.components.Collider);
      for (let i = 0; i < list.length; i++) for (let j = 0; j < i; j++) {
        const [a, b] = [list[i], list[j]];
        if (!mobile(a) && !mobile(b)) continue;
        const hit = overlap(shape(a), shape(b));
        if (!hit) continue;
        const trigger = a.components.Collider.isTrigger || b.components.Collider.isTrigger;
        now.set(`${a.id} ${b.id}`, [a, b, trigger]);
        if (trigger) continue;
        const [wa, wb] = [a, b].map((e) => (mobile(e) ? 1 / e.components.RigidBody.mass : 0));
        const v = (e: any) => e.components.RigidBody?.velocity ?? [0, 0, 0];
        const closing = dot(add(v(a), v(b), -1), hit.n);
        const bounce = closing < -0.5 ? Math.max(a.components.RigidBody?.restitution ?? 0, b.components.RigidBody?.restitution ?? 0) : 0;
        const push = closing < 0 ? (-(1 + bounce) * closing) / (wa + wb) : 0;
        for (const [e, w] of [[a, wa], [b, -wb]] as const) {
          if (!w) continue;
          e.components.RigidBody.velocity = add(v(e), hit.n, push * w);
          e.components.Transform.position = add(e.components.Transform.position, hit.n, (hit.depth * w) / (wa + wb));
        }
      }
    }
    for (const [key, [a, b, trigger]] of now) {
      if (touching.has(key)) continue;
      const [ha, hb] = [{ id: a.id, name: a.name }, { id: b.id, name: b.name }];
      emit(a.id, trigger ? "onTrigger" : "onCollision", hb);
      emit(b.id, trigger ? "onTrigger" : "onCollision", ha);
    }
    touching = new Set(now.keys());
  }

  // Nearest hit of a ray with a unit cube or ball brought into the entity's own space.
  function strike(m: M, inverse: V[], half: V, ball: number, o: V, d: V) {
    const p = turn(inverse, add(o, m.t, -1)), q = turn(inverse, d);
    let t: number, n: V;
    if (ball) {
      const [a, b, c] = [dot(q, q), dot(p, q), dot(p, p) - ball * ball], disc = b * b - a * c;
      if (disc < 0) return null;
      t = (-b - Math.sqrt(disc)) / a;
      n = add(p, q, t);
    } else {
      let [near, far, axis] = [-Infinity, Infinity, 0];
      for (let i = 0; i < 3; i++) {
        const [u, v] = [(-half[i] - p[i]) / q[i], (half[i] - p[i]) / q[i]];
        if (Number.isNaN(u) || Number.isNaN(v)) return null;
        if (Math.min(u, v) > near) { near = Math.min(u, v); axis = i; }
        far = Math.min(far, Math.max(u, v));
      }
      if (near > far) return null;
      t = near;
      n = [0, 1, 2].map((i) => (i === axis ? -Math.sign(q[i]) : 0));
    }
    return t > 1e-4 ? { t, n: unit(turn(transpose(inverse), n)) } : null;
  }

  const canvas = document.querySelector("canvas")!, g = canvas.getContext("2d")!;
  function renderFrame() {
    const [W, H] = [canvas.width, canvas.height], image = g.createImageData(W, H);
    const camera = all().find((e) => e.components.Camera);
    const eye = camera ? world(camera) : { c: [[1, 0, 0], [0, 1, 0], [0, 0, 1]], t: [0, 0, 5] };
    const tan = Math.tan(((camera?.components.Camera.fov ?? 60) * Math.PI) / 360);
    const things = all().filter((e) => e.components.MeshRenderer).map((e) => {
      const m = world(e), r = e.components.MeshRenderer;
      return { m, inverse: invert(m.c), r, half: r.mesh === "plane" ? [0.5, 1e-4, 0.5] : [0.5, 0.5, 0.5], ball: r.mesh === "sphere" ? 0.5 : 0 };
    });
    const lights = all().filter((e) => e.components.Light).map((e) => ({ ...e.components.Light, m: world(e) }));
    const trace = (o: V, d: V) => {
      let best: any = null;
      for (const x of things) { const h = strike(x.m, x.inverse, x.half, x.ball, o, d); if (h && (!best || h.t < best.t)) best = { ...h, r: x.r }; }
      return best;
    };
    for (let i = 0; i < W * H; i++) {
      const d = unit(turn(eye.c, [(((i % W) + 0.5) / W * 2 - 1) * tan * (W / H), (1 - ((Math.floor(i / W) + 0.5) / H) * 2) * tan, -1]));
      const hit = trace(eye.t, d);
      let color = [0.02, 0.02, 0.03];
      if (hit) {
        const p = add(add(eye.t, d, hit.t), hit.n, 1e-3), { r, n } = hit;
        color = r.color.map((c: number, k: number) => c * 0.08 + r.emissive[k]);
        for (const l of lights) {
          const toward = l.type === "point" ? add(l.m.t, p, -1) : unit(l.m.c[2]);
          const dir = unit(toward), facing = dot(n, dir), block = facing > 0 ? trace(p, dir) : null;
          if (facing <= 0 || (block && (l.type !== "point" || block.t < Math.hypot(...toward)))) continue;
          const power = l.intensity / (l.type === "point" ? dot(toward, toward) : 1);
          const shine = Math.pow(Math.max(0, dot(n, unit(add(dir, d, -1)))), 2 / (r.roughness ** 4 + 1e-3)) * (1 - r.roughness);
          color = color.map((c, k) => c + power * l.color[k] * (r.color[k] * (1 - r.metallic) * facing * 0.5 + shine * (r.metallic ? r.color[k] : 0.3)));
        }
      }
      color.forEach((c, k) => { image.data[i * 4 + k] = 255 * Math.pow(Math.min(1, c), 1 / 2.2); });
      image.data[i * 4 + 3] = 255;
    }
    g.putImageData(image, 0, 0);
  }

  const bench = {
    reset() { scene = { next: 1, entities: {}, prefabs: {} }; [past, future, before, running, touching] = [[], [], null, {}, new Set()]; keys.clear(); },
    createEntity(o: any) { edit(); return create(o.name, o.parent ?? null); },
    destroyEntity(id: string) { edit(); destroy(id); },
    getEntity: (id: string) => scene.entities[id] ?? null,
    listEntities: () => Object.keys(scene.entities),
    setComponent(id: string, type: string, data: any) { edit(); const c = get(id).components; c[type] = clone({ ...DEFAULTS[type], ...c[type], ...data }); },
    removeComponent(id: string, type: string) { edit(); delete get(id).components[type]; },
    worldTransform: (id: string) => ({ position: world(get(id)).t }),
    play() { before = JSON.stringify(scene); running = {}; touching = new Set(); },
    stop() { if (before !== null) scene = JSON.parse(before); before = null; running = {}; },
    step(dt: number, n: number) { if (before === null) throw new Error("not playing"); for (let i = 0; i < n; i++) tick(dt); },
    saveScene: () => JSON.stringify(scene),
    loadScene(text: string) { edit(); scene = JSON.parse(text); },
    createPrefab(id: string) { edit(); const p = `p${scene.next++}`; scene.prefabs[p] = tree(id); return p; },
    instantiate(prefab: string, o: any) { edit(); return instantiate(prefab, o); },
    undo() { if (past.length) { future.push(JSON.stringify(scene)); scene = JSON.parse(past.pop()!); } },
    redo() { if (future.length) { past.push(JSON.stringify(scene)); scene = JSON.parse(future.pop()!); } },
    raycast(o: any) {
      let best: any = null;
      const d = unit(o.direction);
      for (const e of all().filter((x) => x.components.Collider)) {
        const m = world(e), k = e.components.Collider;
        const h = strike(m, invert(m.c), k.size.map((x: number) => x / 2), k.shape === "sphere" ? k.radius : 0, o.origin, d);
        if (h && h.t <= o.maxDistance && (!best || h.t < best.distance)) best = { entity: e.id, distance: h.t, point: add(o.origin, d, h.t), normal: h.n };
      }
      return best;
    },
    setKey(key: string, down: boolean) { down ? keys.add(key) : keys.delete(key); },
    setUiVisible() {},
    renderFrame,
    exportGame: () => `<!doctype html>${document.body.innerHTML.split("<script")[0]}<script>const __name = (f) => f;(${engine.toString()})(${JSON.stringify(JSON.stringify(scene)).replace(/</g, "\\u003c")});</` + "script>",
  };
  addEventListener("keydown", (e) => keys.add(e.key));
  addEventListener("keyup", (e) => keys.delete(e.key));
  if (game === null) (window as any).bench = bench;
  else {
    bench.loadScene(game);
    bench.play();
    setInterval(() => { tick(1 / 30); renderFrame(); }, 33);
  }
}
/* eslint-enable */

export const reference: Reference = {
  html: `<!doctype html><title>reference</title><body style="margin:0"><canvas width="160" height="100" style="position:fixed;left:0;top:0;width:100vw;height:100vh"></canvas><script>const __name = (f) => f;(${engine.toString()})(null);</script>`,
};
