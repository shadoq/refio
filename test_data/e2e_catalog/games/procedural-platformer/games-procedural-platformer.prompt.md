Build an original 2D platformer in a single self-contained file (Canvas, no external libraries,
no image files: draw everything in code). Invent your own theme, names, characters and look; do not copy an existing game.

Movement must feel tight: acceleration and friction, variable jump height, coyote time, jump
buffering, wall slide and wall jump, a dash with a short cooldown, and one-way platforms. Collision
against a tile map with swept axis-separated resolution, so fast movement never passes through
walls. A camera that follows with look-ahead and smoothing, and screen shake on impacts.

Levels: generated from a seed out of hand-designed chunks stitched together (or another method you
choose), with a check that the exit is reachable with the player's jump and dash ranges; levels
that fail the check are regenerated. Each level has collectibles, at least four enemy types with
different behavior (patrol, jump, fly, shoot), spikes, moving platforms, and checkpoints. Difficulty
grows with each level.

Look and feel: at least three parallax background layers, animated characters drawn with canvas
shapes (squash and stretch on jump and land), particles for dust, dash and collecting, and sound
effects and a simple music loop with the Web Audio API.

Editor: a level editor mode to paint tiles, place enemies and items, test-play instantly, and
export and import a level as JSON. Title screen, pause menu, level complete and game over screens.
Keyboard and gamepad (Gamepad API) controls, remappable keys. Progress, best times and settings are
saved to localStorage. Show the seed so a level can be shared.

Deliver the one file `procedural_platformer_{{MODEL_ID}}_01.html`.
