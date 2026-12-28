import type { CheckContext, CheckSuite } from "../lib/types";
import { eq, ok } from "../lib/assert";

const SITES = ["alice", "bob", "carol"] as const;
type Site = (typeof SITES)[number];

const CALM = { latency: 50, jitter: 0, loss: 0, reorder: 0 };

async function session(c: CheckContext, network: object = CALM) {
  await c.call("reset");
  await c.call("setNetwork", network);
  const text = (site: Site) => c.call<string>("text", site);
  return {
    text,
    insert: (site: Site, index: number, value: string) => c.call("insert", site, index, value),
    remove: (site: Site, index: number, count: number) => c.call("delete", site, index, count),
    settle: () => c.call("settle"),
    // Delivers everything and returns the one text all three replicas must share.
    async converged(): Promise<string> {
      await c.call("settle");
      const all = [await text("alice"), await text("bob"), await text("carol")];
      ok(typeof all[0] === "string" && all[0] === all[1] && all[1] === all[2], `replicas differ: ${JSON.stringify(all)}`);
      return all[0];
    },
  };
}

function randomizer(seed: number): (n: number) => number {
  let s = seed;
  return (n) => {
    s = (s * 48271) % 2147483647;
    return s % n;
  };
}

export const suite: CheckSuite = {
  taskId: "education-crdt-collab",
  version: 1,
  usesBench: true,
  checks: [
    {
      id: "local-then-remote",
      name: "An edit is visible at once to its author and to the others only after delivery",
      async run(c) {
        const s = await session(c, { ...CALM, latency: 60_000 });
        await s.insert("alice", 0, "hello");
        eq([await s.text("alice"), await s.text("bob")], ["hello", ""], "before delivery");
        eq(await s.converged(), "hello", "after delivery");
      },
    },
    {
      id: "sequential",
      name: "Edits made one after another by different people give exactly the expected text",
      timeoutMs: 40_000,
      async run(c) {
        const s = await session(c);
        const random = randomizer(7);
        let model = "";
        for (let i = 0; i < 40; i++) {
          const site = SITES[random(3)];
          if (model.length > 3 && random(3) === 0) {
            const at = random(model.length - 2);
            await s.remove(site, at, 2);
            model = model.slice(0, at) + model.slice(at + 2);
          } else {
            const at = random(model.length + 1);
            const word = String.fromCharCode(97 + (i % 26)).repeat(1 + random(3));
            await s.insert(site, at, word);
            model = model.slice(0, at) + word + model.slice(at);
          }
          await s.settle();
        }
        eq(await s.converged(), model, "text");
      },
    },
    {
      id: "same-position",
      name: "Concurrent inserts at one position converge and do not interleave",
      async run(c) {
        const s = await session(c);
        await s.insert("alice", 0, "[]");
        await s.settle();
        await s.insert("alice", 1, "AAAA");
        await s.insert("bob", 1, "BBBB");
        await s.insert("carol", 1, "CCCC");
        const text = await s.converged();
        eq(text.length, 14, "length");
        ok(/^\[.*\]$/.test(text) && ["AAAA", "BBBB", "CCCC"].every((w) => text.includes(w)), `text: ${text}`);
      },
    },
    {
      id: "insert-in-deleted",
      name: "Text typed inside a word that someone else deletes survives",
      async run(c) {
        const s = await session(c);
        await s.insert("alice", 0, "one word two");
        await s.settle();
        await s.remove("alice", 4, 5);
        await s.insert("bob", 6, "XY");
        eq(await s.converged(), "one XYtwo", "text");
      },
    },
    {
      id: "double-delete",
      name: "Two people deleting the same characters delete them once",
      async run(c) {
        const s = await session(c);
        await s.insert("alice", 0, "abcdef");
        await s.settle();
        await s.remove("alice", 1, 3);
        await s.remove("bob", 2, 3);
        eq(await s.converged(), "af", "text");
      },
    },
    {
      id: "partition",
      name: "A cut link holds edits back on that link only, and healing delivers them",
      async run(c) {
        const s = await session(c);
        await c.call("setPartition", "alice", "bob", true);
        await s.insert("alice", 0, "from-alice");
        await s.insert("bob", 0, "from-bob");
        await s.settle();
        eq([await s.text("alice"), await s.text("bob")], ["from-alice", "from-bob"], "both sides of the cut");
        const carol = await s.text("carol");
        ok(carol.includes("from-alice") && carol.includes("from-bob"), `carol has ${carol}`);
        ok((await c.call<number>("pending")) > 0, "pending() should count the held messages");
        await c.call("setPartition", "alice", "bob", false);
        eq(await s.converged(), carol, "text after healing");
        eq(await c.call("pending"), 0, "pending() after healing");
      },
    },
    {
      id: "lossy",
      name: "With 60% loss, reordering and jitter everything still arrives",
      async run(c) {
        const s = await session(c, { latency: 100, jitter: 200, loss: 0.6, reorder: 0.5 });
        for (let i = 0; i < 12; i++) await s.insert(SITES[i % 3], 0, String.fromCharCode(97 + i));
        eq([...(await s.converged())].sort().join(""), "abcdefghijkl", "characters");
      },
    },
    {
      id: "causal-order",
      name: "A reply that overtakes the text it builds on waits for it",
      async run(c) {
        const s = await session(c);
        await c.call("setPartition", "alice", "carol", true);
        await s.insert("alice", 0, "base");
        await s.settle();
        await s.insert("bob", 4, "+more");
        await s.remove("bob", 0, 1);
        await s.settle();
        await c.call("setPartition", "alice", "carol", false);
        eq(await s.converged(), "ase+more", "text");
      },
    },
    {
      id: "fuzz",
      name: "500 random concurrent edits over a bad network leave identical replicas",
      timeoutMs: 60_000,
      async run(c) {
        const s = await session(c, { latency: 80, jitter: 120, loss: 0.3, reorder: 0.4 });
        const random = randomizer(99);
        const length = { alice: 0, bob: 0, carol: 0 };
        for (let i = 0; i < 500; i++) {
          const site = SITES[random(3)];
          if (i % 20 === 0) for (const x of SITES) length[x] = (await s.text(x)).length;
          else length[site] = (await s.text(site)).length;
          if (length[site] > 5 && random(3) === 0) await s.remove(site, random(length[site] - 1), 1);
          else await s.insert(site, random(length[site] + 1), String.fromCharCode(97 + random(26)));
          if (i % 100 === 99) await s.converged();
        }
        ok((await s.converged()).length > 20, "the final text is suspiciously short");
      },
    },
    {
      id: "naive",
      name: "The naive mode really diverges in the scenario the CRDT survives",
      async run(c) {
        const scenario = async (mode: string) => {
          const s = await session(c);
          await c.call("setMode", mode);
          await s.insert("alice", 0, "abc");
          await s.settle();
          await s.insert("alice", 0, "X");
          await s.remove("bob", 2, 1);
          await s.insert("carol", 1, "Y");
          await s.settle();
          return new Set([await s.text("alice"), await s.text("bob"), await s.text("carol")]);
        };
        const good = [...(await scenario("crdt"))];
        eq(good, ["XaYb"], "texts with the CRDT");
        ok((await scenario("naive")).size > 1, "all replicas agree in naive mode");
      },
    },
    {
      id: "log",
      name: "Every operation in the log has a unique id and names its author",
      async run(c) {
        const s = await session(c);
        await s.insert("alice", 0, "a");
        await s.insert("bob", 0, "b");
        await s.insert("carol", 0, "c");
        await s.converged();
        const log = await c.call<{ id: string; site: string }[]>("operations");
        ok(Array.isArray(log) && log.length >= 3, "the log should hold at least three operations");
        eq(new Set(log.map((o) => JSON.stringify(o.id))).size, log.length, "unique ids");
        eq([...new Set(log.map((o) => o.site))].sort(), [...SITES], "authors");
      },
    },
    {
      id: "typed-text",
      name: "Text typed into the first editor on the page reaches the other replicas",
      async run(c) {
        const s = await session(c);
        await c.page.locator('textarea, [contenteditable]:not([contenteditable="false"])').first().click();
        await c.page.keyboard.type("hey there", { delay: 30 });
        await c.page.waitForTimeout(300);
        eq(await s.converged(), "hey there", "text");
      },
    },
  ],
};
