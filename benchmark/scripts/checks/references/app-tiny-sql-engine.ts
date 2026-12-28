// SQLite itself behind the task's interface.
import { DatabaseSync } from "node:sqlite";
import { bridged } from "./types";

let db = new DatabaseSync(":memory:");

// STRICT gives the type checks the task asks for; it has no BOOLEAN, so that is stored
// as an integer, which the checks accept.
function adapt(sql: string): string {
  return /^\s*CREATE TABLE/i.test(sql) ? `${sql.replace(/\bBOOLEAN\b/gi, "INTEGER").replace(/\s+STRICT\s*$/, "")} STRICT` : sql;
}

function query(sql: string): unknown {
  const statement = db.prepare(adapt(sql));
  const columns = statement.columns().map((c) => c.name);
  if (columns.length === 0) return { columns: [], rows: [], rowsAffected: Number(statement.run().changes) };
  statement.setReturnArrays(true);
  return { columns, rows: statement.all(), rowsAffected: 0 };
}

const quote = (v: unknown) => (v === null ? "NULL" : typeof v === "string" ? `'${v.replace(/'/g, "''")}'` : String(v));

function dump(): string {
  const tables = db.prepare("SELECT name, sql FROM sqlite_master WHERE type = 'table'").all() as { name: string; sql: string }[];
  return tables
    .flatMap((t) => [
      t.sql,
      ...db.prepare(`SELECT * FROM ${t.name}`).all().map((r) => `INSERT INTO ${t.name} VALUES (${Object.values(r).map(quote).join(", ")})`),
    ])
    .join(";\n");
}

function loadSample(): void {
  db = new DatabaseSync(":memory:");
  db.exec(`CREATE TABLE customers (id INTEGER PRIMARY KEY, name TEXT);
CREATE TABLE products (id INTEGER PRIMARY KEY, name TEXT);
CREATE TABLE orders (id INTEGER PRIMARY KEY, customer_id INTEGER);
CREATE TABLE order_items (id INTEGER PRIMARY KEY, order_id INTEGER, product_id INTEGER);
WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 2000) INSERT INTO orders SELECT i, i % 50 + 1 FROM n;
INSERT INTO customers SELECT id, 'c' || id FROM orders WHERE id <= 50;
INSERT INTO products SELECT id, 'p' || id FROM orders WHERE id <= 20;
INSERT INTO order_items SELECT id, id, id % 20 + 1 FROM orders;`);
}

export const reference = bridged(["reset", "loadSample", "query", "explain", "exportSql", "importSql"], (method, args) => {
  const text = String(args[0] ?? "");
  switch (method) {
    case "reset":
      db = new DatabaseSync(":memory:");
      return null;
    case "loadSample":
      return loadSample();
    case "query":
      return query(text);
    case "explain":
      return db.prepare(`EXPLAIN QUERY PLAN ${text}`).all().map((r) => r.detail).join("\n");
    case "exportSql":
      return dump();
    default:
      return db.exec(text);
  }
});
