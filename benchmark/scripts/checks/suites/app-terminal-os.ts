// Expected output is what bash and GNU coreutils print in the C locale.
import type { CheckContext, CheckSuite } from "../lib/types";
import { eq, ok } from "../lib/assert";

interface Outcome {
  stdout: string;
  stderr: string;
  exitCode: number;
}

async function shell(c: CheckContext) {
  await c.call("reset");
  const run = (line: string) => c.call<Outcome>("run", line);
  return {
    run,
    // Output of a line that must succeed, without the final newline.
    out: async (line: string): Promise<string> => {
      const r = await run(line);
      if (r?.exitCode !== 0) throw new Error(`"${line}" ended with ${r?.exitCode}: ${String(r?.stderr).slice(0, 100)}`);
      return String(r.stdout).replace(/\n$/, "");
    },
  };
}

async function expectAll(c: CheckContext, cases: [line: string, expected: string][], setup: string[] = []): Promise<void> {
  const s = await shell(c);
  for (const line of setup) await s.out(line);
  for (const [line, expected] of cases) eq(await s.out(line), expected, line);
}

const FRUIT = "printf 'pear 3\\nApple 10\\nfig 2\\npear 3\\nplum 25\\n' > fruit.txt";

export const suite: CheckSuite = {
  taskId: "app-terminal-os",
  version: 1,
  usesBench: true,
  checks: [
    {
      id: "quoting",
      name: "Single quotes, double quotes and backslashes are parsed like in a real shell",
      run: (c) =>
        expectAll(c, [
          [`echo "a   b"   'c  d'  e\\ f`, "a   b c  d e f"],
          [`X=5; echo "$X" '$X' \\$X "\\$X"`, "5 $X $X $X"],
          [`echo "it's" 'say "hi"' a"b"c`, `it's say "hi" abc`],
        ]),
    },
    {
      id: "variables",
      name: "Variables survive between lines, unset ones are empty and ${} separates names",
      run: (c) =>
        expectAll(c, [
          ["NAME=refio; echo $NAME", "refio"],
          ["echo [$NAME] [$NOPE] ${NAME}_x", "[refio] [] refio_x"],
          ['V="two words"; for_test=$V; echo "$for_test"', "two words"],
        ]),
    },
    {
      id: "substitution",
      name: "Command substitution works, also nested and inside double quotes",
      run: (c) =>
        expectAll(c, [
          ["echo $(echo inner)", "inner"],
          ['echo "[$(echo $(echo deep))]"', "[deep]"],
          ["N=$(printf 'a\\nb\\nc\\n' | wc -l); echo $N", "3"],
        ]),
    },
    {
      id: "exit-codes",
      name: "&&, ||, ; and $? follow exit codes",
      async run(c) {
        const s = await shell(c);
        eq(await s.out("mkdir d && echo made || echo failed"), "made", "&& after success");
        eq((await s.run("mkdir d 2>/dev/null && echo made || echo failed")).stdout, "failed\n", "|| after failure");
        eq((await s.run("cat missing 2>/dev/null; echo $?")).stdout, "1\n", "$?");
        eq((await s.run("nosuchcommand")).exitCode, 127, "exit code of an unknown command");
        eq((await s.run("nosuchcommand || echo $?")).stdout, "127\n", "$? of an unknown command");
      },
    },
    {
      id: "pipes",
      name: "Pipes connect several commands",
      run: (c) =>
        expectAll(c, [
          ["cat fruit.txt | sort | uniq | wc -l", "4"],
          ["cat fruit.txt | grep pear | head -n 1 | cut -d ' ' -f 2", "3"],
        ], [FRUIT]),
    },
    {
      id: "redirects",
      name: "Redirections >, >>, < and 2> read and write files",
      async run(c) {
        const s = await shell(c);
        await s.out("echo one > f; echo two >> f; echo three >> f");
        eq(await s.out("cat f"), "one\ntwo\nthree", "> and >>");
        eq(await s.out("wc -l < f"), "3", "<");
        const r = await s.run("cat missing 2> err");
        eq([r.stdout, r.stderr], ["", ""], "output with 2>");
        ok(/missing/.test(await s.out("cat err")), "err should hold the message");
        await s.out("echo new > f");
        eq(await s.out("cat f"), "new", "> truncates");
      },
    },
    {
      id: "stderr",
      name: "Errors go to stderr and do not enter the pipe",
      async run(c) {
        const s = await shell(c);
        const r = await s.run("cat missing");
        eq([r.stdout, r.exitCode], ["", 1], "stdout and exit code");
        ok(/missing/.test(r.stderr), "stderr should name the file");
        eq((await s.run("cat missing 2>/dev/null | wc -l")).stdout.trim(), "0", "lines in the pipe");
      },
    },
    {
      id: "globbing",
      name: "*, ? and [abc] expand sorted, skip dotfiles, and stay literal when quoted or unmatched",
      run: (c) =>
        expectAll(c, [
          ["echo *.txt", "a1.txt a2.txt b1.txt"],
          ["echo a?.txt [bc]*", "a1.txt a2.txt b1.txt c.log"],
          ["echo '*.txt' \"*.txt\"", "*.txt *.txt"],
          ["echo *.zip", "*.zip"],
          ["echo *", "a1.txt a2.txt b1.txt c.log"],
        ], ["touch b1.txt a2.txt a1.txt c.log .hidden"]),
    },
    {
      id: "directories",
      name: "mkdir -p, cd, .., pwd and rmdir work together",
      async run(c) {
        const s = await shell(c);
        await s.out("mkdir -p x/y/z");
        ok((await s.out("cd x/y/z && pwd")).endsWith("/x/y/z"), "pwd in x/y/z");
        ok((await s.out("cd ../.. && pwd")).endsWith("/x"), "pwd after ../..");
        ok((await s.run("rmdir y")).exitCode !== 0, "rmdir must refuse a directory that is not empty");
        await s.out("rmdir y/z && rmdir y");
        eq(await s.out("ls"), "", "ls");
        eq(await s.out("cd; ls"), "x", "ls at home");
        ok((await s.run("cd nowhere")).exitCode !== 0, "cd to a missing directory must fail");
      },
    },
    {
      id: "copy-move-remove",
      name: "cp -r copies deeply, mv renames, rm -r removes and plain rm refuses a directory",
      async run(c) {
        const s = await shell(c);
        await s.out("mkdir -p src/sub; echo hi > src/sub/f; cp -r src dst; echo changed > src/sub/f");
        eq(await s.out("cat dst/sub/f"), "hi", "the copy is independent");
        await s.out("mv dst/sub/f moved; mv moved src");
        eq(await s.out("cat src/moved; ls dst/sub"), "hi", "after mv");
        ok((await s.run("rm src")).exitCode !== 0, "rm without -r must refuse a directory");
        ok((await s.run("cp src other")).exitCode !== 0, "cp without -r must refuse a directory");
        await s.out("rm -r src dst");
        eq(await s.out("ls"), "", "ls");
      },
    },
    {
      id: "symlinks",
      name: "Symbolic links are followed, shown by ls -l and can dangle",
      async run(c) {
        const s = await shell(c);
        await s.out("echo data > real; ln -s real link");
        eq(await s.out("cat link"), "data", "cat through the link");
        ok(/^l.*link -> real$/m.test(await s.out("ls -l link")), "ls -l should show link -> real");
        await s.out("echo more >> link");
        eq(await s.out("cat real"), "data\nmore", "writing through the link");
        await s.out("rm real");
        ok((await s.run("cat link")).exitCode !== 0, "a dangling link must fail");
      },
    },
    {
      id: "permissions",
      name: "chmod accepts octal and symbolic modes and ls -l shows them; an unreadable file cannot be read",
      async run(c) {
        const s = await shell(c);
        await s.out("echo x > f; chmod 640 f");
        ok((await s.out("ls -l f")).startsWith("-rw-r-----"), "mode 640");
        await s.out("chmod u+x,g-r f");
        ok((await s.out("ls -l f")).startsWith("-rwx------"), "after u+x,g-r");
        await s.out("chmod 000 f");
        const r = await s.run("cat f");
        ok(r.exitCode !== 0 && /denied/i.test(r.stderr), "cat of an unreadable file must be denied");
      },
    },
    {
      id: "ls-hidden",
      name: "ls sorts names and hides dotfiles unless -a is given",
      run: (c) =>
        expectAll(c, [["ls", "a\nb\nc"], ["ls -a", ".\n..\n.h\na\nb\nc"]], ["touch c a .h b"]),
    },
    {
      id: "text-tools",
      name: "head, tail, wc, sort and uniq with their flags",
      run: (c) =>
        expectAll(c, [
          ["head -n 2 fruit.txt", "pear 3\nApple 10"],
          ["tail -n 1 fruit.txt", "plum 25"],
          ["sort fruit.txt", "Apple 10\nfig 2\npear 3\npear 3\nplum 25"],
          ["cut -d ' ' -f 2 fruit.txt | sort -n -r", "25\n10\n3\n3\n2"],
          ["sort fruit.txt | uniq -c | sort -n -r | head -n 1 | tr -s ' ' | cut -d ' ' -f 2-", "2 pear 3"],
        ], [FRUIT]),
    },
    {
      id: "grep",
      name: "grep with -i, -n, -r, anchors and character classes, and exit code 1 without a match",
      async run(c) {
        await expectAll(c, [
          ["grep -i APPLE fruit.txt", "Apple 10"],
          ["grep -n '^p' fruit.txt", "1:pear 3\n4:pear 3\n5:plum 25"],
          ["grep '[0-9][0-9]$' fruit.txt", "Apple 10\nplum 25"],
          ["mkdir -p d/e; echo 'fig here' > d/e/f; grep -r fig d", "d/e/f:fig here"],
        ], [FRUIT]);
        eq((await c.call<Outcome>("run", "grep kiwi fruit.txt")).exitCode, 1, "exit code without a match");
      },
    },
    {
      id: "sed-tr",
      name: "sed s/// with the g flag, groups and another delimiter, and tr with ranges",
      run: (c) =>
        expectAll(c, [
          ["echo aaa | sed 's/a/b/'", "baa"],
          ["echo aaa | sed 's/a/b/g'", "bbb"],
          ["echo john smith | sed 's/\\([a-z]*\\) \\([a-z]*\\)/\\2 \\1/'", "smith john"],
          ["echo /usr/bin | sed 's|/usr|/opt|'", "/opt/bin"],
          ["echo Hello | tr 'a-z' 'A-Z'", "HELLO"],
          ["echo a-b-c | tr -d '-'", "abc"],
        ]),
    },
    {
      id: "find",
      name: "find filters by -name and -type through the whole tree",
      run: (c) =>
        expectAll(c, [
          ["find t -name '*.md' | sort", "t/a.md\nt/s/b.md"],
          ["find t -type d | sort", "t\nt/s"],
          ["find t -type f -name 'b*'", "t/s/b.md"],
        ], ["mkdir -p t/s; touch t/a.md t/s/b.md t/s/c.txt"]),
    },
    {
      id: "environment",
      name: "export, env and alias",
      async run(c) {
        const s = await shell(c);
        await s.out("PLAIN=1; export SHOWN=2");
        const environment = (await s.out("env")).split("\n").filter((l) => /^(PLAIN|SHOWN)=/.test(l));
        eq(environment, ["SHOWN=2"], "only exported variables");
        await s.out("alias greet='echo hello'");
        eq(await s.out("greet you"), "hello you", "alias");
        ok((await s.out("echo $HOME")).startsWith("/"), "$HOME");
      },
    },
    {
      id: "reset",
      name: "reset brings back an untouched home directory",
      async run(c) {
        const s = await shell(c);
        const before = await s.out("ls -a");
        await s.out("mkdir junk; cd junk; X=1");
        await c.call("reset");
        eq(await s.out("ls -a"), before, "home directory");
        eq(await s.out("echo [$X]"), "[]", "variables");
      },
    },
    {
      id: "typed-command",
      name: "A command typed on the page's keyboard runs in the same shell and shows its output",
      async run(c) {
        const s = await shell(c);
        await c.page.keyboard.type('echo ke"ys"_ok > typed.txt; cat typed.txt');
        await c.page.keyboard.press("Enter");
        await c.page.waitForTimeout(1500);
        eq(await s.out("cat typed.txt"), "keys_ok", "file written by the typed command");
      },
    },
  ],
};
