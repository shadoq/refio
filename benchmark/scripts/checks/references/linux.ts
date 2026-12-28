// One long-lived bash for the references that need real Linux tools: directly on Linux,
// through WSL on Windows. Starting a process per command costs most of a second there.
import { spawn, type ChildProcessWithoutNullStreams } from "node:child_process";
import { createInterface } from "node:readline";

export interface Outcome {
  stdout: string;
  stderr: string;
  exitCode: number;
}

const SERVER = `
dir=$(mktemp -d /tmp/checks-reference-XXXXXX) || exit 1
echo "$dir"
while read -r script; do
  printf %s "$script" | base64 -d > "$dir/script"
  bash "$dir/script" > "$dir/out" 2> "$dir/err" < /dev/null
  code=$?
  echo "o$(base64 -w0 "$dir/out") e$(base64 -w0 "$dir/err") $code"
done
chmod -R u+rwx "$dir"; rm -rf "$dir"
`;

export class Linux {
  private child: ChildProcessWithoutNullStreams | null = null;
  private lines: AsyncIterator<string> | null = null;
  private queue: Promise<unknown> = Promise.resolve();
  // Private directory on the Linux side, removed by dispose().
  root = "";

  async start(): Promise<void> {
    if (this.child) return;
    const [command, ...args] = process.platform === "win32" ? ["wsl.exe", "-e", "bash", "-c", 'eval "$(echo $0 | base64 -d)"'] : ["bash", "-c", 'eval "$(echo $0 | base64 -d)"'];
    this.child = spawn(command, [...args, Buffer.from(SERVER).toString("base64")]);
    this.lines = createInterface({ input: this.child.stdout })[Symbol.asyncIterator]();
    this.root = (await this.lines.next()).value ?? "";
    if (!this.root.startsWith("/tmp/checks-reference-")) throw new Error("this self-test needs bash (on Windows: WSL)");
  }

  // Scripts run one at a time, in the order they were asked for.
  exec(script: string): Promise<Outcome> {
    const next = this.queue.then(async () => {
      this.child!.stdin.write(`${Buffer.from(script).toString("base64")}\n`);
      const [out, err, code] = String((await this.lines!.next()).value).split(" ");
      const text = (s: string) => Buffer.from(s.slice(1), "base64").toString("utf8");
      return { stdout: text(out), stderr: text(err), exitCode: Number(code) };
    });
    this.queue = next.catch(() => undefined);
    return next;
  }

  async dispose(): Promise<void> {
    const child = this.child;
    if (!child) return;
    this.child = null;
    await new Promise<void>((resolve) => {
      child.on("exit", () => resolve());
      child.stdin.end();
    });
  }
}

export const quote = (text: string) => `'${text.replace(/'/g, "'\\''")}'`;
