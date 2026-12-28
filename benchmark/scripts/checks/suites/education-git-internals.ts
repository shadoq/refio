// Object ids are computed here from git's own object format, and the behaviour was
// confirmed against the real git command line.
import { createHash } from "node:crypto";
import type { CheckContext, CheckSuite } from "../lib/types";
import { eq, ok } from "../lib/assert";

interface Outcome {
  output: string;
  exitCode: number;
}

const sha1 = (type: string, body: Buffer) =>
  createHash("sha1").update(`${type} ${body.length}\0`).update(body).digest("hex");
const blobId = (text: string) => sha1("blob", Buffer.from(text, "utf8"));
const treeId = (entries: [mode: string, name: string, id: string][]) =>
  sha1("tree", Buffer.concat(entries.map(([mode, name, id]) => Buffer.concat([Buffer.from(`${mode} ${name}\0`), Buffer.from(id, "hex")]))));

function repo(c: CheckContext) {
  const run = async (command: string): Promise<string> => {
    const out = await c.call<Outcome>("run", command);
    if (out?.exitCode !== 0) throw new Error(`"${command}" ended with ${out?.exitCode}: ${String(out?.output).slice(0, 120)}`);
    return String(out.output);
  };
  return {
    run,
    refuses: async (command: string): Promise<string> => {
      const out = await c.call<Outcome>("run", command);
      ok(typeof out?.exitCode === "number" && out.exitCode !== 0, `"${command}" should have ended with an error`);
      return String(out.output);
    },
    write: (path: string, text: string) => c.call("writeFile", path, text),
    read: (path: string) => c.call<string | null>("readFile", path),
    id: async (name: string): Promise<string> => {
      const id = await c.call<string | null>("resolve", name);
      ok(typeof id === "string" && /^[0-9a-f]{40}$/.test(id), `resolve("${name}") returned ${id}`);
      return id;
    },
    async commit(path: string, text: string, message: string) {
      await c.call("writeFile", path, text);
      await run(`git add ${path}`);
      await run(`git commit -m "${message}"`);
      return this.id("HEAD");
    },
    async parents(name: string) {
      return [...(await run(`git cat-file -p ${await this.id(name)}`)).matchAll(/^parent ([0-9a-f]{40})$/gm)].map((m) => m[1]);
    },
  };
}

async function fresh(c: CheckContext) {
  await c.call("reset");
  const r = repo(c);
  await r.run("git init");
  return r;
}

// main and feature, one commit each on top of a shared base, in different files.
async function forked(c: CheckContext) {
  const r = await fresh(c);
  const base = await r.commit("a.txt", "base\n", "base");
  await r.run("git switch -c feature");
  const feature = await r.commit("f.txt", "feature\n", "add f");
  await r.run("git switch main");
  const main = await r.commit("m.txt", "main\n", "add m");
  return { r, base, feature, main };
}

