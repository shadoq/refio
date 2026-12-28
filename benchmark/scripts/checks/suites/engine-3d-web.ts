import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { pathToFileURL } from "node:url";
import type { CheckContext, CheckSuite } from "../lib/types";
import { changedShare, meanColor, screenshotPixels, type Pixels } from "../lib/pixels";
import { eq, near, ok } from "../lib/assert";

type Vector = [number, number, number];

interface Entity {
  id: string;
  name: string;
  parent: string | null;
  children: string[];
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  components: Record<string, any>;
}

const FRAME = 1 / 60;

// Creates an entity with its components and returns its id.
async function spawn(c: CheckContext, name: string, components: Record<string, object>, parent: string | null = null): Promise<string> {
  const id = await c.call<string>("createEntity", { name, parent });
  ok(typeof id === "string" && id.length > 0, `createEntity() returned ${JSON.stringify(id)}`);
  for (const [type, data] of Object.entries(components)) await c.call("setComponent", id, type, data);
  return id;
}

async function position(c: CheckContext, id: string): Promise<Vector> {
  const p = (await c.call<{ position: Vector }>("worldTransform", id))?.position;
  ok(Array.isArray(p) && p.length === 3 && p.every(Number.isFinite), `worldTransform() gave no position: ${JSON.stringify(p)}`);
  return p;
}

const at = (x: number, y: number, z: number, more: object = {}) => ({ position: [x, y, z], rotation: [0, 0, 0], scale: [1, 1, 1], ...more });
const BOX = { shape: "box", size: [1, 1, 1], isTrigger: false };
const BALL = { shape: "sphere", radius: 0.5, isTrigger: false };
const body = (more: object = {}) => ({ mass: 1, velocity: [0, 0, 0], useGravity: true, isKinematic: false, restitution: 0, ...more });
const material = (color: Vector, more: object = {}) => ({ mesh: "cube", color, metallic: 0, roughness: 0.8, emissive: [0, 0, 0], ...more });
const floor = { Transform: at(0, -0.5, 0, { scale: [20, 1, 20] }), Collider: BOX };
const script = (source: string) => ({ Script: { source } });

async function simulate(c: CheckContext, seconds: number): Promise<void> {
  await c.call("step", FRAME, Math.round(seconds / FRAME));
}

// The game view alone, as large as the window.
async function picture(c: CheckContext): Promise<Pixels> {
  await c.call("setUiVisible", false);
  await c.call("renderFrame");
  return c.shot();
}

const middle = (p: Pixels, dx = 0) => meanColor(p, { x0: 0.49 + dx, x1: 0.51 + dx, y0: 0.485, y1: 0.515 });

