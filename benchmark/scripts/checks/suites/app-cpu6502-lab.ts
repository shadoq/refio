import type { CheckContext, CheckSuite } from "../lib/types";
import { OPCODES } from "../lib/opcodes6502";
import { changedShare } from "../lib/pixels";
import { eq, ok } from "../lib/assert";

interface Registers {
  a: number;
  x: number;
  y: number;
  sp: number;
  pc: number;
  p: number;
  cycles: number;
}

// Bits of the status register.
const C = 1, Z = 2, I = 4, D = 8, B = 16, V = 64, N = 128;
const ORIGIN = 0x0600;

// Puts machine code at $0600 and returns the usual handles on the processor.
async function machine(c: CheckContext, code: number[], registers: Partial<Registers> = {}) {
  await c.call("reset");
  await c.call("load", ORIGIN, code);
  await c.call("setRegisters", { a: 0, x: 0, y: 0, sp: 0xff, p: 0x20, pc: ORIGIN, ...registers });
  const regs = () => c.call<Registers>("getRegisters");
  return {
    regs,
    async step(n = 1): Promise<Registers> {
      await c.call("step", n);
      return regs();
    },
    read: async (address: number, length = 1) => Array.from(await c.call<number[]>("read", address, length)),
    load: (address: number, bytes: number[]) => c.call("load", address, bytes),
  };
}

const flags = (r: Registers, mask: number) => r.p & mask;

