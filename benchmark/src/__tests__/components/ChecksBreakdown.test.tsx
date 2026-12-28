import { describe, it, expect } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import { ChecksBreakdown } from "@/components/results/ChecksBreakdown";
import { summarizeChecks } from "@/lib/checks/summary";

const checks = summarizeChecks(
  1,
  [
    { id: "a", name: "Joins return the right rows", ok: true },
    { id: "b", name: "NULL is not equal to NULL", ok: false, note: "expected [], got [[1]]" },
  ],
  "2026-12-28T12:00:00.000Z",
);

describe("ChecksBreakdown", () => {
  it("shows how many checks passed, and on request which failed and why", () => {
    const { container } = render(<ChecksBreakdown checks={checks} />);
    expect(container.textContent).toContain("1/2");
    fireEvent.click(container.querySelector(".ant-collapse-header")!);
    expect(screen.getByText("expected [], got [[1]]")).toBeTruthy();
    const text = container.textContent!;
    expect(text.indexOf("NULL is not equal")).toBeLessThan(text.indexOf("Joins return"));
  });

  it("shows nothing for a result of a task without checks", () => {
    expect(render(<ChecksBreakdown checks={undefined} />).container.textContent).toBe("");
  });
});
