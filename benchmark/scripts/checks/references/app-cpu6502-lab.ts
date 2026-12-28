// A plain 6502 emulator and two-pass assembler, running inside the page like a solution.
import { OPCODES } from "../lib/opcodes6502";
import type { Reference } from "./types";

// Serialized into the page, so it may only use its argument and browser globals.
/* eslint-disable */
function lab(opcodes: typeof OPCODES): void {
  const table = new Array(256);
  const byName: Record<string, any> = {};
  for (const o of opcodes) {
    table[o.code] = o;
    (byName[o.name] ??= {})[o.mode] = o;
  }
  const mem = new Uint8Array(65536);
  let a = 0, x = 0, y = 0, sp = 0xff, pc = 0, p = 0x20, cycles = 0;
  const [C, Z, I, D, B, V, N] = [1, 2, 4, 8, 16, 64, 128];
  const word = (at: number) => mem[at & 0xffff] | (mem[(at + 1) & 0xffff] << 8);
  const zpWord = (at: number) => mem[at & 255] | (mem[(at + 1) & 255] << 8);
  const push = (v: number) => { mem[0x100 + sp] = v; sp = (sp - 1) & 255; };
  const pull = () => { sp = (sp + 1) & 255; return mem[0x100 + sp]; };
  const set = (flag: number, on: boolean | number) => { p = on ? p | flag : p & ~flag; };
  const nz = (v: number) => { set(Z, v === 0); set(N, v & 128); return v; };
  const enter = (vector: number, status: number, ret: number) => {
    push(ret >> 8); push(ret & 255); push(status | 0x20); set(I, 1); pc = word(vector);
  };
  function add(m: number, subtract: boolean) {
    const c = p & C;
    const v = subtract ? m ^ 255 : m;
    const sum = a + v + c;
    set(V, ~(a ^ v) & (a ^ sum) & 128);
    if (p & D) {
      nz(sum & 255);
      let lo: number, hi: number;
      if (subtract) {
        lo = (a & 15) - (m & 15) - (1 - c); hi = (a >> 4) - (m >> 4);
        if (lo < 0) { lo += 10; hi--; }
        if (hi < 0) hi += 10;
        set(C, sum > 255);
      } else {
        lo = (a & 15) + (m & 15) + c; hi = (a >> 4) + (m >> 4);
        if (lo > 9) { lo -= 10; hi++; }
        set(C, hi > 9);
        if (hi > 9) hi -= 10;
      }
      a = ((hi << 4) | lo) & 255;
      return;
    }
    set(C, sum > 255);
    a = nz(sum & 255);
  }
  function step() {
    const o = table[mem[pc]];
    if (!o) throw new Error(`illegal opcode at ${pc.toString(16)}`);
    const op = (pc + 1) & 0xffff;
    let at = 0, crossed = false;
    const index = (base: number, i: number) => { at = (base + i) & 0xffff; crossed = (at & 0xff00) !== (base & 0xff00); };
    switch (o.mode) {
      case "imm": at = op; break;
      case "zp": at = mem[op]; break;
      case "zpx": at = (mem[op] + x) & 255; break;
      case "zpy": at = (mem[op] + y) & 255; break;
      case "abs": at = word(op); break;
      case "abx": index(word(op), x); break;
      case "aby": index(word(op), y); break;
      case "ind": { const q = word(op); at = mem[q] | (mem[(q & 0xff00) | ((q + 1) & 255)] << 8); break; }
      case "inx": at = zpWord(mem[op] + x); break;
      case "iny": index(zpWord(mem[op]), y); break;
      case "rel": at = (pc + 2 + ((mem[op] << 24) >> 24)) & 0xffff; break;
    }
    pc = (pc + o.length) & 0xffff;
    cycles += o.cycles;
    // Only reads are cheaper inside a page; writes and read-modify-write always pay.
    if (crossed && o.cycles < (o.mode === "iny" ? 6 : 5)) cycles++;
    const branch = (take: boolean | number) => { if (take) { cycles += (at & 0xff00) === (pc & 0xff00) ? 1 : 2; pc = at; } };
    const modify = (f: (v: number) => number) => { if (o.mode === "acc") a = nz(f(a) & 255); else mem[at] = nz(f(mem[at]) & 255); };
    const compare = (r: number) => { set(C, r >= mem[at]); nz((r - mem[at]) & 255); };
    switch (o.name) {
      case "ADC": add(mem[at], false); break;
      case "SBC": add(mem[at], true); break;
      case "AND": a = nz(a & mem[at]); break;
      case "ORA": a = nz(a | mem[at]); break;
      case "EOR": a = nz(a ^ mem[at]); break;
      case "ASL": modify((v) => { set(C, v & 128); return v << 1; }); break;
      case "LSR": modify((v) => { set(C, v & 1); return v >> 1; }); break;
      case "ROL": modify((v) => { const c = p & C; set(C, v & 128); return (v << 1) | c; }); break;
      case "ROR": modify((v) => { const c = p & C; set(C, v & 1); return (v >> 1) | (c << 7); }); break;
      case "INC": modify((v) => v + 1); break;
      case "DEC": modify((v) => v - 1); break;
      case "BIT": set(Z, !(a & mem[at])); set(N, mem[at] & 128); set(V, mem[at] & 64); break;
      case "CMP": compare(a); break;
      case "CPX": compare(x); break;
      case "CPY": compare(y); break;
      case "LDA": a = nz(mem[at]); break;
      case "LDX": x = nz(mem[at]); break;
      case "LDY": y = nz(mem[at]); break;
      case "STA": mem[at] = a; break;
      case "STX": mem[at] = x; break;
      case "STY": mem[at] = y; break;
      case "INX": x = nz((x + 1) & 255); break;
      case "INY": y = nz((y + 1) & 255); break;
      case "DEX": x = nz((x - 1) & 255); break;
      case "DEY": y = nz((y - 1) & 255); break;
      case "TAX": x = nz(a); break;
      case "TAY": y = nz(a); break;
      case "TXA": a = nz(x); break;
      case "TYA": a = nz(y); break;
      case "TSX": x = nz(sp); break;
      case "TXS": sp = x; break;
      case "PHA": push(a); break;
      case "PLA": a = nz(pull()); break;
      case "PHP": push(p | B | 0x20); break;
      case "PLP": p = (pull() & ~B) | 0x20; break;
      case "CLC": set(C, 0); break;
      case "SEC": set(C, 1); break;
      case "CLD": set(D, 0); break;
      case "SED": set(D, 1); break;
      case "CLI": set(I, 0); break;
      case "SEI": set(I, 1); break;
      case "CLV": set(V, 0); break;
      case "BCC": branch(!(p & C)); break;
      case "BCS": branch(p & C); break;
      case "BNE": branch(!(p & Z)); break;
      case "BEQ": branch(p & Z); break;
      case "BPL": branch(!(p & N)); break;
      case "BMI": branch(p & N); break;
      case "BVC": branch(!(p & V)); break;
      case "BVS": branch(p & V); break;
      case "JMP": pc = at; break;
      case "JSR": push(((pc - 1) >> 8) & 255); push((pc - 1) & 255); pc = at; break;
      case "RTS": pc = ((pull() | (pull() << 8)) + 1) & 0xffff; break;
      case "RTI": p = (pull() & ~B) | 0x20; pc = pull() | (pull() << 8); break;
      case "BRK": enter(0xfffe, p | B, (pc + 1) & 0xffff); break;
    }
  }

  function assemble(source: string) {
    const symbols: Record<string, number> = {};
    let origin: number | null = null;
    let out: number[] = [];
    const evaluate = (text: string, final: boolean): number => {
      const t = text.trim();
      if (t[0] === "<") return evaluate(t.slice(1), final) & 255;
      if (t[0] === ">") return (evaluate(t.slice(1), final) >> 8) & 255;
      return t.split(/(?=[+-])/).reduce((sum, term) => {
        const [, sign, body] = /^([+-]?)\s*(.+?)\s*$/.exec(term)!;
        let v = 0xffff;
        if (body[0] === "$") v = parseInt(body.slice(1), 16);
        else if (body[0] === "%") v = parseInt(body.slice(1), 2);
        else if (/^\d+$/.test(body)) v = Number(body);
        else if (body in symbols) v = symbols[body];
        else if (final) throw new Error(`undefined symbol ${body}`);
        return sum + (sign === "-" ? -v : v);
      }, 0);
    };
    for (const final of [false, true]) {
      let at = 0;
      out = [];
      const emit = (...bytes: number[]) => { out.push(...bytes.map((b) => b & 255)); at += bytes.length; };
      source.split("\n").forEach((raw, i) => {
        try {
          let line = raw.replace(/;.*/, "").trim();
          const label = /^(\w+):\s*/.exec(line);
          if (label) { symbols[label[1]] = at; line = line.slice(label[0].length); }
          const constant = /^(\w+)\s*=\s*(.+)$/.exec(line);
          if (constant) { symbols[constant[1]] = evaluate(constant[2], final); return; }
          if (!line) return;
          const [, head, rest] = /^(\S+)\s*(.*)$/.exec(line)!;
          const name = head.toUpperCase();
          if (name === ".ORG") { at = evaluate(rest, final); origin ??= at; return; }
          if (name === ".BYTE") { emit(...rest.split(",").map((v) => evaluate(v, final))); return; }
          if (name === ".WORD") { for (const v of rest.split(",")) { const w = evaluate(v, final); emit(w, w >> 8); } return; }
          const forms = byName[name];
          if (!forms) throw new Error(`unknown instruction ${head}`);
          // Pattern of the operand, the zero-page form and the absolute form.
          const shapes: [RegExp, string, string][] = [
            [/^$/, "imp", "imp"], [/^A?$/i, "acc", "acc"], [/^#(.+)$/, "imm", "imm"], [/^\((.+),\s*X\)$/i, "inx", "inx"],
            [/^\((.+)\),\s*Y$/i, "iny", "iny"], [/^\((.+)\)$/, "ind", "ind"], [/^(.+),\s*X$/i, "zpx", "abx"],
            [/^(.+),\s*Y$/i, "zpy", "aby"], [/^(.+)$/, "zp", "abs"],
          ];
          const shape = shapes.find(([r, s, l]) => r.test(rest) && (forms[s] || forms[l] || (l === "abs" && forms.rel)));
          if (!shape) throw new Error(`${head} has no such addressing mode`);
          const [re, short, long] = shape;
          const text = re.exec(rest)![1];
          if (text === undefined) { emit(forms[short].code); return; }
          const v = evaluate(text, final);
          if (forms.rel) {
            const offset = v - (at + 2);
            if (final && (offset < -128 || offset > 127)) throw new Error("branch out of range");
            emit(forms.rel.code, offset);
          } else {
            const form = v < 256 && forms[short] ? forms[short] : forms[long] ?? forms[short];
            emit(form.code, ...(form.length === 3 ? [v, v >> 8] : [v]));
          }
        } catch (e) {
          throw new Error(`line ${i + 1}: ${(e as Error).message}`);
        }
      });
    }
    return { origin: origin ?? 0, bytes: out };
  }

  (window as any).bench = {
    reset() { mem.fill(0); a = x = y = pc = cycles = 0; sp = 0xff; p = 0x20; },
    load(at: number, bytes: number[]) { bytes.forEach((b, i) => { mem[(at + i) & 0xffff] = b; }); },
    read: (at: number, n: number) => Array.from({ length: n }, (_, i) => mem[(at + i) & 0xffff]),
    getRegisters: () => ({ a, x, y, sp, pc, p, cycles }),
    setRegisters(r: any) { a = r.a ?? a; x = r.x ?? x; y = r.y ?? y; sp = r.sp ?? sp; pc = r.pc ?? pc; p = r.p ?? p; },
    step(n = 1) { for (let i = 0; i < n; i++) step(); },
    run(max: number) { let n = 0; while (n < max && mem[pc] !== 0) { step(); n++; } return n; },
    interrupt(kind: string) {
      if (kind === "nmi") enter(0xfffa, p & ~B, pc);
      else if (!(p & I)) enter(0xfffe, p & ~B, pc);
    },
    assemble,
  };
  const g = (document.getElementById("screen") as HTMLCanvasElement).getContext("2d")!;
  setInterval(() => {
    for (let i = 0; i < 1024; i++) { g.fillStyle = mem[0x200 + i] ? "#fff" : "#000"; g.fillRect((i % 32) * 10, (i >> 5) * 10, 10, 10); }
  }, 100);
}
/* eslint-enable */

export const reference: Reference = {
  html: `<!doctype html><title>reference</title><canvas id="screen" width="320" height="320"></canvas>
<script>const __name = (f) => f;(${lab.toString()})(${JSON.stringify(OPCODES)});</script>`,
};