export const suite: CheckSuite = {
  taskId: "app-cpu6502-lab",
  version: 1,
  usesBench: true,
  checks: [
    {
      id: "all-opcodes",
      name: "Every documented opcode that does not jump has the right length and base cycle count",
      timeoutMs: 40_000,
      async run(c) {
        // The operands stay inside one page, so no instruction takes its extra cycle.
        const plain = OPCODES.filter((o) => !["rel", "ind"].includes(o.mode) && !["JMP", "JSR", "BRK", "RTI", "RTS"].includes(o.name));
        const wrong: string[] = [];
        for (const o of plain) {
          const m = await machine(c, [o.code, 0x10, 0x03]);
          const before = await m.regs();
          const after = await m.step();
          if (after.pc !== ORIGIN + o.length || after.cycles - before.cycles !== o.cycles) {
            wrong.push(`${o.name} ${o.mode} moved ${after.pc - ORIGIN} bytes in ${after.cycles - before.cycles} cycles`);
          }
        }
        ok(wrong.length === 0, `${wrong.length} of ${plain.length} wrong: ${wrong.slice(0, 4).join("; ")}`);
      },
    },
    {
      id: "adc-sbc-flags",
      name: "ADC and SBC set carry, zero, overflow and negative",
      async run(c) {
        const cases: [code: number, a: number, operand: number, carry: number, result: number, expected: number][] = [
          [0x69, 0x50, 0x50, 0, 0xa0, V | N],
          [0x69, 0xff, 0x01, 0, 0x00, C | Z],
          [0x69, 0xd0, 0x90, 1, 0x61, C | V],
          [0xe9, 0x50, 0xf0, 1, 0x60, 0],
          [0xe9, 0x50, 0xb0, 1, 0xa0, V | N],
          [0xe9, 0x05, 0x05, 0, 0xff, N],
          [0xe9, 0x05, 0x05, 1, 0x00, C | Z],
        ];
        for (const [code, a, operand, carry, result, expected] of cases) {
          const r = await (await machine(c, [code, operand], { a, p: 0x20 | carry })).step();
          eq([r.a, flags(r, C | Z | V | N)], [result, expected], `${code === 0x69 ? "ADC" : "SBC"} ${a},${operand},C=${carry} -> [A, flags]`);
        }
      },
    },
    {
      id: "decimal",
      name: "Decimal mode adds and subtracts BCD numbers",
      async run(c) {
        const cases: [code: number, a: number, operand: number, carry: number, result: number, carryOut: number][] = [
          [0x69, 0x09, 0x01, 0, 0x10, 0],
          [0x69, 0x58, 0x46, 1, 0x05, 1],
          [0x69, 0x99, 0x01, 0, 0x00, 1],
          [0xe9, 0x46, 0x12, 1, 0x34, 1],
          [0xe9, 0x32, 0x02, 0, 0x29, 1],
          [0xe9, 0x12, 0x21, 1, 0x91, 0],
        ];
        for (const [code, a, operand, carry, result, carryOut] of cases) {
          const r = await (await machine(c, [code, operand], { a, p: 0x20 | D | carry })).step();
          eq([r.a, flags(r, C)], [result, carryOut], `${code === 0x69 ? "ADC" : "SBC"} $${a.toString(16)},$${operand.toString(16)} -> [A, C]`);
        }
      },
    },
    {
      id: "shifts-compare-bit",
      name: "Rotates go through carry, comparisons and BIT set the documented flags",
      async run(c) {
        let r = await (await machine(c, [0x6a], { a: 0x01, p: 0x20 | C })).step();
        eq([r.a, flags(r, C | N | Z)], [0x80, C | N], "ROR A of 1 with carry");
        r = await (await machine(c, [0x2a], { a: 0x80 })).step();
        eq([r.a, flags(r, C | N | Z)], [0, C | Z], "ROL A of $80");
        r = await (await machine(c, [0xc9, 0x40], { a: 0x30 })).step();
        eq([r.a, flags(r, C | N | Z)], [0x30, N], "CMP of a smaller value");
        const m = await machine(c, [0x24, 0x10], { a: 0x01 });
        await m.load(0x10, [0xc0]);
        r = await m.step();
        eq(flags(r, N | V | Z), N | V | Z, "BIT");
      },
    },
    {
      id: "zero-page-wrap",
      name: "Zero-page indexing and indirect pointers wrap inside page zero",
      async run(c) {
        let m = await machine(c, [0xb5, 0xf0], { x: 0x20 });
        await m.load(0x10, [0x42]);
        await m.load(0x110, [0x99]);
        eq((await m.step()).a, 0x42, "LDA $F0,X with X=$20");
        m = await machine(c, [0xa1, 0xfe], { x: 0x01 });
        await m.load(0xff, [0x34]);
        await m.load(0x00, [0x12]);
        await m.load(0x100, [0x77]);
        await m.load(0x1234, [0x5a]);
        eq((await m.step()).a, 0x5a, "LDA ($FE,X) with X=1");
        m = await machine(c, [0xb1, 0xff], { y: 0x10 });
        await m.load(0xff, [0x00]);
        await m.load(0x00, [0x30]);
        await m.load(0x3010, [0x6b]);
        eq((await m.step()).a, 0x6b, "LDA ($FF),Y");
      },
    },
    {
      id: "page-cross",
      name: "Reads take one more cycle across a page, writes do not, branches take one or two more",
      async run(c) {
        const cost = async (code: number[], registers: Partial<Registers>, at = ORIGIN) => {
          const m = await machine(c, [], registers);
          await m.load(at, code);
          await c.call("setRegisters", { pc: at });
          const before = (await m.regs()).cycles;
          return (await m.step()).cycles - before;
        };
        eq(await cost([0xbd, 0xff, 0x12], { x: 1 }), 5, "LDA $12FF,X across a page");
        eq(await cost([0x9d, 0xff, 0x12], { x: 1 }), 5, "STA $12FF,X");
        eq(await cost([0xb1, 0x10], { y: 1 }), 5, "LDA ($10),Y inside a page");
        eq(await cost([0xf0, 0x10], {}), 2, "branch not taken");
        eq(await cost([0xd0, 0x10], {}), 3, "branch taken");
        eq(await cost([0xd0, 0x10], {}, 0x06f0), 4, "branch taken across a page");
      },
    },
    {
      id: "branch-back",
      name: "Branches go backwards with a signed offset",
      async run(c) {
        // LDX #5; loop: DEX; INY; CPX #0; BNE loop; NOP
        const m = await machine(c, [0xa2, 0x05, 0xca, 0xc8, 0xe0, 0x00, 0xd0, 0xfa, 0xea]);
        const r = await m.step(1 + 5 * 4);
        eq([r.x, r.y, r.pc], [0, 5, ORIGIN + 8], "[X, Y, PC]");
      },
    },
    {
      id: "stack-jsr",
      name: "JSR pushes the return address minus one, RTS returns, the stack wraps inside page one",
      async run(c) {
        const m = await machine(c, [0x20, 0x00, 0x07, 0xea]);
        await m.load(0x0700, [0x60]);
        let r = await m.step();
        eq([r.pc, r.sp], [0x0700, 0xfd], "[PC, SP] after JSR");
        eq(await m.read(0x01fe, 2), [0x02, 0x06], "return address on the stack");
        r = await m.step();
        eq([r.pc, r.sp], [ORIGIN + 3, 0xff], "[PC, SP] after RTS");
        const w = await machine(c, [0x48, 0x68], { a: 0x77, sp: 0x00 });
        eq((await w.step()).sp, 0xff, "SP after a push at 0");
        eq(await w.read(0x0100), [0x77], "pushed byte");
        await c.call("setRegisters", { a: 0 });
        eq((await w.step()).a, 0x77, "pulled byte");
      },
    },
    {
      id: "jmp-indirect-bug",
      name: "JMP ($xxFF) reads its high byte from the same page, as the real chip does",
      async run(c) {
        const m = await machine(c, [0x6c, 0xff, 0x30]);
        await m.load(0x30ff, [0x80, 0x50]);
        await m.load(0x3000, [0x40]);
        eq((await m.step()).pc, 0x4080, "PC");
      },
    },
    {
      id: "brk-rti",
      name: "BRK pushes PC+2 and the flags with B set, RTI restores both",
      async run(c) {
        const m = await machine(c, [0x00, 0xff, 0xea], { p: 0x20 | C });
        await m.load(0xfffe, [0x00, 0x07]);
        await m.load(0x0700, [0x40]);
        let r = await m.step();
        eq([r.pc, r.sp, flags(r, I)], [0x0700, 0xfc, I], "[PC, SP, I] after BRK");
        const [status, low, high] = await m.read(0x01fd, 3);
        eq([status & (B | C), low, high], [B | C, 0x02, 0x06], "[pushed flags, PC low, PC high]");
        r = await m.step();
        eq([r.pc, flags(r, C | I)], [ORIGIN + 2, C], "[PC, flags] after RTI");
      },
    },
    {
      id: "interrupts",
      name: "IRQ respects the I flag, NMI does not, and both push the flags with B clear",
      async run(c) {
        const m = await machine(c, [0xea, 0xea], { p: 0x20 | I });
        await m.load(0xfffa, [0x00, 0x08]);
        await m.load(0xfffe, [0x00, 0x07]);
        await c.call("interrupt", "irq");
        eq((await m.regs()).pc, ORIGIN, "PC after a masked IRQ");
        await c.call("interrupt", "nmi");
        eq((await m.regs()).pc, 0x0800, "PC after an NMI");
        await c.call("setRegisters", { p: 0x20, pc: ORIGIN, sp: 0xff });
        await c.call("interrupt", "irq");
        eq((await m.regs()).pc, 0x0700, "PC after an IRQ");
        eq((await m.read(0x01fd))[0] & B, 0, "B in the pushed flags");
      },
    },
    {
      id: "assembler",
      name: "The assembler resolves constants, forward labels, expressions, data and addressing modes",
      async run({ call }) {
        const source = `
; a comment
COUNT = 5
  .org $0600
start:  LDX #COUNT      ; another comment
loop:   DEX
        BNE loop
        LDA #<data
        LDA #>data
        STA $10
        STA $1234,X
        LDA ($20),Y
        LDA ($20,X)
        ASL A
        JMP (vec)
        BEQ end
data:   .byte 1, $FF, %101, COUNT+1
vec:    .word start+2
end:    RTS`;
        const out = await call<{ origin: number; bytes: number[] }>("assemble", source);
        eq(out.origin, 0x0600, "origin");
        eq(
          Array.from(out.bytes),
          [
            0xa2, 5, 0xca, 0xd0, 0xfd, 0xa9, 0x18, 0xa9, 0x06, 0x85, 0x10, 0x9d, 0x34, 0x12, 0xb1, 0x20, 0xa1, 0x20, 0x0a, 0x6c, 0x1c,
            0x06, 0xf0, 0x06, 1, 0xff, 5, 6, 0x02, 0x06, 0x60,
          ],
          "bytes",
        );
      },
    },
    {
      id: "assembler-errors",
      name: "Assembler errors name the line: unknown instruction, undefined label, branch out of range",
      async run({ call, fails }) {
        eq(Array.from((await call<{ bytes: number[] }>("assemble", ".org $0600\nNOP")).bytes), [0xea], "a valid program");
        ok(/\b3\b/.test(await fails("assemble", ".org $0600\nNOP\nFOO #1")), "the unknown instruction is in line 3");
        ok(/\b2\b/.test(await fails("assemble", ".org $0600\nJMP nowhere")), "the undefined label is in line 2");
        ok(/\b2\b/.test(await fails("assemble", `.org $0600\nBNE far\n${"NOP\n".repeat(200)}far: RTS`)), "the impossible branch is in line 2");
      },
    },
    {
      id: "program",
      name: "An assembled prime sieve computes the primes below 256",
      async run(c) {
        const { origin, bytes } = await c.call<{ origin: number; bytes: number[] }>(
          "assemble",
          `
SIEVE = $0400
  .org $0600
        LDX #0
        LDA #1
fill:   STA SIEVE,X
        INX
        BNE fill
        LDA #0
        STA SIEVE
        STA SIEVE+1
        LDX #2
outer:  LDA SIEVE,X
        BEQ next
        STX $10
        TXA
        CLC
        ADC $10
        BCS next
inner:  TAY
        LDA #0
        STA SIEVE,Y
        TYA
        CLC
        ADC $10
        BCC inner
next:   INX
        CPX #16
        BNE outer
        BRK`,
        );
        const m = await machine(c, []);
        await m.load(origin, Array.from(bytes));
        await c.call("run", 100_000);
        eq((await m.read((await m.regs()).pc))[0], 0, "the byte at PC (run must stop on BRK)");
        const primes = (await m.read(0x0400, 256)).flatMap((v, i) => (v ? [i] : []));
        eq([primes.length, primes[0], primes[53]], [54, 2, 251], "[count, first, last]");
      },
    },
    {
      id: "speed",
      name: "The emulator reaches at least 1 MHz",
      timeoutMs: 40_000,
      async run(c) {
        // INX; BNE back; INY; JMP start - about 2.5 cycles an instruction, forever.
        const m = await machine(c, [0xe8, 0xd0, 0xfd, 0xc8, 0x4c, 0x00, 0x06]);
        const before = (await m.regs()).cycles;
        const started = Date.now();
        await c.call("run", 2_000_000);
        const seconds = (Date.now() - started) / 1000;
        const cycles = (await m.regs()).cycles - before;
        ok(cycles > 4_000_000, `only ${cycles} cycles were executed`);
        ok(cycles / seconds >= 1_000_000, `${Math.round(cycles / seconds)} cycles per second`);
      },
    },
    {
      id: "display",
      name: "Writing to $0200-$05FF changes the picture on the page",
      async run(c) {
        const m = await machine(c, [0xea]);
        await c.page.waitForTimeout(700);
        const dark = await c.shot();
        await m.load(0x0200, new Array(1024).fill(1));
        await c.page.waitForTimeout(700);
        const share = changedShare(dark, await c.shot());
        ok(share > 0.02, `only ${(share * 100).toFixed(1)}% of the page changed`);
      },
    },
  ],
};
