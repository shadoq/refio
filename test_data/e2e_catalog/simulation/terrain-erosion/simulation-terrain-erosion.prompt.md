Build a live hydraulic erosion simulator in a single self-contained file (WebGL or Canvas 2D,
no external libraries).

Goal: watch rain carve a raw noise heightmap into a believable landscape with valleys, ridges and
river channels, rendered in 3D.

Terrain generation:
1. Heightmap of 256x256 by default (selector 128, 256, 512), values 0-1.
2. Seeded fractal noise (6-8 octaves) mixed with ridged noise for mountain ranges and a radial
   falloff option that makes an island.
3. Keep a copy of the original heightmap for comparison and reset.

Hydraulic erosion (particle based):
1. Each drop starts at a random position with water 1 and speed 1.
2. Every step it computes the height and gradient by bilinear interpolation, updates its direction
   with inertia (default 0.05), and moves one cell.
3. Sediment capacity = max(slope, minimum slope) x speed x water x capacity factor.
4. If it carries more than capacity or moves uphill, it deposits part of the sediment (deposition
   rate); otherwise it erodes the terrain within a radius (default 3) using weights that sum to 1,
   never digging deeper than the height difference.
5. Speed updates from the height difference and gravity; water evaporates by a rate each step; the
   drop dies after 64 steps or when it leaves the map.
6. Run thousands of drops per frame (default 2000, adjustable 100-20000) and count the total.
Optional thermal erosion: material slides from cells steeper than the talus angle to lower
neighbors.

Rendering:
- 3D mesh of the heightmap (WebGL vertex grid, or Canvas 2D with your own projection and painter's
  ordering of quads), lit by a directional sun with normals from the heightmap, and soft shadows or
  ambient occlusion if you can.
- Colors by height and slope: sand near sea level, grass on gentle slopes, rock on steep slopes,
  snow on high flat areas, darker wet sediment where deposition happened recently.
- Water plane at sea level with transparency, and a flow overlay that brightens cells many drops
  passed through, which reveals river networks.
- Orbit camera with drag, zoom with wheel, and a height exaggeration slider.

Views: 3D (default), 2D heightmap in grayscale, 2D flow map, and a before/after split slider that
shows the original terrain on one side and the eroded one on the other.

Controls: seed with random button, terrain size, island toggle, drops per frame, inertia, capacity,
erosion rate, deposition rate, evaporation, radius, thermal erosion toggle and talus angle, start
and pause (Space), reset to the original, regenerate. HUD: total drops simulated, simulation time
per frame, FPS. Export the heightmap as a 16-bit-looking grayscale PNG.

State on load: terrain generated and erosion running, so channels appear within a few seconds.

Acceptance checklist:
- after a minute valleys and branching channels are clearly visible;
- material moves downhill and builds fans at the foot of slopes;
- the before/after slider shows the difference;
- the camera works smoothly.

Deliver the one file `terrain_erosion_{{MODEL_ID}}_01.html`.
