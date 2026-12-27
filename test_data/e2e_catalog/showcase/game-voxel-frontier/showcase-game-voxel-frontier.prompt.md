Create a complete single self-contained file `website_game_voxel_frontier_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline;
no external libraries, frameworks, CDNs, or assets). Use raw WebGL/WebGL2 or an efficient
Canvas-based pseudo-3D renderer; generate all geometry and textures procedurally.

Build a procedurally generated voxel world divided into chunks. The player explores, gathers
resources, and builds:
- chunk-based voxel terrain with at least four biomes and underground caves,
- first-person or third-person movement with collision detection, gravity and jumping,
- block mining and placement, a hotbar and inventory,
- a day/night cycle with a visible moon, and rain and snow,
- an on-screen HUD (health/hunger/hotbar).

The page must fill the viewport (100vw x 100vh) and resize without resetting the world. Keep it
stable with several loaded chunks. Do not leave TODOs, placeholder buttons, or empty functions.
Prioritize a stable, playable loop over graphics.

Deliver the one file `website_game_voxel_frontier_{{MODEL_ID}}_01.html`.
