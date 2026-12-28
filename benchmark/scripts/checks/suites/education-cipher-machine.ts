// Expected values are the published vectors (FIPS-197, NIST SP 800-38A, FIPS 180-4, the
// usual Enigma I example) or are computed here with node:crypto.
import { createCipheriv, createHash } from "node:crypto";
import type { CheckSuite } from "../lib/types";
import { eq, ok } from "../lib/assert";

const KEY = "2b7e151628aed2a6abf7158809cf4f3c";
const IV = "000102030405060708090a0b0c0d0e0f";
const hex = (text: string) => Buffer.from(text, "utf8").toString("hex");
const lower = (v: unknown) => String(v).toLowerCase();

function aes(mode: "ecb" | "cbc", key: string, iv: string | null, plain: string): string {
  const cipher = createCipheriv(`aes-128-${mode}`, Buffer.from(key, "hex"), iv === null ? null : Buffer.from(iv, "hex"));
  return cipher.update(plain, "hex", "hex") + cipher.final("hex");
}

function modPow(base: bigint, exponent: bigint, modulus: bigint): bigint {
  let result = 1n;
  for (let b = base % modulus, e = exponent; e > 0n; e >>= 1n, b = (b * b) % modulus) if (e & 1n) result = (result * b) % modulus;
  return result;
}

// The page chooses these numbers and the arithmetic on them runs outside the browser, where
// no deadline can interrupt it, so their size is checked first.
function keyNumber(value: unknown, bits: number, label: string): bigint {
  const digits = Math.ceil(bits * Math.log10(2));
  ok(typeof value === "string" && value.length <= digits && /^[1-9][0-9]*$/.test(value), `${label} is not a decimal string of at most ${bits} bits`);
  return BigInt(value as string);
}

const enigma = (text: string, over: object = {}) => ({ rotors: ["I", "II", "III"], rings: "AAA", positions: "AAA", plugboard: [], text, ...over });

