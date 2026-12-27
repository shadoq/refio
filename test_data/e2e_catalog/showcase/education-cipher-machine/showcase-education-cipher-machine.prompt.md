Build "cipher_machine_{{MODEL_ID}}_01.html",
a single self-contained file (HTML + CSS + JavaScript inline; no external libraries;
do not use crypto.subtle for the algorithms themselves, only to cross-check):
an educational cryptography lab with a stunning visual style.

AES-128
- Implement key expansion, SubBytes (S-box computed from the GF(2^8) inverse plus affine transform, not pasted),
  ShiftRows, MixColumns and AddRoundKey, encryption and decryption in ECB and CBC with PKCS#7 padding.
- Round-by-round view: the 4x4 state matrix animates through each step of each of the 10 rounds;
  bytes that changed glow, and an avalanche view flips one input bit and shows how many output bits change after every round.
- Verify against the FIPS-197 test vector on load and show a green "verified" badge;
  also cross-check a random message against crypto.subtle AES-CBC.

RSA
- Key generation with BigInt: random primes from Miller-Rabin, e = 65537, d by the extended Euclidean algorithm,
  sizes 256-2048 bits with a progress indicator.
- Encrypt/decrypt and sign/verify a short message,
  showing the modular exponentiation (square-and-multiply) steps for small keys.

EXTRAS
- SHA-256 implemented from scratch with a compression-round visualizer, verified against the "abc" test vector.
- Classical corner: Caesar, Vigenere and an Enigma I machine (3 rotors, reflector B,
  plugboard) with an animated rotor display and the signal path lit through the wiring.

Design: dark "cipher room" aesthetic with monospace hex grids, glowing bits and smooth transitions.
Every control must work; all algorithms must produce correct results.
