Create one self-contained file "cpu6502_lab_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend): a complete MOS 6502 development lab in the browser.

CPU
- Emulate all 151 documented 6502 opcodes with every addressing mode,
  correct flag behavior (including decimal mode for ADC/SBC), the stack,
  IRQ/NMI/RESET vectors and the page-boundary extra cycle.
  Count cycles per instruction.
- 64 KB memory with a memory-mapped device page: a 32x32 pixel display at $0200-$05FF with a 16-color palette,
  a random-number byte at $FE and the last key pressed at $FF (the classic "easy6502" layout).

ASSEMBLER
- A two-pass assembler with labels, local labels, constants (NAME = value), .byte/.word/.org directives,
  expressions (+ - * / < >), hex/binary/decimal literals and comments.
- Clear error messages with line numbers, shown inline in the editor gutter.

EDITOR AND DEBUGGER
- A code editor with syntax highlighting, line numbers and breakpoints set by clicking the gutter.
- Run, pause, step into, step over, run to cursor and reset.
  Speed slider from 1 instruction per second to full speed (at least 1 MHz equivalent).
- Live panels: registers and flags (editable), a disassembly view following PC,
  a hex memory viewer with jump-to-address and highlighting of bytes changed by the last instruction,
  the stack, and a cycle counter.
- An execution trace log (last 1000 instructions) that can be exported as text.

BUNDLED PROGRAMS (the wow part)
- Include at least 4 example programs that run correctly on your emulator: a snake game controlled by WASD,
  a scrolling color plasma, a starfield, and a prime-number sieve that prints results into memory.
- A built-in self-test that runs a set of short opcode tests (flags, decimal mode, wraparound,
  stack) and shows pass/fail per test.

Style: dark retro terminal look with a CRT glow on the display panel.
Every control must work; no stubs.