export const suite: CheckSuite = {
  taskId: "education-cipher-machine",
  version: 1,
  usesBench: true,
  checks: [
    {
      id: "aes-fips197",
      name: "AES-128 encrypts the FIPS-197 block",
      async run({ call }) {
        const out = await call("aesEncrypt", { mode: "ECB", key: "000102030405060708090a0b0c0d0e0f", data: "00112233445566778899aabbccddeeff", padding: false });
        eq(lower(out), "69c4e0d86a7b0430d8cdb78070b4c55a", "ciphertext");
      },
    },
    {
      id: "aes-round-keys",
      name: "AES key expansion yields the FIPS-197 round keys",
      async run({ call }) {
        const keys = await call<string[]>("aesRoundKeys", KEY);
        eq(keys.length, 11, "number of round keys");
        eq(lower(keys[1]), "a0fafe1788542cb123a339392a6c7605", "round key 1");
        eq(lower(keys[10]), "d014f9a8c9ee2589e13f0cc8b6630ca6", "round key 10");
      },
    },
    {
      id: "aes-ecb-padding",
      name: "AES-ECB with PKCS#7 padding, also for a full block and an empty message",
      async run({ call }) {
        for (const text of ["", "abc", "exactly 16 bytes", "Zażółć gęślą jaźń - a longer message"]) {
          eq(lower(await call("aesEncrypt", { mode: "ECB", key: KEY, data: hex(text), padding: true })), aes("ecb", KEY, null, hex(text)), `"${text}"`);
        }
      },
    },
    {
      id: "aes-cbc",
      name: "AES-CBC chains blocks (NIST SP 800-38A) and pads",
      async run({ call }) {
        const two = "6bc1bee22e409f96e93d7e117393172aae2d8a571e03ac9c9eb76fac45af8e51";
        eq(
          lower(await call("aesEncrypt", { mode: "CBC", key: KEY, iv: IV, data: two, padding: false })),
          "7649abac8119b246cee98e9b12e9197d5086cb9b507219ee95db113a917678b2",
          "two blocks",
        );
        eq(lower(await call("aesEncrypt", { mode: "CBC", key: KEY, iv: IV, data: hex("hello world"), padding: true })), aes("cbc", KEY, IV, hex("hello world")), "padded");
      },
    },
    {
      id: "aes-decrypt",
      name: "AES decryption restores the message in both modes",
      async run({ call }) {
        const plain = hex("The quick brown fox jumps over the lazy dog");
        eq(lower(await call("aesDecrypt", { mode: "ECB", key: KEY, data: aes("ecb", KEY, null, plain), padding: true })), plain, "ECB");
        eq(lower(await call("aesDecrypt", { mode: "CBC", key: KEY, iv: IV, data: aes("cbc", KEY, IV, plain), padding: true })), plain, "CBC");
      },
    },
    {
      id: "aes-bad-input",
      name: "A key of the wrong length and broken padding are errors",
      async run({ call, fails }) {
        eq(lower(await call("aesEncrypt", { mode: "ECB", key: KEY, data: "", padding: true })), aes("ecb", KEY, null, ""), "valid call");
        await fails("aesEncrypt", { mode: "ECB", key: "0011", data: "", padding: true });
        await fails("aesDecrypt", { mode: "ECB", key: KEY, data: "00112233445566778899aabbccddeeff", padding: true });
      },
    },
    {
      id: "sha256-vectors",
      name: "SHA-256 of the empty string, abc and the two-block vector",
      async run({ call }) {
        for (const text of ["", "abc", "abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"]) {
          eq(lower(await call("sha256", text)), createHash("sha256").update(text).digest("hex"), `"${text}"`);
        }
      },
    },
    {
      id: "sha256-boundaries",
      name: "SHA-256 is right around the 55, 56 and 64 byte padding limits and for non-ASCII text",
      async run({ call }) {
        for (const text of [..."55 56 63 64 65 119 120 1000".split(" ").map((n) => "a".repeat(Number(n))), "zażółć 🔐"]) {
          eq(lower(await call("sha256", text)), createHash("sha256").update(text, "utf8").digest("hex"), `${text.length} characters`);
        }
      },
    },
    {
      id: "rsa-keys",
      name: "A generated 512-bit RSA key is a real key pair with e = 65537",
      timeoutMs: 30_000,
      async run({ call }) {
        const k = await call<Record<"n" | "e" | "d" | "p" | "q", string>>("rsaGenerate", 512);
        eq(k.e, "65537", "e");
        const e = 65537n;
        const [n, d, p, q] = (["n", "d", "p", "q"] as const).map((part) => keyNumber(k[part], 512, part));
        ok(p * q === n && p !== q, "n must be the product of two different primes");
        ok(n.toString(2).length >= 511 && n.toString(2).length <= 512, `n has ${n.toString(2).length} bits`);
        for (const a of [2n, 3n, 5n, 7n, 11n]) ok(modPow(a, p - 1n, p) === 1n && modPow(a, q - 1n, q) === 1n, "p or q is not prime");
        ok((e * d) % (p - 1n) === 1n && (e * d) % (q - 1n) === 1n, "d is not the inverse of e");
      },
    },
    {
      id: "rsa-fresh",
      name: "Two generated RSA keys differ and a message survives encryption and decryption",
      timeoutMs: 30_000,
      async run({ call }) {
        const a = await call<Record<string, string>>("rsaGenerate", 256);
        const b = await call<Record<string, string>>("rsaGenerate", 256);
        ok(a.n !== b.n, "both keys have the same modulus");
        eq(a.e, "65537", "e");
        const n = keyNumber(a.n, 256, "n");
        const encrypted = await call<string>("modPow", "123456789012345678901234567890", a.e, a.n);
        eq(encrypted, modPow(123456789012345678901234567890n, 65537n, n).toString(), "encrypted");
        eq(await call("modPow", encrypted, a.d, a.n), "123456789012345678901234567890", "decrypted");
      },
    },
    {
      id: "enigma-basic",
      name: "Enigma I: rotors I II III at AAA turn AAAAA into BDZGO",
      async run({ call }) {
        eq(await call("enigma", enigma("AAAAA")), "BDZGO", "output");
      },
    },
    {
      id: "enigma-ring",
      name: "Enigma ring settings shift the wiring (rings BBB give EWTYX)",
      async run({ call }) {
        eq(await call("enigma", enigma("AAAAA", { rings: "BBB" })), "EWTYX", "output");
      },
    },
    {
      id: "enigma-double-step",
      name: "The middle Enigma rotor makes its double step",
      async run({ call }) {
        eq(await call("enigmaPositions", enigma("AAAA", { positions: "ADU" })), ["ADV", "AEW", "BFX", "BFY"], "window letters after each key");
      },
    },
    {
      id: "enigma-reciprocal",
      name: "Enigma with a plugboard deciphers its own output and never maps a letter to itself",
      async run({ call }) {
        const text = "THEQUICKBROWNFOXJUMPSOVERTHELAZYDOG".repeat(3);
        const setup = { rotors: ["II", "I", "III"], rings: "CXM", positions: "QEV", plugboard: ["AR", "GK", "OX"] };
        const out = await call<string>("enigma", enigma(text, setup));
        eq(out.length, text.length, "length");
        ok(![...out].some((ch, i) => ch === text[i]), "a letter was mapped to itself");
        eq(await call("enigma", enigma(out, setup)), text, "deciphered");
        ok(out !== (await call("enigma", enigma(text, { ...setup, plugboard: [] }))), "the plugboard changes nothing");
      },
    },
    {
      id: "classical",
      name: "Caesar and Vigenere keep case and punctuation and can be reversed",
      async run({ call }) {
        eq(await call("caesar", "Hello, xyz!", 3), "Khoor, abc!", "Caesar +3");
        eq(await call("caesar", "Khoor, abc!", -3), "Hello, xyz!", "Caesar -3");
        eq(await call("vigenere", "Attack at dawn!", "LEMON", false), "Lxfopv ef rnhr!", "Vigenere");
        eq(await call("vigenere", "Lxfopv ef rnhr!", "LEMON", true), "Attack at dawn!", "Vigenere back");
      },
    },
  ],
};
