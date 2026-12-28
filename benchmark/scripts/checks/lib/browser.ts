// Starting the headless browser. By default it draws WebGL in software, which is the same
// on every machine but far too slow for a page built around a heavy shader: such a page
// would fail for being measured here, not for being wrong. Those pages ask for the
// graphics card; a machine without one falls back to software by itself.
import { chromium } from "playwright";
import type { Browser } from "playwright";

const GPU_ARGS = ["--enable-gpu", "--ignore-gpu-blocklist", ...(process.platform === "win32" ? ["--use-angle=d3d11"] : [])];

export function launchBrowser(gpu: boolean | undefined): Promise<Browser> {
  return chromium.launch(gpu ? { args: GPU_ARGS } : {});
}
