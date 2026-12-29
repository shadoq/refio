Create a polished, working CHIP-8 emulator and visual debugger in one self-contained file:
chip8_advanced_{{MODEL_ID}}_01.html.

Use inline HTML, CSS and JavaScript only: no libraries, CDNs, external assets, backend or network requests.
It must work offline via file://.
Every control must work and every displayed value must reflect real emulator state.

1. EMULATOR CORE

Implement 4096 writable memory bytes, the standard 80-byte font at 0x050, ROM loading at 0x200,
sixteen 8-bit registers V0-VF, 16-bit I and PC, a 16-entry return stack, DT/ST timers,
a 64x32 framebuffer and 16-key input.
Support self-modifying code.

Implement all 34 executable base CHIP-8 patterns:
00E0, 00EE, 1NNN, 2NNN, 3XNN, 4XNN, 5XY0, 6XNN, 7XNN,
8XY0, 8XY1, 8XY2, 8XY3, 8XY4, 8XY5, 8XY6, 8XY7, 8XYE,
9XY0, ANNN, BNNN, CXNN, DXYN, EX9E, EXA1, FX07, FX0A,
FX15, FX18, FX1E, FX29, FX33, FX55, FX65.

Recognize legacy SYS 0NNN, often counted as instruction 35; report it as unsupported after decoding 00E0/00EE.
Do not emulate native COSMAC 1802 routines or add partial SUPER-CHIP/XO-CHIP support.

Decode exact patterns: 5XY1 and 9XY1 are invalid.
Handle carry, no-borrow including equality, shifted-out bits, BCD and inclusive V0-VX transfers correctly.
Capture operands before writes; write arithmetic/shift results before VF.
Test X=F, Y=F and X=Y.
Capture sprite coordinates before clearing VF.
7XNN does not separately modify VF.

2. COMPATIBILITY AND TIMING

Use these explicit default compatibility settings:
- Shifts use VX; FX55/65 preserve I; BNNN uses NNN+V0.
- Logic operations do not separately reset VF.
- Drawing starts at coordinates modulo 64/32, then clips at right/bottom edges.
- FX1E wraps I to 16 bits and leaves VF unchanged.
- FX29 uses 0x050 + 5*(VX & 0x0F).
- FX0A waits for a fresh keydown, ignoring previously held keys and repeats.
- DXY0 draws nothing and sets VF=0; no vertical-blank drawing wait.

While paused, allow switching shift source VX/VY, preserving/incrementing I after transfers,
logic VF reset and sprite clipping/wrapping.
Show active settings.

Separate CPU execution, timers and rendering.
Use elapsed-time accumulators, not instructions per animation frame.
Provide a 60-6000 instructions/second slider and numeric input, default 600.
DT/ST decrement independently at 60 Hz while running, including during FX0A waits.

Pause freezes CPU and timers.
Single Step attempts one instruction without advancing timers.
Auto-pause when the document becomes hidden; discard background elapsed time.

Use Web Audio for a quiet beep while running with ST>0, with mute, volume and a visual activity indicator.
Initialize audio after a user gesture; silence it on pause/fault.

3. VISUAL DESIGN AND DISPLAY

Create a cohesive "CHIP-8 Workbench": dark graphite surfaces, restrained cyan/amber accents,
readable system fonts, monospace data, consistent spacing and subtle highlights.
Show {{MODEL_ID}} in the header.

Place ROM/status/transport controls at the top; a large display beside registers and stack; disassembly,
memory and trace below in organized panels or tabs.
Keep the keypad accessible.
Reflow for desktop and mobile, with internal table scrolling, clear labels and visible keyboard focus.

Render real framebuffer pixels on canvas with nearest-neighbor scaling and a 2:1 aspect ratio.
Implement XOR sprites and VF collision when any lit pixel becomes unlit.

Include scale/fit controls, optional pixel grid, green/amber/monochrome palettes, optional subtle scanlines,
fullscreen where supported and framebuffer PNG export.
Effects must not alter emulation state.

4. INPUT AND CONTROLS

Show the conventional keypad mapping with both virtual and physical labels:
1 2 3 C -> 1 2 3 4
4 5 6 D -> Q W E R
7 8 9 E -> A S D F
A 0 B F -> Z X C V

