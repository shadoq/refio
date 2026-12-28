// A reference is a page known to be right. Running a suite on it proves that the checks
// accept a correct solution, which nothing else does before real money is spent.
import type { BrowserContext } from "playwright";

export interface Reference {
  html: string;
  prepare?: (context: BrowserContext) => Promise<unknown>;
  dispose?: () => Promise<void>;
  // For a repair task: the page as the model receives it and the checks it must fail.
  broken?: { html: string; fails: string[] };
}

// A page whose window.bench forwards every call to a function in this process, so that a
// suite can be checked against the real tool the task imitates.
export function bridged(methods: string[], handle: (method: string, args: unknown[]) => unknown, body = ""): Reference {
  return {
    html: `<!doctype html><title>reference</title><script>
window.bench = Object.fromEntries(${JSON.stringify(methods)}.map((m) => [m, async (...a) => {
  const out = await window.__bridge(m, a);
  if (out.error !== undefined) throw new Error(out.error);
  return out.value;
}]));
</script>${body}`,
    prepare: (context) =>
      context.exposeFunction("__bridge", async (method: string, args: unknown[]) => {
        try {
          return { value: await handle(method, args) };
        } catch (e) {
          return { error: String((e as Error)?.message ?? e) };
        }
      }),
  };
}

// The least a command line on a page can be: keys typed anywhere, Enter runs the line.
export const COMMAND_LINE = `<pre id="screen"></pre><script>
let line = "";
addEventListener("keydown", async (e) => {
  if (e.key.length === 1) line += e.key;
  if (e.key !== "Enter") return;
  const command = line;
  line = "";
  const out = await bench.run(command);
  document.getElementById("screen").textContent += "$ " + command + "\\n" + (out.output ?? out.stdout) + "\\n";
});
</script>`;
