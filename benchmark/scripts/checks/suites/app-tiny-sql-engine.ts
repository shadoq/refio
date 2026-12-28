// Expected rows follow standard SQL and were confirmed against SQLite.
import type { CheckContext, CheckSuite } from "../lib/types";
import { eq, ok } from "../lib/assert";

type Rows = { columns: string[]; rows: unknown[][]; rowsAffected?: number };

const SCHEMA = [
  "CREATE TABLE dept (id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE)",
  "CREATE TABLE emp (id INTEGER PRIMARY KEY, name TEXT NOT NULL, dept_id INTEGER, salary REAL, boss INTEGER)",
  "INSERT INTO dept VALUES (1, 'Sales'), (2, 'IT'), (3, 'Empty')",
  "INSERT INTO emp VALUES (1, 'Ann', 1, 100, NULL), (2, 'Bob', 1, 200, 1), (3, 'Cid', 2, 300, 1), (4, 'Dee', 2, 300, 3), (5, 'Eve', NULL, NULL, 1)",
];

async function seeded({ call }: CheckContext): Promise<(sql: string) => Promise<unknown[][]>> {
  await call("reset");
  for (const sql of SCHEMA) await call("query", sql);
  return async (sql) => (await call<Rows>("query", sql)).rows;
}

const isTrue = (v: unknown) => v === true || v === 1;

