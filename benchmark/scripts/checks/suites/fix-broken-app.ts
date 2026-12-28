import type { Page } from "playwright";
import type { CheckSuite } from "../lib/types";
import { eq, ok } from "../lib/assert";

// Everything goes through the controls, the way a user of the application would do it.
function tracker(page: Page) {
  const set = (id: string, value: string) => page.locator(`#${id}`).fill(value, { timeout: 3000 });
  const press = (selector: string) => page.locator(selector).click({ timeout: 3000 });
  const text = async (id: string) => (await page.locator(`#${id}`).textContent({ timeout: 3000 }))?.trim() ?? "";
  return {
    set,
    press,
    text,
    pick: (id: string, value: string) => page.locator(`#${id}`).selectOption(value, { timeout: 3000 }),
    async add(date: string, description: string, amount: string, category = "Food") {
      await set("date", date);
      await set("description", description);
      await page.locator("#category").selectOption(category, { timeout: 3000 });
      await set("amount", amount);
      await press("#submit");
    },
    async setBudget(value: string) {
      await set("budget", value);
      await page.locator("#budget").press("Enter");
      await page.locator("#budget").blur();
    },
    row: (description: string) => page.locator("#entries tr").filter({ hasText: description }),
    names: async () => (await page.locator("#entries td.description").allTextContents()).map((t) => t.trim()),
    csv: () => page.locator("#csv").inputValue({ timeout: 3000 }),
    reload: () => page.reload(),
  };
}