export const suite: CheckSuite = {
  taskId: "education-git-internals",
  version: 1,
  usesBench: true,
  checks: [
    {
      id: "blob-tree-ids",
      name: "Blob and tree ids equal those of real git, including a nested directory and UTF-8",
      async run(c) {
        const r = await fresh(c);
        await r.write("hello.txt", "hello\n");
        await r.write("src/main.txt", "zażółć\n");
        await r.run("git add .");
        await r.run('git commit -m "first"');
        eq(await r.id("HEAD:hello.txt"), "ce013625030ba8dba906f756967f9e9ca394464a", "blob id of hello");
        const src = treeId([["100644", "main.txt", blobId("zażółć\n")]]);
        eq(await r.id("HEAD^{tree}"), treeId([["100644", "hello.txt", blobId("hello\n")], ["40000", "src", src]]), "tree id");
      },
    },
    {
      id: "commit-id",
      name: "A commit id is the SHA-1 of the commit body that cat-file -p prints",
      async run(c) {
        const r = await fresh(c);
        const id = await r.commit("a.txt", "one\n", "first commit");
        const body = await r.run(`git cat-file -p ${id}`);
        ok(/^tree [0-9a-f]{40}$/m.test(body) && /^author .+ <.*> \d+ [+-]\d{4}$/m.test(body) && body.includes("first commit"), `not a commit body: ${body.slice(0, 100)}`);
        const trimmed = body.replace(/\n+$/, "");
        ok([trimmed, `${trimmed}\n`].some((b) => sha1("commit", Buffer.from(b)) === id), "the id does not match the printed body");
      },
    },
    {
      id: "status",
      name: "status tells untracked, staged, modified and clean apart",
      async run(c) {
        const r = await fresh(c);
        await r.write("a.txt", "one\n");
        ok(/untracked/i.test(await r.run("git status")), "a new file should be untracked");
        await r.run("git add a.txt");
        ok(/new file:\s+a\.txt/i.test(await r.run("git status")), "a staged new file should be listed");
        await r.run('git commit -m "one"');
        ok(/clean/i.test(await r.run("git status")), "should be clean after the commit");
        await r.write("a.txt", "two\n");
        ok(/modified:\s+a\.txt/i.test(await r.run("git status")), "a changed file should be modified");
        await r.refuses('git commit -m "nothing staged"');
      },
    },
    {
      id: "index-snapshot",
      name: "A commit takes the staged content, not later edits",
      async run(c) {
        const r = await fresh(c);
        await r.write("a.txt", "staged\n");
        await r.run("git add a.txt");
        await r.write("a.txt", "edited later\n");
        await r.run('git commit -m "one"');
        eq(await r.id("HEAD:a.txt"), blobId("staged\n"), "committed blob");
        eq(await r.read("a.txt"), "edited later\n", "working file");
      },
    },
    {
      id: "switch-files",
      name: "Switching branches replaces the working files",
      async run(c) {
        const { r } = await forked(c);
        eq([await r.read("m.txt"), await r.read("f.txt")], ["main\n", null], "files on main");
        await r.run("git checkout feature");
        eq([await r.read("m.txt"), await r.read("f.txt")], [null, "feature\n"], "files on feature");
      },
    },
    {
      id: "fast-forward",
      name: "A fast-forward merge only moves the branch",
      async run(c) {
        const r = await fresh(c);
        await r.commit("a.txt", "one\n", "one");
        await r.run("git switch -c feature");
        const tip = await r.commit("a.txt", "two\n", "two");
        await r.run("git switch main");
        ok(/fast-forward/i.test(await r.run("git merge feature")), "the output should say fast-forward");
        eq(await r.id("main"), tip, "main");
        eq(await r.read("a.txt"), "two\n", "file");
      },
    },
    {
      id: "three-way",
      name: "A three-way merge creates a commit with both parents and both changes",
      async run(c) {
        const { r, feature, main } = await forked(c);
        await r.run("git merge feature");
        eq(await r.parents("HEAD"), [main, feature], "parents");
        eq([await r.read("a.txt"), await r.read("m.txt"), await r.read("f.txt")], ["base\n", "main\n", "feature\n"], "files");
      },
    },
    {
      id: "merge-same-file",
      name: "Changes to distant lines of one file merge without a conflict",
      async run(c) {
        const r = await fresh(c);
        const lines = (first: string, last: string) => `${first}\n2\n3\n4\n5\n6\n7\n${last}\n`;
        await r.commit("a.txt", lines("1", "8"), "base");
        await r.run("git switch -c feature");
        await r.commit("a.txt", lines("1", "eight"), "last line");
        await r.run("git switch main");
        await r.commit("a.txt", lines("one", "8"), "first line");
        await r.run("git merge feature");
        eq(await r.read("a.txt"), lines("one", "eight"), "merged file");
      },
    },
    {
      id: "conflict",
      name: "A conflict leaves markers, blocks the commit and can be resolved",
      async run(c) {
        const r = await fresh(c);
        await r.commit("a.txt", "base\n", "base");
        await r.run("git switch -c feature");
        await r.commit("a.txt", "theirs\n", "theirs");
        await r.run("git switch main");
        await r.commit("a.txt", "ours\n", "ours");
        ok(/conflict/i.test(await r.refuses("git merge feature")), "the output should mention a conflict");
        const text = String(await r.read("a.txt"));
        ok(/^<{7}[^\n]*\nours\n={7}\ntheirs\n>{7}/m.test(text), `markers: ${JSON.stringify(text)}`);
        await r.refuses('git commit -m "too early"');
        await r.write("a.txt", "both\n");
        await r.run("git add a.txt");
        await r.run('git commit -m "merged"');
        eq((await r.parents("HEAD")).length, 2, "number of parents");
      },
    },
    {
      id: "rebase",
      name: "Rebase replays commits with new ids on top of the target",
      async run(c) {
        const { r, feature, main } = await forked(c);
        await r.run("git switch feature");
        await r.run("git rebase main");
        eq(await r.parents("feature"), [main], "parent after the rebase");
        ok((await r.id("feature")) !== feature, "the commit id should change");
        ok((await r.run("git log --oneline")).includes("add f"), "the message should survive");
        eq([await r.read("m.txt"), await r.read("f.txt")], ["main\n", "feature\n"], "files");
      },
    },
    {
      id: "cherry-pick",
      name: "Cherry-pick copies one commit and leaves the others",
      async run(c) {
        const { r, feature, main } = await forked(c);
        await r.run("git switch feature");
        await r.commit("g.txt", "later\n", "add g");
        await r.run("git switch main");
        await r.run(`git cherry-pick ${feature}`);
        eq(await r.parents("HEAD"), [main], "parent");
        eq([await r.read("f.txt"), await r.read("g.txt")], ["feature\n", null], "files");
      },
    },
    {
      id: "reset-modes",
      name: "reset --soft, --mixed and --hard touch HEAD, the index and the files respectively",
      async run(c) {
        const r = await fresh(c);
        const one = await r.commit("a.txt", "one\n", "one");
        const two = await r.commit("a.txt", "two\n", "two");
        await r.run("git reset --soft HEAD~1");
        eq(await r.id("HEAD"), one, "HEAD after --soft");
        ok(/to be committed/i.test(await r.run("git status")), "--soft should keep the change staged");
        await r.run(`git reset --hard ${two}`);
        await r.run("git reset --mixed HEAD~1");
        ok(/not staged/i.test(await r.run("git status")), "--mixed should unstage the change");
        eq(await r.read("a.txt"), "two\n", "file after --mixed");
        await r.run("git reset --hard HEAD");
        eq(await r.read("a.txt"), "one\n", "file after --hard");
      },
    },
    {
      id: "reflog",
      name: "A commit lost by reset --hard is found through the reflog",
      async run(c) {
        const r = await fresh(c);
        await r.commit("a.txt", "one\n", "one");
        const lost = await r.commit("a.txt", "two\n", "two");
        await r.run("git reset --hard HEAD~1");
        ok((await r.run("git reflog")).includes(lost.slice(0, 7)), "the reflog should list the lost commit");
        await r.run("git reset --hard HEAD@{1}");
        eq(await r.id("HEAD"), lost, "HEAD");
      },
    },
    {
      id: "revert",
      name: "revert adds a commit that undoes an earlier one",
      async run(c) {
        const r = await fresh(c);
        await r.commit("a.txt", "one\n", "one");
        const bad = await r.commit("b.txt", "bad\n", "bad");
        const last = await r.commit("c.txt", "good\n", "good");
        await r.run(`git revert ${bad}`);
        eq(await r.parents("HEAD"), [last], "parent");
        eq([await r.read("b.txt"), await r.read("c.txt")], [null, "good\n"], "files");
      },
    },
    {
      id: "tag-detached",
      name: "A tag stays put, and checking it out detaches HEAD",
      async run(c) {
        const r = await fresh(c);
        const one = await r.commit("a.txt", "one\n", "one");
        await r.run("git tag v1");
        await r.commit("a.txt", "two\n", "two");
        eq(await r.id("v1"), one, "tag");
        await r.run("git checkout v1");
        ok(/detached/i.test(await r.run("git status")), "status should say that HEAD is detached");
        eq(await r.read("a.txt"), "one\n", "file");
      },
    },
    {
      id: "stash",
      name: "stash push cleans the working directory and pop brings the change back",
      async run(c) {
        const r = await fresh(c);
        await r.commit("a.txt", "one\n", "one");
        await r.write("a.txt", "work in progress\n");
        await r.run("git stash push");
        eq(await r.read("a.txt"), "one\n", "after push");
        await r.run("git stash pop");
        eq(await r.read("a.txt"), "work in progress\n", "after pop");
      },
    },
    {
      id: "diff",
      name: "diff prints exactly the removed and added lines",
      async run(c) {
        const r = await fresh(c);
        await r.commit("a.txt", "one\ntwo\nthree\nfour\n", "base");
        await r.write("a.txt", "one\n2\nthree\nfour\nfive\n");
        const lines = (await r.run("git diff")).split("\n").filter((l) => /^[+-](?![+-]{2})/.test(l));
        eq(lines, ["-two", "+2", "+five"], "changed lines");
      },
    },
    {
      id: "rm-errors",
      name: "rm deletes and stages; unknown commands, branches and paths are errors",
      async run(c) {
        const r = await fresh(c);
        await r.commit("a.txt", "one\n", "one");
        await r.commit("b.txt", "two\n", "two");
        await r.run("git rm b.txt");
        await r.run('git commit -m "drop b"');
        eq(await r.read("b.txt"), null, "b.txt");
        eq(await c.call("resolve", "HEAD:b.txt"), null, "b.txt in the commit");
        await r.refuses("git frobnicate");
        await r.refuses("git switch nowhere");
        await r.refuses("git add missing.txt");
      },
    },
    {
      id: "export",
      name: "An exported repository comes back with the same ids after a reset",
      async run(c) {
        const { r, feature, main } = await forked(c);
        const state = await c.call<string>("exportState");
        await c.call("reset");
        await c.call("importState", state);
        eq([await r.id("main"), await r.id("feature")], [main, feature], "branches");
        eq(await r.read("m.txt"), "main\n", "file");
      },
    },
    {
      id: "typed-command",
      name: "A command typed into the page's terminal works on the same repository",
      async run(c) {
        const r = await fresh(c);
        await r.write("a.txt", "one\n");
        await c.page.keyboard.type("git add a.txt");
        await c.page.keyboard.press("Enter");
        await c.page.waitForTimeout(1500);
        ok(/new file:\s+a\.txt/i.test(await r.run("git status")), "the typed git add had no effect");
      },
    },
  ],
};