export const suite: CheckSuite = {
  taskId: "engine-3d-web",
  version: 1,
  usesBench: true,
  gpu: true,
  checks: [
    {
      id: "hierarchy",
      name: "Entities form a tree, and destroying one destroys its children",
      async run(c) {
        await c.call("reset");
        const root = await spawn(c, "root", {});
        const child = await spawn(c, "child", {}, root);
        const leaf = await spawn(c, "leaf", {}, child);
        const other = await spawn(c, "other", {});
        const e = await c.call<Entity>("getEntity", child);
        eq([e.name, e.parent, e.children], ["child", root, [leaf]], "[name, parent, children]");
        await c.call("destroyEntity", root);
        eq(await c.call("listEntities"), [other], "remaining entities");
        eq(await c.call("getEntity", leaf), null, "a destroyed entity");
      },
    },
    {
      id: "transforms",
      name: "World transforms combine the parent's position, rotation and scale",
      async run(c) {
        await c.call("reset");
        const parent = await spawn(c, "parent", { Transform: at(10, 0, 0, { rotation: [0, 90, 0], scale: [2, 2, 2] }) });
        const child = await spawn(c, "child", { Transform: at(1, 3, 0) }, parent);
        const p = await position(c, child);
        [10, 6, -2].forEach((v, i) => near(p[i], v, 1e-3, `${"xyz"[i]} of the child`));
      },
    },
    {
      id: "gravity",
      name: "A free body falls 4.9 m in the first second, one without gravity stays",
      async run(c) {
        await c.call("reset");
        const falling = await spawn(c, "falling", { Transform: at(0, 10, 0), RigidBody: body(), Collider: BOX });
        const floating = await spawn(c, "floating", { Transform: at(5, 10, 0), RigidBody: body({ useGravity: false }), Collider: BOX });
        await c.call("play");
        await simulate(c, 1);
        near((await position(c, falling))[1], 5.1, 0.2, "height after one second");
        near((await position(c, floating))[1], 10, 1e-3, "height without gravity");
      },
    },
    {
      id: "resting",
      name: "A dropped box comes to rest on the floor, and a stack of three stays up",
      async run(c) {
        await c.call("reset");
        await spawn(c, "floor", floor);
        const boxes: string[] = [];
        for (const y of [0.6, 1.7, 2.8]) boxes.push(await spawn(c, "box", { Transform: at(0, y, 0), RigidBody: body(), Collider: BOX }));
        const dropped = await spawn(c, "dropped", { Transform: at(5, 4, 0), RigidBody: body(), Collider: BOX });
        await c.call("play");
        await simulate(c, 4);
        near((await position(c, dropped))[1], 0.5, 0.06, "height of the dropped box");
        for (const [i, id] of boxes.entries()) {
          const [x, y] = await position(c, id);
          near(y, 0.5 + i, 0.12, `height of box ${i + 1}`);
          near(x, 0, 0.1, `x of box ${i + 1}`);
        }
      },
    },
    {
      id: "bounce",
      name: "Restitution decides how high a ball bounces",
      async run(c) {
        const highest = async (restitution: number) => {
          await c.call("reset");
          await spawn(c, "floor", floor);
          const ball = await spawn(c, "ball", { Transform: at(0, 3.5, 0), RigidBody: body({ restitution }), Collider: BALL });
          await c.call("play");
          // It lands after 0.78 s.
          await simulate(c, 0.95);
          let top = 0;
          for (let i = 0; i < 14; i++) {
            await c.call("step", FRAME, 4);
            top = Math.max(top, (await position(c, ball))[1]);
          }
          return top;
        };
        near(await highest(0.9), 2.9, 0.5, "height of the bounce with restitution 0.9");
        near(await highest(0), 0.5, 0.15, "height of the bounce with restitution 0");
      },
    },
    {
      id: "momentum",
      name: "Two colliding balls exchange momentum according to their masses",
      async run(c) {
        await c.call("reset");
        const free = { useGravity: false, restitution: 1 };
        const heavy = await spawn(c, "heavy", { Transform: at(-2, 0, 0), RigidBody: body({ ...free, mass: 3, velocity: [2, 0, 0] }), Collider: BALL });
        const light = await spawn(c, "light", { Transform: at(0, 0, 0), RigidBody: body({ ...free, mass: 1 }), Collider: BALL });
        await c.call("play");
        await simulate(c, 1.5);
        const velocity = async (id: string) => (await c.call<Entity>("getEntity", id)).components.RigidBody.velocity[0];
        near(await velocity(heavy), 1, 0.1, "speed of the heavy ball");
        near(await velocity(light), 3, 0.15, "speed of the light ball");
      },
    },
    {
      id: "script-update",
      name: "A script's start and update run with the right time step and move their entity",
      async run(c) {
        await c.call("reset");
        const source = `let speed = 0;
return { start() { speed = 3; }, update(dt) { const [x, y, z] = entity.position; entity.position = [x + speed * dt, y, z]; } };`;
        const mover = await spawn(c, "mover", { Transform: at(0, 0, 0), ...script(source) });
        await simulate(c, 1).catch(() => undefined);
        near((await position(c, mover))[0], 0, 1e-6, "x before play");
        await c.call("play");
        await simulate(c, 2);
        near((await position(c, mover))[0], 6, 0.06, "x after two seconds");
      },
    },
    {
      id: "script-input",
      name: "Scripts read held keys",
      async run(c) {
        await c.call("reset");
        const source = `return { update(dt) { if (input.isDown("ArrowRight")) entity.position = [entity.position[0] + dt, 0, 0]; } };`;
        const player = await spawn(c, "player", { Transform: at(0, 0, 0), ...script(source) });
        await c.call("play");
        await simulate(c, 1);
        await c.call("setKey", "ArrowRight", true);
        await simulate(c, 1);
        await c.call("setKey", "ArrowRight", false);
        await simulate(c, 1);
        near((await position(c, player))[0], 1, 0.03, "x after holding the key for one of three seconds");
      },
    },
    {
      id: "collision-events",
      name: "onCollision reports the other entity, and a trigger reports without blocking",
      async run(c) {
        await c.call("reset");
        await spawn(c, "floor", floor);
        const zone = await spawn(c, "zone", {
          Transform: at(0, 3, 0),
          Collider: { ...BOX, isTrigger: true },
          ...script(`return { onTrigger(other) { scene.find("log").position = [scene.find("log").position[0] + 1, 0, 0]; if (other.name !== "ball") throw new Error("wrong entity"); } };`),
        });
        const log = await spawn(c, "log", { Transform: at(100, 0, 0) });
        const ball = await spawn(c, "ball", {
          Transform: at(0, 6, 0),
          RigidBody: body(),
          Collider: BALL,
          ...script(`return { onCollision(other) { if (other.name === "floor") scene.destroy(scene.find("target").id); } };`),
        });
        const target = await spawn(c, "target", {});
        await c.call("play");
        await simulate(c, 0.5);
        ok(await c.call("getEntity", target), "the ball reported the floor before touching it");
        await simulate(c, 2);
        near((await position(c, ball))[1], 0.5, 0.1, "height of the ball, which must fall through the trigger");
        eq(await c.call("getEntity", target), null, "the entity destroyed on collision");
        eq((await position(c, log))[0], 101, "x of the log entity (one trigger event)");
        ok(await c.call("getEntity", zone), "the trigger is gone");
      },
    },
    {
      id: "script-error",
      name: "A broken script does not stop the others",
      async run(c) {
        await c.call("reset");
        await spawn(c, "syntax", script("return {{{"));
        await spawn(c, "runtime", script("return { update() { nothing.here(); } };"));
        const good = await spawn(c, "good", { Transform: at(0, 0, 0), ...script("return { update(dt) { entity.position = [entity.position[0] + dt, 0, 0]; } };") });
        await c.call("play");
        await simulate(c, 1);
        near((await position(c, good))[0], 1, 0.03, "x of the entity with the working script");
      },
    },
    {
      id: "play-stop",
      name: "Stop brings back the scene as it was before play",
      async run(c) {
        await c.call("reset");
        const box = await spawn(c, "box", { Transform: at(0, 5, 0), RigidBody: body(), Collider: BOX });
        const gone = await spawn(c, "gone", script("return { start() { scene.destroy(entity.id); } };"));
        await c.call("play");
        await simulate(c, 1);
        ok((await position(c, box))[1] < 4, "the box did not fall during play");
        eq(await c.call("getEntity", gone), null, "the entity that destroys itself");
        await c.call("stop");
        near((await position(c, box))[1], 5, 1e-6, "height after stop");
        eq((await c.call<Entity>("getEntity", gone))?.name, "gone", "name of the restored entity");
      },
    },
    {
      id: "save-load",
      name: "A saved scene loads back with its tree and behaves the same",
      async run(c) {
        await c.call("reset");
        const parent = await spawn(c, "parent", { Transform: at(1, 2, 3) });
        await spawn(c, "child", { Transform: at(0, 1, 0), MeshRenderer: material([0.2, 0.4, 0.6]) }, parent);
        await spawn(c, "faller", { Transform: at(0, 9, 0), RigidBody: body({ mass: 7 }), Collider: BALL });
        const saved = await c.call<string>("saveScene");
        ok(typeof saved === "string", "saveScene() should return a string");
        await c.call("reset");
        eq(await c.call("listEntities"), [], "entities after reset");
        await c.call("loadScene", saved);
        const all: Entity[] = [];
        for (const id of await c.call<string[]>("listEntities")) all.push(await c.call<Entity>("getEntity", id));
        eq(all.map((e) => e.name).sort(), ["child", "faller", "parent"], "names");
        const [child, faller, loaded] = ["child", "faller", "parent"].map((n) => all.find((e) => e.name === n)!);
        eq([child.parent, child.components.MeshRenderer.color, faller.components.RigidBody.mass], [loaded.id, [0.2, 0.4, 0.6], 7], "[parent, colour, mass]");
        await c.call("play");
        await simulate(c, 1);
        near((await position(c, faller.id))[1], 4.1, 0.2, "height of the loaded body after a second");
      },
    },
    {
      id: "prefabs",
      name: "A prefab makes independent copies of a whole subtree, also from scripts",
      async run(c) {
        await c.call("reset");
        const tank = await spawn(c, "tank", { Transform: at(0, 0, 0), MeshRenderer: material([1, 0, 0]) });
        await spawn(c, "gun", { Transform: at(0, 1, 0) }, tank);
        const prefab = await c.call<string>("createPrefab", tank);
        const copy = await c.call<string>("instantiate", prefab, { position: [5, 0, 0] });
        const e = await c.call<Entity>("getEntity", copy);
        eq([e.name, e.children.length], ["tank", 1], "[name, number of children]");
        eq(await position(c, e.children[0]), [5, 1, 0], "position of the copy's gun");
        await c.call("setComponent", copy, "MeshRenderer", { color: [0, 1, 0] });
        eq((await c.call<Entity>("getEntity", tank)).components.MeshRenderer.color, [1, 0, 0], "colour of the original");
        await spawn(c, "spawner", script(`return { start() { scene.instantiate(${JSON.stringify(prefab)}, { position: [0, 0, 9] }); } };`));
        await c.call("play");
        await simulate(c, 0.1);
        eq((await c.call<string[]>("listEntities")).length, 7, "entities: three tanks with guns and the spawner");
      },
    },
    {
      id: "undo-redo",
      name: "Undo and redo step through edits, and a new edit clears the redo list",
      async run(c) {
        await c.call("reset");
        const id = await spawn(c, "box", { Transform: at(1, 0, 0) });
        await c.call("setComponent", id, "Transform", { position: [2, 0, 0] });
        await c.call("setComponent", id, "Transform", { position: [3, 0, 0] });
        await c.call("undo");
        eq((await position(c, id))[0], 2, "x after undo");
        await c.call("undo");
        eq((await position(c, id))[0], 1, "x after two undos");
        await c.call("redo");
        eq((await position(c, id))[0], 2, "x after redo");
        await c.call("destroyEntity", id);
        await c.call("undo");
        eq((await position(c, id))[0], 2, "x after undoing the deletion");
        await c.call("setComponent", id, "Transform", { position: [8, 0, 0] });
        await c.call("redo");
        eq((await position(c, id))[0], 8, "x after a redo with nothing to redo");
      },
    },
    {
      id: "raycast",
      name: "Raycasts hit the nearest collider, rotated ones included, with point, normal and distance",
      async run(c) {
        await c.call("reset");
        const ball = await spawn(c, "ball", { Transform: at(0, 0, -5), Collider: BALL });
        await spawn(c, "behind", { Transform: at(0, 0, -8), Collider: BOX });
        const turned = await spawn(c, "turned", { Transform: at(10, 0, -5, { rotation: [0, 45, 0] }), Collider: BOX });
        interface Hit { entity: string; distance: number; point: Vector; normal: Vector }
        const hit = await c.call<Hit>("raycast", { origin: [0, 0, 0], direction: [0, 0, -2], maxDistance: 100 });
        eq(hit.entity, ball, "entity");
        near(hit.distance, 4.5, 1e-3, "distance");
        near(hit.point[2], -4.5, 1e-3, "z of the point");
        near(hit.normal[2], 1, 1e-3, "z of the normal");
        const corner = await c.call<Hit>("raycast", { origin: [10.01, 0, 0], direction: [0, 0, -1], maxDistance: 100 });
        eq(corner.entity, turned, "the rotated box");
        near(corner.distance, 5 - Math.SQRT1_2 + 0.01, 0.005, "distance to its edge");
        eq(await c.call("raycast", { origin: [0, 0, 0], direction: [0, 1, 0], maxDistance: 100 }), null, "a ray into the sky");
        eq(await c.call("raycast", { origin: [0, 0, 0], direction: [0, 0, -1], maxDistance: 3 }), null, "a ray that is too short");
      },
    },
    {
      id: "render",
      name: "The camera sees a cube where it should be, in its colour, and nearer cubes hide farther ones",
      async run(c) {
        await c.call("reset");
        await spawn(c, "camera", { Transform: at(0, 0, 5), Camera: { fov: 60 } });
        await spawn(c, "sun", { Transform: at(0, 0, 0), Light: { type: "directional", color: [1, 1, 1], intensity: 2 } });
        await spawn(c, "red", { Transform: at(0, 0, 0), MeshRenderer: material([1, 0, 0]) });
        const blue = await spawn(c, "blue", { Transform: at(0, 0, -3, { scale: [3, 3, 1] }), MeshRenderer: material([0, 0, 1]) });
        const p = await picture(c);
        const [front, side] = [middle(p), middle(p, 0.09)];
        ok(front.r > 60 && front.r > front.b * 2, `the middle should be red: ${JSON.stringify(front)}`);
        ok(side.b > 30 && side.b > side.r * 2, `beside it should be blue: ${JSON.stringify(side)}`);
        await c.call("setComponent", blue, "Transform", { position: [0, 0, 2] });
        const nearer = middle(await picture(c));
        ok(nearer.b > nearer.r * 2, "the blue cube in front does not hide the red one");
      },
    },
    {
      id: "lighting",
      name: "Light comes from its direction, and roughness and metalness change the look",
      async run(c) {
        await c.call("reset");
        await spawn(c, "camera", { Transform: at(0, 0, 3), Camera: { fov: 60 } });
        await spawn(c, "sun", { Transform: at(0, 0, 0, { rotation: [0, -90, 0] }), Light: { type: "directional", color: [1, 1, 1], intensity: 2 } });
        const ball = await spawn(c, "ball", { Transform: at(0, 0, 0, { scale: [2, 2, 2] }), MeshRenderer: material([0.7, 0.7, 0.7], { mesh: "sphere" }) });
        const rough = await picture(c);
        const [left, right] = [middle(rough, -0.1).luma, middle(rough, 0.1).luma];
        ok(left > right * 1.4 && left > 40, `brightness on the lit side ${left.toFixed(0)}, on the other ${right.toFixed(0)}`);
        await c.call("setComponent", ball, "MeshRenderer", { roughness: 0.15, metallic: 1 });
        ok(changedShare(rough, await picture(c)) > 0.02, "a polished metal ball looks like a rough plastic one");
      },
    },
    {
      id: "shadows",
      name: "A cube casts a shadow on the floor",
      async run(c) {
        await c.call("reset");
        await spawn(c, "camera", { Transform: at(0, 5, 10, { rotation: [-26.565, 0, 0] }), Camera: { fov: 60 } });
        await spawn(c, "sun", { Transform: at(0, 10, 0, { rotation: [-90, 0, 0] }), Light: { type: "directional", color: [1, 1, 1], intensity: 2 } });
        await spawn(c, "floor", { Transform: at(0, 0, 0, { scale: [20, 1, 20] }), MeshRenderer: material([0.8, 0.8, 0.8], { mesh: "plane" }) });
        const open = middle(await picture(c)).luma;
        await spawn(c, "cube", { Transform: at(0, 3, 0, { scale: [2, 1, 2] }), MeshRenderer: material([0.8, 0.8, 0.8]) });
        const shaded = middle(await picture(c)).luma;
        ok(open > 40 && shaded < open * 0.75, `brightness of the floor: ${open.toFixed(0)} in the open, ${shaded.toFixed(0)} under the cube`);
      },
    },
    {
      id: "export-game",
      name: "An exported game runs on its own page, plays by itself and obeys the keyboard",
      timeoutMs: 40_000,
      async run(c) {
        await c.call("reset");
        await spawn(c, "camera", { Transform: at(0, 0, 6), Camera: { fov: 60 } });
        await spawn(c, "sun", { Transform: at(0, 0, 0), Light: { type: "directional", color: [1, 1, 1], intensity: 2 } });
        await spawn(c, "player", {
          Transform: at(0, 0, 0),
          MeshRenderer: material([1, 0, 0]),
          ...script(`return { update(dt) { if (input.isDown("ArrowRight")) entity.position = [entity.position[0] + 4 * dt, 0, 0]; } };`),
        });
        const html = await c.call<string>("exportGame");
        ok(typeof html === "string" && /<script/i.test(html), "exportGame() should return an HTML page");
        const dir = await mkdtemp(join(tmpdir(), "checks-game-"));
        const game = await c.page.context().newPage();
        try {
          await writeFile(join(dir, "game.html"), html);
          await game.goto(pathToFileURL(join(dir, "game.html")).href);
          await game.waitForTimeout(2000);
          const before = middle(await screenshotPixels(game));
          ok(before.r > 60 && before.r > before.b * 2, `the player should be in the middle: ${JSON.stringify(before)}`);
          await game.keyboard.down("ArrowRight");
          await game.waitForTimeout(1200);
          await game.keyboard.up("ArrowRight");
          const after = middle(await screenshotPixels(game));
          ok(after.r < before.r * 0.6, "the player does not move when the right arrow is held");
        } finally {
          await game.close();
          await rm(dir, { recursive: true, force: true });
        }
      },
    },
  ],
};