Use KeyboardEvent.code; handle press/release and simultaneous keys.
Add mouse/touch keypad input with pointer capture and cancellation.
Combine input sources correctly and clear held keys on blur.
Do not intercept typing in editable fields.

Implement Run, Pause, Single Step, Reset, Load ROM and Load Demo, plus file picker and drag-and-drop loading.
Show filename, size, address range and PAUSED/RUNNING/WAITING/BREAKPOINT/FAULT status.

Start with the demo loaded and paused.
Reject empty ROMs and files over 3584 bytes without replacing the current program.
Reset restores the original current ROM and complete machine state while preserving UI preferences and valid breakpoints.
Avoid duplicate execution loops.

5. CPU AND STACK DEBUGGER

Show V0-VF in hex and decimal, plus I, PC, stack depth, DT, ST, instruction count and next opcode.
Distinguish VF; highlight changes after each step.

Allow validated editing of registers and timers while paused.
Show all 16 stack entries, active slots, top marker and return addresses.
Clicking a return address navigates to it in disassembly.

6. DISASSEMBLY AND MEMORY

Provide live disassembly with address, raw bytes, mnemonic, operands and a brief explanation.
Mark PC as the NEXT instruction and separately mark the last executed instruction.
Include Follow PC, go-to-address, branch/call targets and breakpoint markers.

Share the decoder with execution.
Reflect memory edits and self-modifying code immediately.
Show the actual byte pair at PC even at odd addresses.
Mark invalid instructions; explain that linear disassembly can interpret sprite data as code
and does not recover original source.

Provide a hex dump of all 4 KB, 16 bytes per row, with ASCII, go-to-address,
jump-to-PC/I and distinct PC/I/font/ROM markers.
Highlight memory writes from the latest step, including unchanged-value writes.
Allow validated byte editing while paused.

Add an 8-pixel-wide sprite preview from I or a selected address, height 1-15,
with corresponding byte values and safe end-of-memory handling.

7. BREAKPOINTS AND TRACE

Add/remove address breakpoints from the disassembly gutter and a list.
Stop BEFORE execution.
Resuming bypasses the current breakpoint once, then honors later visits;
Single Step executes through it without removing it.

Keep the last 200 completed instructions in a ring buffer: sequence, previous PC, opcode/mnemonic,
resulting PC, register changes, memory writes and stack-depth changes.
Log FX0A once when completed, not repeatedly while waiting.
Include clear and follow-latest controls.

8. BUILT-IN DEMO

Embed an original ROM as a byte array with annotated assembly comments.
All behavior must execute through CHIP-8 instructions.

Create an interactive sprite demo with:
- Movement using CHIP-8 keys 2/4/6/8 and visible physical bindings.
- XOR erase/redraw and DT-paced movement.
- A real CALL/RET drawing subroutine.
- A key-triggered ST beep and an FX0A start interaction.
- Movement near screen edges to demonstrate clipping/wrapping.

Do not animate the demo directly in JavaScript or fabricate debugger values.

9. ROBUSTNESS AND VERIFICATION

Detect unknown opcodes, invalid fetches, out-of-bounds memory access and stack overflow/underflow.
Validate full transfer ranges before writing.
Do not silently wrap invalid addresses into RAM.
Faults pause execution, silence audio and preserve inspectable state with the faulting address, opcode and explanation.

Add "Run Self-tests" using isolated instances of the real core.
Check arithmetic/flag edge cases, shifts, skips, CALL/RET, BCD, register transfers, compatibility switches,
XOR collision, input waits, timer ticks, invalid operations and reset after self-modification.
Use deterministic random input for CXNN tests.
Show actual expected/observed results and pass/fail totals without changing the user's session.

Keep UI rendering separate from the testable core.
Throttle debugger refresh while running; update immediately after pause, step and edits.
Avoid unbounded loops and rebuilding all memory/disassembly per instruction.

Verify offline startup, demo execution, key release, pause, stepping, breakpoint resume and repeatable reset.
Do not claim browser or external ROM tests passed unless actually run.

Deliver exactly chip8_advanced_{{MODEL_ID}}_01.html, complete and functional, with no placeholders or omitted code.
If attachments are unavailable, output the entire HTML in one code block.
