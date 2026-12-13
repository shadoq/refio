Build an interactive 3x3x3 twisty puzzle cube with a solver in a single self-contained file (WebGL or Canvas 2D with your own 3D math, no external
libraries).

Model: a cube state with 54 stickers (or 26 cubies with orientation) and the 18 face turns in
standard notation (U, D, L, R, F, B with ', 2), plus slice and whole-cube rotations. Turns must be
correct: four quarter turns of any face return to the start, and the sequence (R U R' U') six times
returns to the start.

3D view: the cube drawn in perspective with rounded cubies, lighting and a background; drag the
background to orbit the camera, drag on a face to turn the layer under the cursor in the direction
of the drag, and type moves on the keyboard. Every turn animates smoothly; queued moves play in
order.

Features: scramble with a random 25-move sequence shown as text, undo and redo, a move counter and a
speedcubing timer (inspection, start on first move, stop when solved), a move-sequence input that
plays any algorithm, and a 2D unfolded net view that stays in sync.

Solver: a layer-by-layer solver (cross, first layer corners, second layer edges, last layer) that
works from any reachable state and returns a move list. The solve button animates the solution
with the current stage named on screen, at an adjustable speed.

Verification is part of the job. Keep the cube model and the solver in plain JavaScript that does
not touch the DOM, so the same code can run in Node. Before you finish, write a Node script that
checks the move identities above, then applies at least 200 random scrambles and verifies that the
solver's solution always returns the cube to the solved state, and reports the average solution
length. Run it, fix what fails, and report the results in your last message.

Deliver the one file `puzzle_cube_{{MODEL_ID}}_01.html`.
