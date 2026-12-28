// The vocabulary a suite of behaviour checks is written in.
import type { Page } from "playwright";
import type { Pixels } from "./pixels";

// What a check gets to work with: a freshly loaded page of the artifact, already past
// the point where its test interface appeared.
export interface CheckContext {
  page: Page;
  // Calls window.bench[method](...args) in the page and returns what it resolves to.
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  call<T = any>(method: string, ...args: unknown[]): Promise<T>;
  // Same, but the call must throw: returns the error message, and fails the check when
  // the call succeeds.
  fails(method: string, ...args: unknown[]): Promise<string>;
  // Pixels of the visible page.
  shot(): Promise<Pixels>;
}

export interface Check {
  id: string;
  // What is being verified, as a statement that is true when the check passes.
  name: string;
  // Throws, with a reason a person can read, when the check fails.
  run(ctx: CheckContext): Promise<void>;
  timeoutMs?: number;
}

export interface CheckSuite {
  taskId: string;
  // Raise it whenever a change alters what the suite measures.
  version: number;
  // False for a task whose page is driven through its controls instead of window.bench.
  usesBench: boolean;
  // True for pages built around WebGL shaders, see browser.ts.
  gpu?: boolean;
  checks: Check[];
}
