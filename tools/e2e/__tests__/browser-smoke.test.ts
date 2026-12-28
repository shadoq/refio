import { describe, it, before, after } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const script = fileURLToPath(new URL("../browser-smoke.mjs", import.meta.url));
const page = (body: string) => `<!doctype html><html><body>${body}</body></html>`;

// Needs an installed Chromium; without one the cases are skipped.
describe("browser-smoke", () => {
  let dir = "";
  before(() => (dir = mkdtempSync(join(tmpdir(), "refio-smoke-"))));
  after(() => rmSync(dir, { recursive: true, force: true }));

  function run(html: string, scenario: object) {
    writeFileSync(join(dir, "index.html"), page(html));
    writeFileSync(join(dir, "scenario.json"), JSON.stringify(scenario));
    return spawnSync(process.execPath, [script, join(dir, "scenario.json"), dir], { encoding: "utf8" });
  }
  const smoke = { entry: "index.html", no_js_errors: true, dom_present: ["canvas"] };

  const cases: [string, string, object, number][] = [
    ["a working page passes with the check under assert", "<canvas></canvas>", { assert: { smoke } }, 0],
    ["a working page passes with the check at the top level", "<canvas></canvas>", { smoke }, 0],
    ["a page whose script throws fails", "<canvas></canvas><script>nope()</script>", { assert: { smoke } }, 1],
    ["a page without the required element fails", "<p>hi</p>", { assert: { smoke } }, 1],
    [
      "a remote picture that is gone is not a script error",
      '<canvas></canvas><img src="http://127.0.0.1:9/gone.png">',
      { assert: { smoke } },
      0,
    ],
    [
      "a page whose own stylesheet is missing fails",
      '<canvas></canvas><link rel="stylesheet" href="style.css">',
      { assert: { smoke } },
      1,
    ],
    [
      "WebGL is available to the page",
      '<canvas></canvas><script>if (!document.querySelector("canvas").getContext("webgl2")) throw new Error("no webgl")</script>',
      { assert: { smoke } },
      0,
    ],
  ];
  for (const [name, html, scenario, expected] of cases) {
    it(name, (t) => {
      const { status, stderr } = run(html, scenario);
      if (/playwright not installed|failed to launch chromium/.test(stderr)) {
        t.skip("no Chromium");
        return;
      }
      assert.equal(status, expected, stderr);
    });
  }
});
