Design and implement a small programming language with a playground, in a single self-contained
file (no external libraries).

Language: numbers, strings, booleans, lists and maps; variables (`let`), arithmetic and comparison
with correct precedence, `if/else`, `while`, `for x in list`, functions with closures and recursion,
`return`, and built-ins `print`, `len`, `push`, `range`, `str`, plus turtle commands `forward`,
`back`, `left`, `right`, `penup`, `pendown`, `color`. Implement a tokenizer, a recursive-descent
parser that builds an AST, and a tree-walking interpreter. Errors (syntax and runtime) must report
the line and column. Infinite loops must not hang the page: stop after a step budget with an error.

Playground UI: a code editor with line numbers and syntax highlighting, Run and Stop buttons, a
console panel for output and errors (clicking an error jumps to its line), a canvas for turtle
graphics with an animated turtle and an adjustable drawing speed, and an AST viewer tab. Provide at
least six example programs in a dropdown, among them recursive factorial and fibonacci, FizzBuzz, a
recursive fractal tree, a Koch snowflake and a colorful spiral. The fractal tree loads and runs at
start. The editor content is saved to localStorage.

Verification is part of the job. Keep the tokenizer, parser and interpreter in plain JavaScript
that does not touch the DOM, so the same code can run in Node. Before you finish, write a Node
script that runs every example program plus at least ten small test programs with known output
(precedence, closures, recursion, string and list operations, an error with its line number), and
check the output. Run it, fix the interpreter until everything passes, and report the result in
your last message.

Deliver the one file `lang_playground_{{MODEL_ID}}_01.html`.
