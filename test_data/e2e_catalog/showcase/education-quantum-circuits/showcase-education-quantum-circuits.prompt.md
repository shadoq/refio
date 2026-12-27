Build "quantum_playground_{{MODEL_ID}}_01.html",
a single self-contained file (HTML + CSS + JavaScript inline; no external libraries or backend):
an interactive quantum circuit simulator that teaches and impresses.

SIMULATION
- A state-vector simulator for up to 8 qubits using complex numbers implemented in code.
  Apply gates by updating amplitudes directly; do not build full 2^n x 2^n matrices.
- Gates: H, X, Y, Z, S, T, their daggers, RX/RY/RZ with an angle parameter, CNOT, CZ, SWAP, Toffoli,
  and measurement on a chosen qubit with state collapse.
- Results: exact probabilities of every basis state as a bar chart,
  plus a "shots" mode that samples 1024 measurements and shows a histogram next to the exact distribution.

EDITOR
- Qubit wires drawn horizontally; drag gates from a palette onto wires, drag them to move,
  multi-qubit gates connect their wires visually.
  Delete, undo/redo, clear.
- A step slider that shows the state after each column of the circuit.

VISUALIZATION (the wow part)
- For every qubit, a 3D Bloch sphere rendered on canvas (your own 3D projection,
  drag to rotate) showing the reduced single-qubit state;
  entangled qubits show the vector shrinking inside the sphere and are flagged as entangled.
- Amplitude view: each basis state as a circle whose filled area is the probability
  and whose needle angle is the phase, animated smoothly between steps.

PRESETS
- Bell state, GHZ state on 3 qubits, quantum teleportation, Deutsch-Jozsa,
  Grover search on 3 qubits (marked state selectable) and the quantum Fourier transform on 3 qubits.
  Each preset has a short explanation panel in plain language.

Export and import circuits as JSON and as an OpenQASM 2.0 text.
Sanity check that probabilities always sum to 1 (show the sum in the status bar).
Every control must work.