export const suite: CheckSuite = {
  taskId: "app-tiny-sql-engine",
  version: 1,
  usesBench: true,
  checks: [
    {
      id: "select-where",
      name: "SELECT with WHERE, column aliases and ORDER BY returns the right columns and rows",
      async run(c) {
        await seeded(c);
        const r = await c.call<Rows>("query", "SELECT name AS who, salary FROM emp WHERE salary >= 200 AND NOT name = 'Dee' ORDER BY who DESC");
        eq(r.columns, ["who", "salary"], "columns");
        eq(r.rows, [["Cid", 300], ["Bob", 200]], "rows");
      },
    },
    {
      id: "precedence",
      name: "AND binds tighter than OR and parentheses override it",
      async run(c) {
        const q = await seeded(c);
        eq(await q("SELECT id FROM emp WHERE id = 1 OR id = 2 AND salary > 500 ORDER BY id"), [[1]], "without parentheses");
        eq(await q("SELECT id FROM emp WHERE (id = 1 OR id = 2) AND salary > 150 ORDER BY id"), [[2]], "with parentheses");
      },
    },
    {
      id: "like-in-between",
      name: "LIKE, IN and BETWEEN filter correctly, including the _ wildcard",
      async run(c) {
        const q = await seeded(c);
        eq(await q("SELECT name FROM emp WHERE name LIKE '_e%' ORDER BY name"), [["Dee"]], "LIKE");
        eq(await q("SELECT id FROM emp WHERE id IN (2, 4, 9) ORDER BY id"), [[2], [4]], "IN");
        eq(await q("SELECT id FROM emp WHERE salary BETWEEN 100 AND 200 ORDER BY id"), [[1], [2]], "BETWEEN");
      },
    },
    {
      id: "null-logic",
      name: "NULL follows three-valued logic in comparisons and in NOT IN",
      async run(c) {
        const q = await seeded(c);
        eq(await q("SELECT id FROM emp WHERE salary IS NULL"), [[5]], "IS NULL");
        eq(await q("SELECT id FROM emp WHERE NOT salary > 150 ORDER BY id"), [[1]], "NOT over NULL");
        eq(await q("SELECT id FROM dept WHERE id NOT IN (SELECT dept_id FROM emp)"), [], "NOT IN with a NULL in the list");
        eq(await q("SELECT id FROM emp WHERE dept_id = NULL"), [], "= NULL");
      },
    },
    {
      id: "order-multi",
      name: "ORDER BY several columns with mixed directions, LIMIT and OFFSET",
      async run(c) {
        const q = await seeded(c);
        eq(await q("SELECT id FROM emp WHERE salary IS NOT NULL ORDER BY salary DESC, name ASC LIMIT 2 OFFSET 1"), [[4], [2]], "rows");
      },
    },
    {
      id: "inner-join",
      name: "INNER JOIN with table aliases, including a table joined with itself",
      async run(c) {
        const q = await seeded(c);
        eq(
          await q("SELECT e.name, d.name FROM emp e INNER JOIN dept d ON e.dept_id = d.id WHERE d.name = 'IT' ORDER BY e.id"),
          [["Cid", "IT"], ["Dee", "IT"]],
          "join",
        );
        eq(
          await q("SELECT e.name, b.name FROM emp e INNER JOIN emp b ON e.boss = b.id ORDER BY e.id"),
          [["Bob", "Ann"], ["Cid", "Ann"], ["Dee", "Cid"], ["Eve", "Ann"]],
          "self join",
        );
      },
    },
    {
      id: "left-join",
      name: "LEFT JOIN keeps unmatched rows with NULLs",
      async run(c) {
        const q = await seeded(c);
        eq(await q("SELECT d.name, e.id FROM dept d LEFT JOIN emp e ON e.dept_id = d.id WHERE e.id IS NULL"), [["Empty", null]], "rows");
      },
    },
    {
      id: "group-having",
      name: "GROUP BY with aggregates and HAVING",
      async run(c) {
        const q = await seeded(c);
        eq(
          await q("SELECT dept_id, COUNT(*), SUM(salary), AVG(salary), MIN(name), MAX(name) FROM emp WHERE dept_id IS NOT NULL GROUP BY dept_id ORDER BY dept_id"),
          [[1, 2, 300, 150, "Ann", "Bob"], [2, 2, 600, 300, "Cid", "Dee"]],
          "groups",
        );
        eq(await q("SELECT dept_id FROM emp GROUP BY dept_id HAVING SUM(salary) > 400"), [[2]], "HAVING");
      },
    },
    {
      id: "aggregate-null",
      name: "Aggregates skip NULLs and behave on an empty input",
      async run(c) {
        const q = await seeded(c);
        eq(await q("SELECT COUNT(*), COUNT(salary), AVG(salary) FROM emp"), [[5, 4, 225]], "with a NULL");
        eq(await q("SELECT COUNT(*), SUM(salary) FROM emp WHERE id > 99"), [[0, null]], "empty input");
      },
    },
    {
      id: "distinct-subquery",
      name: "DISTINCT and IN (SELECT ...) with its own filter",
      async run(c) {
        const q = await seeded(c);
        eq(await q("SELECT DISTINCT salary FROM emp WHERE salary IS NOT NULL ORDER BY salary"), [[100], [200], [300]], "DISTINCT");
        eq(await q("SELECT name FROM dept WHERE id IN (SELECT dept_id FROM emp WHERE salary > 250)"), [["IT"]], "subquery");
      },
    },
    {
      id: "update-delete",
      name: "UPDATE uses the old values, UPDATE and DELETE report the rows they touched",
      async run(c) {
        const q = await seeded(c);
        const u = await c.call<Rows>("query", "UPDATE emp SET salary = salary + 10, boss = id WHERE dept_id = 1");
        eq(u.rowsAffected, 2, "rows updated");
        eq(await q("SELECT salary, boss FROM emp WHERE dept_id = 1 ORDER BY id"), [[110, 1], [210, 2]], "values");
        eq((await c.call<Rows>("query", "DELETE FROM emp WHERE id > 3")).rowsAffected, 2, "rows deleted");
        eq(await q("SELECT COUNT(*) FROM emp"), [[3]], "rows left");
      },
    },
    {
      id: "constraints",
      name: "PRIMARY KEY, UNIQUE and NOT NULL are enforced",
      async run(c) {
        const q = await seeded(c);
        await c.fails("query", "INSERT INTO dept VALUES (1, 'Other')");
        await c.fails("query", "INSERT INTO dept VALUES (9, 'IT')");
        await c.fails("query", "INSERT INTO dept (id) VALUES (9)");
        eq(await q("SELECT COUNT(*) FROM dept"), [[3]], "rows after the rejected inserts");
      },
    },
    {
      id: "statement-atomic",
      name: "A multi-row INSERT that fails on its last row inserts nothing",
      async run(c) {
        const q = await seeded(c);
        await c.fails("query", "INSERT INTO dept VALUES (7, 'A'), (8, 'B'), (1, 'C')");
        eq(await q("SELECT COUNT(*) FROM dept"), [[3]], "rows");
      },
    },
    {
      id: "type-check",
      name: "A text value is rejected in an INTEGER column and BOOLEAN works",
      async run(c) {
        const q = await seeded(c);
        await c.fails("query", "INSERT INTO dept VALUES ('abc', 'X')");
        await c.call("query", "CREATE TABLE flags (id INTEGER, active BOOLEAN)");
        await c.call("query", "INSERT INTO flags VALUES (1, TRUE), (2, FALSE)");
        const rows = await q("SELECT active FROM flags WHERE active = TRUE");
        ok(rows.length === 1 && isTrue(rows[0][0]), "expected exactly one row with a true value");
      },
    },
    {
      id: "rollback",
      name: "ROLLBACK undoes inserts, updates and deletes; COMMIT keeps them",
      async run(c) {
        const q = await seeded(c);
        const before = await q("SELECT * FROM emp ORDER BY id");
        await c.call("query", "BEGIN");
        await c.call("query", "DELETE FROM emp WHERE id = 1");
        await c.call("query", "UPDATE emp SET salary = 1");
        await c.call("query", "INSERT INTO emp VALUES (6, 'Fay', 1, 5, NULL)");
        eq(await q("SELECT COUNT(*) FROM emp WHERE salary = 1"), [[4]], "inside the transaction");
        await c.call("query", "ROLLBACK");
        eq(await q("SELECT * FROM emp ORDER BY id"), before, "after ROLLBACK");
        await c.call("query", "BEGIN");
        await c.call("query", "DELETE FROM emp WHERE id = 1");
        await c.call("query", "COMMIT");
        eq(await q("SELECT COUNT(*) FROM emp"), [[4]], "after COMMIT");
      },
    },
    {
      id: "index-plan",
      name: "The plan switches from a scan to the index, with the same rows, also after changes",
      async run(c) {
        const q = await seeded(c);
        const sql = "SELECT id FROM emp WHERE salary > 150";
        const ids = async () => (await q(sql)).map((r) => Number(r[0])).sort((a, b) => a - b);
        const before = await c.call<string>("explain", sql);
        ok(/scan/i.test(before) && !/index/i.test(before), `plan without an index: ${before}`);
        await c.call("query", "CREATE INDEX emp_salary ON emp (salary)");
        const after = await c.call<string>("explain", sql);
        ok(/index/i.test(after), `plan with an index: ${after}`);
        eq(await ids(), [2, 3, 4], "rows through the index");
        await c.call("query", "UPDATE emp SET salary = 50 WHERE id = 3");
        await c.call("query", "INSERT INTO emp VALUES (6, 'Fay', 1, 900, NULL)");
        eq(await ids(), [2, 4, 6], "rows through the index after an update and an insert");
      },
    },
    {
      id: "literals-errors",
      name: "Quotes inside strings survive; bad syntax, unknown tables and columns are errors",
      async run(c) {
        const q = await seeded(c);
        await c.call("query", "INSERT INTO dept VALUES (4, 'O''Hara; -- x')");
        eq(await q("SELECT name FROM dept WHERE id = 4"), [["O'Hara; -- x"]], "string");
        await c.fails("query", "SELEC 1");
        await c.fails("query", "SELECT nope FROM emp");
        await c.fails("query", "SELECT * FROM nope");
      },
    },
    {
      id: "dump",
      name: "The .sql dump recreates the database in an empty engine",
      async run(c) {
        const q = await seeded(c);
        await c.call("query", "INSERT INTO dept VALUES (4, 'It''s')");
        const rows = await q("SELECT * FROM emp ORDER BY id");
        const dump = await c.call<string>("exportSql");
        await c.call("reset");
        await c.fails("query", "SELECT * FROM emp");
        await c.call("importSql", dump);
        eq(await q("SELECT * FROM emp ORDER BY id"), rows, "emp");
        eq(await q("SELECT name FROM dept WHERE id = 4"), [["It's"]], "dept");
        await c.fails("query", "INSERT INTO dept VALUES (4, 'dup')");
      },
    },
    {
      id: "sample",
      name: "The sample shop has at least 2000 consistent orders and answers a four-table join quickly",
      async run(c) {
        await c.call("loadSample");
        const q = async (sql: string) => (await c.call<Rows>("query", sql)).rows;
        const [[orders]] = await q("SELECT COUNT(*) FROM orders");
        ok(typeof orders === "number" && orders >= 2000, `orders: ${orders}`);
        for (const table of ["customers", "products", "order_items"]) {
          const [[n]] = await q(`SELECT COUNT(*) FROM ${table}`);
          ok(typeof n === "number" && n > 0, `${table} is empty`);
        }
        const started = Date.now();
        const joined = await q(
          "SELECT COUNT(*) FROM order_items i INNER JOIN orders o ON i.order_id = o.id INNER JOIN customers c ON o.customer_id = c.id INNER JOIN products p ON i.product_id = p.id",
        );
        const [[items]] = await q("SELECT COUNT(*) FROM order_items");
        eq(joined, [[items]], "every order item joins");
        ok(Date.now() - started < 5000, `the join took ${Date.now() - started} ms`);
      },
    },
  ],
};
