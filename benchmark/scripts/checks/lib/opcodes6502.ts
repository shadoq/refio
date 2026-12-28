// The 151 documented 6502 instructions: opcode, mnemonic, addressing mode, instruction
// length and cycles without the page-crossing extra.
export type Mode = "imp" | "acc" | "imm" | "zp" | "zpx" | "zpy" | "abs" | "abx" | "aby" | "ind" | "inx" | "iny" | "rel";

export interface Opcode {
  code: number;
  name: string;
  mode: Mode;
  length: number;
  cycles: number;
}

const LENGTH: Record<Mode, number> = { imp: 1, acc: 1, imm: 2, zp: 2, zpx: 2, zpy: 2, abs: 3, abx: 3, aby: 3, ind: 3, inx: 2, iny: 2, rel: 2 };

const TABLE = `
ADC imm:69:2 zp:65:3 zpx:75:4 abs:6D:4 abx:7D:4 aby:79:4 inx:61:6 iny:71:5
AND imm:29:2 zp:25:3 zpx:35:4 abs:2D:4 abx:3D:4 aby:39:4 inx:21:6 iny:31:5
CMP imm:C9:2 zp:C5:3 zpx:D5:4 abs:CD:4 abx:DD:4 aby:D9:4 inx:C1:6 iny:D1:5
EOR imm:49:2 zp:45:3 zpx:55:4 abs:4D:4 abx:5D:4 aby:59:4 inx:41:6 iny:51:5
LDA imm:A9:2 zp:A5:3 zpx:B5:4 abs:AD:4 abx:BD:4 aby:B9:4 inx:A1:6 iny:B1:5
ORA imm:09:2 zp:05:3 zpx:15:4 abs:0D:4 abx:1D:4 aby:19:4 inx:01:6 iny:11:5
SBC imm:E9:2 zp:E5:3 zpx:F5:4 abs:ED:4 abx:FD:4 aby:F9:4 inx:E1:6 iny:F1:5
STA zp:85:3 zpx:95:4 abs:8D:4 abx:9D:5 aby:99:5 inx:81:6 iny:91:6
ASL acc:0A:2 zp:06:5 zpx:16:6 abs:0E:6 abx:1E:7
LSR acc:4A:2 zp:46:5 zpx:56:6 abs:4E:6 abx:5E:7
ROL acc:2A:2 zp:26:5 zpx:36:6 abs:2E:6 abx:3E:7
ROR acc:6A:2 zp:66:5 zpx:76:6 abs:6E:6 abx:7E:7
DEC zp:C6:5 zpx:D6:6 abs:CE:6 abx:DE:7
INC zp:E6:5 zpx:F6:6 abs:EE:6 abx:FE:7
LDX imm:A2:2 zp:A6:3 zpy:B6:4 abs:AE:4 aby:BE:4
LDY imm:A0:2 zp:A4:3 zpx:B4:4 abs:AC:4 abx:BC:4
STX zp:86:3 zpy:96:4 abs:8E:4
STY zp:84:3 zpx:94:4 abs:8C:4
CPX imm:E0:2 zp:E4:3 abs:EC:4
CPY imm:C0:2 zp:C4:3 abs:CC:4
BIT zp:24:3 abs:2C:4
JMP abs:4C:3 ind:6C:5
JSR abs:20:6
BCC rel:90:2
BCS rel:B0:2
BEQ rel:F0:2
BMI rel:30:2
BNE rel:D0:2
BPL rel:10:2
BVC rel:50:2
BVS rel:70:2
BRK imp:00:7
CLC imp:18:2
CLD imp:D8:2
CLI imp:58:2
CLV imp:B8:2
SEC imp:38:2
SED imp:F8:2
SEI imp:78:2
DEX imp:CA:2
DEY imp:88:2
INX imp:E8:2
INY imp:C8:2
NOP imp:EA:2
PHA imp:48:3
PHP imp:08:3
PLA imp:68:4
PLP imp:28:4
RTI imp:40:6
RTS imp:60:6
TAX imp:AA:2
TAY imp:A8:2
TSX imp:BA:2
TXA imp:8A:2
TXS imp:9A:2
TYA imp:98:2`;

export const OPCODES: Opcode[] = TABLE.trim()
  .split("\n")
  .flatMap((line) => {
    const [name, ...forms] = line.split(" ");
    return forms.map((form) => {
      const [mode, code, cycles] = form.split(":");
      return { code: parseInt(code, 16), name, mode: mode as Mode, length: LENGTH[mode as Mode], cycles: Number(cycles) };
    });
  });
