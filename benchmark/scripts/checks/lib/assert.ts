// Assertions for behaviour checks. The message ends up in the stored result and in the
// judge's instructions, so it always says what was expected and what came back.

export function show(value: unknown): string {
  const text = typeof value === "string" ? JSON.stringify(value) : (JSON.stringify(value) ?? String(value));
  return text.length > 120 ? `${text.slice(0, 117)}...` : text;
}

export function ok(condition: unknown, message: string): asserts condition {
  if (!condition) throw new Error(message);
}

export function eq(actual: unknown, expected: unknown, label: string): void {
  if (JSON.stringify(actual) !== JSON.stringify(expected)) {
    throw new Error(`${label}: expected ${show(expected)}, got ${show(actual)}`);
  }
}

export function near(actual: unknown, expected: number, tolerance: number, label: string): void {
  if (typeof actual !== "number" || !(Math.abs(actual - expected) <= tolerance)) {
    throw new Error(`${label}: expected ${expected} (+-${tolerance}), got ${show(actual)}`);
  }
}
