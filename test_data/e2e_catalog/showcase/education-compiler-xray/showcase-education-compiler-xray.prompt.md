Create a single self-contained file "compiler_xray_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend) that compiles a small language and lets the user see every stage.

LANGUAGE "Lumen"
- Numbers, strings, booleans, let/const, if/else, while, for-in-range, functions with closures and recursion,
  arrays with indexing, return, print,
  and the operators + - * / % == != < <= > >= && || ! with correct precedence and short-circuit evaluation.

PIPELINE (each stage shown in its own tab, all updated live as the user types, debounced)
1. Tokens: a colored token stream with positions.
2. AST: an interactive collapsible tree drawn as a graph; hovering a node highlights its source range.
3. Scope analysis: variables resolved to local slots or upvalues;
   errors for undefined names and assignment to const, reported with line and column.
4. Bytecode: a disassembly listing per function (constants, opcodes, jump targets).
5. VM: a stack-based virtual machine that runs the bytecode, with closures via upvalues.

DEBUGGER (the wow part)
- Step through bytecode one instruction at a time while the source line,
  the AST node and the bytecode line are highlighted together; the value stack,
  call frames and globals are animated as they change.
- A constant-folding optimizer toggle that shows the before/after bytecode and the instruction count saved.
- A timeline chart of stack depth during execution.

EXAMPLES
- Fibonacci (recursive), a closure counter, bubble sort on an array,
  FizzBuzz and a Mandelbrot set printed in ASCII.
  Runtime errors (division by zero, index out of range) show a stack trace with source lines.

Every stage must be real and computed from the source; no hard-coded outputs.
