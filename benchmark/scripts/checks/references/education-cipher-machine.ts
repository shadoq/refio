// node:crypto behind the task's interface, plus a small Enigma and the classical ciphers.
import { createCipheriv, createDecipheriv, createHash, generateKeyPairSync } from "node:crypto";
import { bridged } from "./types";

const ROTORS: Record<string, [string, string]> = {
  I: ["EKMFLGDQVZNTOWYHXUSPAIBRCJ", "Q"],
  II: ["AJDKSIRUXBLHWTMCQGZNPYFVOE", "E"],
  III: ["BDFHJLCPRTXVZNYEIWGAKMUSQO", "V"],
};
const REFLECTOR = "YRUHQSLDPXNGOKMIEBFZCWVJAT";
const A = 65;
const mod = (n: number, m = 26) => ((n % m) + m) % m;

interface Setup { rotors: string[]; rings: string; positions: string; plugboard: string[]; text: string }

function enigma(s: Setup): { out: string; windows: string[] } {
  const wires = s.rotors.map((r) => ROTORS[r]);
  const ring = [...s.rings].map((c) => c.charCodeAt(0) - A);
  const pos = [...s.positions].map((c) => c.charCodeAt(0) - A);
  const plug = (c: number) => {
    const letter = String.fromCharCode(c + A);
    const pair = s.plugboard.find((p) => p.includes(letter));
    return pair ? pair.replace(letter, "").charCodeAt(0) - A : c;
  };
  const windows: string[] = [];
  let out = "";
  for (const ch of s.text) {
    const atNotch = (i: number) => String.fromCharCode(pos[i] + A) === wires[i][1];
    const middle = atNotch(1);
    if (middle) pos[0] = mod(pos[0] + 1);
    if (middle || atNotch(2)) pos[1] = mod(pos[1] + 1);
    pos[2] = mod(pos[2] + 1);
    windows.push(String.fromCharCode(...pos.map((p) => p + A)));
    let c = plug(ch.charCodeAt(0) - A);
    for (const i of [2, 1, 0]) c = mod(wires[i][0].charCodeAt(mod(c + pos[i] - ring[i])) - A - pos[i] + ring[i]);
    c = REFLECTOR.charCodeAt(c) - A;
    for (const i of [0, 1, 2]) c = mod(wires[i][0].indexOf(String.fromCharCode(mod(c + pos[i] - ring[i]) + A)) - pos[i] + ring[i]);
    out += String.fromCharCode(plug(c) + A);
  }
  return { out, windows };
}

function shiftLetters(text: string, shiftAt: (letterIndex: number) => number): string {
  let n = 0;
  return text.replace(/[a-z]/gi, (ch) => {
    const base = ch < "a" ? 65 : 97;
    return String.fromCharCode(mod(ch.charCodeAt(0) - base + shiftAt(n++)) + base);
  });
}

function aes(encrypt: boolean, o: { mode: string; key: string; iv?: string; data: string; padding: boolean }): string {
  const make = encrypt ? createCipheriv : createDecipheriv;
  const c = make(`aes-128-${o.mode.toLowerCase()}`, Buffer.from(o.key, "hex"), o.iv ? Buffer.from(o.iv, "hex") : null);
  c.setAutoPadding(o.padding);
  return c.update(o.data, "hex", "hex") + c.final("hex");
}

// Encrypting zero blocks one round key at a time is not something node:crypto exposes, so
// the expansion is written out.
function roundKeys(keyHex: string): string[] {
  const sbox = (b: number) => {
    let inverse = 0;
    const mul = (x: number, y: number) => {
      let r = 0;
      for (let a = x, c = y; c; c >>= 1, a = (a << 1) ^ (a & 128 ? 0x11b : 0)) if (c & 1) r ^= a;
      return r;
    };
    for (let i = 1; i < 256; i++) if (mul(b, i) === 1) inverse = i;
    let s = 0x63;
    for (let i = 0; i < 5; i++) s ^= ((inverse << i) | (inverse >> (8 - i))) & 255;
    return s;
  };
  const w = Array.from({ length: 4 }, (_, i) => [...Buffer.from(keyHex, "hex").subarray(i * 4, i * 4 + 4)]);
  for (let i = 4, rcon = 1; i < 44; i++) {
    let t = [...w[i - 1]];
    if (i % 4 === 0) {
      t = [t[1], t[2], t[3], t[0]].map(sbox);
      t[0] ^= rcon;
      rcon = (rcon << 1) ^ (rcon & 128 ? 0x11b : 0);
    }
    w.push(t.map((v, k) => v ^ w[i - 4][k]));
  }
  return Array.from({ length: 11 }, (_, r) => Buffer.from(w.slice(r * 4, r * 4 + 4).flat()).toString("hex"));
}

const big = (b64: string) => BigInt(`0x${Buffer.from(b64, "base64url").toString("hex")}`);

// OpenSSL refuses keys below 512 bits, so a smaller one is built from two primes.
async function rsa(bits: number): Promise<Record<string, string>> {
  let p: bigint, q: bigint, d: bigint;
  if (bits >= 512) {
    const jwk = generateKeyPairSync("rsa", { modulusLength: bits }).privateKey.export({ format: "jwk" });
    [p, q, d] = [big(jwk.p!), big(jwk.q!), big(jwk.d!)];
  } else {
    const { generatePrimeSync } = await import("node:crypto");
    const inverse = (a: bigint, m: bigint): bigint => {
      let [r0, r1, s0, s1] = [a, m, 1n, 0n];
      while (r1) [r0, r1, s0, s1] = [r1, r0 % r1, s1, s0 - (r0 / r1) * s1];
      return ((s0 % m) + m) % m;
    };
    p = generatePrimeSync(bits / 2, { bigint: true });
    q = generatePrimeSync(bits / 2, { bigint: true });
    d = inverse(65537n, (p - 1n) * (q - 1n));
  }
  return { n: (p * q).toString(), e: "65537", d: d.toString(), p: p.toString(), q: q.toString() };
}

function modPow(b: bigint, e: bigint, m: bigint): bigint {
  let r = 1n;
  for (; e > 0n; e >>= 1n, b = (b * b) % m) if (e & 1n) r = (r * b) % m;
  return r;
}

export const reference = bridged(
  ["aesEncrypt", "aesDecrypt", "aesRoundKeys", "sha256", "rsaGenerate", "modPow", "enigma", "enigmaPositions", "caesar", "vigenere"],
  (method, args) => {
    const [a, b, c] = args as never[];
    switch (method) {
      case "aesEncrypt": return aes(true, a);
      case "aesDecrypt": return aes(false, a);
      case "aesRoundKeys": return roundKeys(a);
      case "sha256": return createHash("sha256").update(a, "utf8").digest("hex");
      case "rsaGenerate": return rsa(a);
      case "modPow": return modPow(BigInt(a), BigInt(b), BigInt(c)).toString();
      case "enigma": return enigma(a).out;
      case "enigmaPositions": return enigma(a).windows;
      case "caesar": return shiftLetters(a, () => b);
      default: {
        const key = [...String(b).toUpperCase()].map((ch) => ch.charCodeAt(0) - A);
        return shiftLetters(a, (i) => (c ? -1 : 1) * key[i % key.length]);
      }
    }
  },
);
