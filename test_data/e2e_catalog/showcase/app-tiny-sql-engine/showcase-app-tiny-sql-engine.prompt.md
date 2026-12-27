Create a single self-contained file "tiny_sql_engine_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries such as sql.js, no backend): a working relational database engine written from scratch,
with a polished query console.

ENGINE
- Tokenizer and recursive-descent parser for:
  CREATE TABLE (INTEGER, REAL, TEXT, BOOLEAN; PRIMARY KEY, NOT NULL, UNIQUE), DROP TABLE, INSERT (multi-row),
  UPDATE, DELETE, SELECT with WHERE, AND/OR/NOT, comparison operators, LIKE, IN, BETWEEN, IS NULL,
  ORDER BY (multi-column, ASC/DESC), LIMIT/OFFSET, DISTINCT, column aliases, INNER and LEFT JOIN,
  GROUP BY with COUNT/SUM/AVG/MIN/MAX and HAVING, and subqueries in WHERE ...
  IN (SELECT ...).
- Correct NULL semantics (three-valued logic), constraint violations reported as errors, type checks on insert.
- CREATE INDEX on one column backed by a sorted structure or B-tree;
  the planner uses it for equality and range filters.
- EXPLAIN shows the query plan as a tree (scan vs index lookup, join order, filter, aggregate, sort).
- Transactions: BEGIN, COMMIT, ROLLBACK.

CONSOLE (the wow part)
- An editor with SQL syntax highlighting, autocomplete of keywords, table and column names, run with Ctrl+Enter,
  history with arrow keys.
- Result grid with sortable columns, row count and execution time in milliseconds.
- A schema sidebar with tables, columns, types and indexes; click a table to preview it.
- An animated EXPLAIN visualizer that plays the plan step by step,
  highlighting rows flowing through each operator.

DATA
- Preload a sample "shop" database (customers, products, orders,
  order_items) generated in code with at least 2000 orders, plus 10 example queries in a menu.
- Benchmark button: the same range query with and without an index, showing the timing difference.
- Persist the database to localStorage and export/import it as a .sql dump.

Every feature must really work on the engine; no hard-coded results.