export const suite: CheckSuite = {
  taskId: "fix-broken-app",
  version: 1,
  usesBench: false,
  checks: [
    {
      id: "cents",
      name: "Reported: cents count in amounts and totals",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-10", "Bread", "12.50");
        await t.add("2026-03-11", "Milk", "0.29");
        eq(await t.text("total"), "12.79", "total");
      },
    },
    {
      id: "edit-saved",
      name: "Reported: an edited entry keeps its new value after a reload",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-10", "Bread", "10");
        await t.row("Bread").locator("button.edit").click({ timeout: 3000 });
        await t.set("description", "Cake");
        await t.press("#submit");
        await t.reload();
        eq(await t.names(), ["Cake"], "entries after the reload");
      },
    },
    {
      id: "delete-filtered",
      name: "Reported: with a filter on, Delete removes the entry of that row",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-10", "Bread", "10");
        await t.add("2026-03-11", "Bus", "5", "Transport");
        await t.add("2026-03-12", "Milk", "3");
        await t.pick("filter-category", "Transport");
        await t.row("Bus").locator("button.delete").click({ timeout: 3000 });
        await t.pick("filter-category", "");
        eq(await t.names(), ["Milk", "Bread"], "remaining entries");
      },
    },
    {
      id: "search-case",
      name: "Reported: the search ignores upper and lower case",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-10", "Coffee beans", "10");
        await t.add("2026-03-11", "Tea", "5");
        await t.set("search", "cOFFEE");
        eq(await t.names(), ["Coffee beans"], "entries found");
      },
    },
    {
      id: "plain-text",
      name: "Reported: a description with special characters is shown exactly as typed",
      async run({ page }) {
        const t = tracker(page);
        const typed = `a <b>bold</b> & "x" &lt; y`;
        await t.add("2026-03-10", typed, "10");
        eq(await t.names(), [typed], "descriptions");
        eq(await page.locator("#entries b").count(), 0, "elements created from the text");
      },
    },
    {
      id: "month-end",
      name: "Specification: the month filter includes the last day of the month",
      async run({ page }) {
        const t = tracker(page);
        for (const day of ["2026-02-28", "2026-03-01", "2026-03-31", "2026-04-01"]) await t.add(day, `on ${day}`, "1");
        await t.set("filter-month", "2026-03");
        eq(await t.names(), ["on 2026-03-31", "on 2026-03-01"], "entries of March");
      },
    },
    {
      id: "csv-quotes",
      name: "Specification: CSV export quotes and doubles double quotes",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-10", `24" screen, used`, "10");
        await t.add("2026-03-09", `The "big" one`, "10");
        await t.press("#export");
        eq((await t.csv()).trim().split(/\r?\n/).slice(1), [`2026-03-10,"24"" screen, used",Food,10.00`, `2026-03-09,"The ""big"" one",Food,10.00`], "lines");
      },
    },
    {
      id: "budget-near",
      name: "Specification: the budget status changes at exactly 80% and above 100%",
      async run({ page }) {
        const t = tracker(page);
        await t.set("filter-month", "2026-03");
        await t.setBudget("100");
        const seen: string[] = [];
        for (const amount of ["79", "1", "20", "1"]) {
          await t.add("2026-03-10", "Item", amount);
          seen.push(await t.text("status"));
        }
        eq(seen, ["ok", "near", "near", "over"], "status at 79, 80, 100 and 101 percent");
      },
    },
    {
      id: "still-adds",
      name: "Still works: entries are listed newest first and survive a reload",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-10", "First", "1");
        await t.add("2026-03-12", "Second", "2");
        await t.add("2026-03-10", "Third", "3");
        await t.reload();
        eq(await t.names(), ["Second", "First", "Third"], "entries");
        eq(await t.text("total"), "6.00", "total");
      },
    },
    {
      id: "still-validates",
      name: "Still works: incomplete entries are refused with a message",
      async run({ page }) {
        const t = tracker(page);
        for (const [date, description, amount] of [["", "Bread", "1"], ["2026-03-10", "  ", "1"], ["2026-03-10", "Bread", "0"], ["2026-03-10", "Bread", "-5"], ["2026-03-10", "Bread", "1.234"]]) {
          await t.add(date, description, amount);
          eq((await t.names()).length, 0, `entries after ${JSON.stringify([date, description, amount])}`);
          ok((await t.text("message")).length > 0, "there is no message");
        }
      },
    },
    {
      id: "still-filters",
      name: "Still works: filters combine, and the total and the summary follow them",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-10", "bread", "10");
        await t.add("2026-03-11", "rent", "500", "Home");
        await t.add("2026-04-11", "bread", "20");
        await t.set("filter-month", "2026-03");
        eq((await page.locator("#summary li").allTextContents()).map((x) => x.replace(/\s+/g, "")), ["Home500.00", "Food10.00"], "summary");
        await t.set("search", "bread");
        eq([await t.names(), await t.text("total")], [["bread"], "10.00"], "[entries, total]");
      },
    },
    {
      id: "still-undoes",
      name: "Still works: Undo brings a deleted entry back",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-10", "Bread", "10");
        await t.row("Bread").locator("button.delete").click({ timeout: 3000 });
        eq(await t.names(), [], "entries after the deletion");
        await t.press("#undo");
        await t.reload();
        eq(await t.names(), ["Bread"], "entries after undo and a reload");
      },
    },
    {
      id: "still-cancels",
      name: "Still works: Cancel leaves the edited entry alone",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-10", "Bread", "10");
        await t.row("Bread").locator("button.edit").click({ timeout: 3000 });
        eq(await page.locator("#description").inputValue(), "Bread", "description in the form");
        await t.set("description", "Cake");
        await t.press("#cancel");
        await t.add("2026-03-11", "Milk", "1");
        eq(await t.names(), ["Milk", "Bread"], "entries");
      },
    },
    {
      id: "still-imports",
      name: "Still works: CSV import adds entries, quoted fields included",
      async run({ page }) {
        const t = tracker(page);
        await t.add("2026-03-12", "Milk", "3");
        await t.set("csv", `date,description,category,amount\n2026-03-10,"big ""red"" box, used",Home,20.00`);
        await t.press("#import");
        eq([await t.names(), await t.text("total")], [["Milk", `big "red" box, used`], "23.00"], "[entries, total]");
      },
    },
    {
      id: "still-budgets",
      name: "Still works: the budget is saved and ignores the other filters",
      async run({ page }) {
        const t = tracker(page);
        await t.setBudget("50");
        await t.add("2026-03-10", "Rent", "60", "Home");
        eq(await t.text("status"), "", "status without a month");
        await t.reload();
        await t.set("filter-month", "2026-03");
        await t.pick("filter-category", "Food");
        eq(await t.text("status"), "over", "status");
      },
    },
  ],
};
