Build a procedural planet generator in a single self-contained file (WebGL or Canvas 2D, no
external libraries).

Goal: a beautiful, believable rotating planet generated entirely from a seed, with controls that
let the user shape a new world in seconds.

Generation:
1. Seeded pseudo-random generator (for example mulberry32) and seeded 3D gradient or simplex noise.
2. Height: fractal Brownian motion of 3D noise sampled on the unit sphere (so there are no seams at
   the poles or the date line), 4-8 octaves, with domain warping for natural coastlines and ridged
   noise for mountain ranges.
3. Temperature from latitude and height; moisture from a separate noise field.
4. Biomes by height, temperature and moisture: deep ocean, shallow sea, beach, desert, savanna,
   grassland, forest, jungle, tundra, snow and ice caps, bare rock on high peaks. Each biome has its
   own color with small noise variation.

Rendering:
- Sphere shaded with a directional sun: diffuse lighting, a specular highlight only on water, and a
  soft terminator between day and night.
- Cloud layer: a separate noise field with its own slow rotation, semi-transparent, casting faint
  shadows on the ground below.
- Atmosphere: a rim glow (Fresnel-like) that is blue on the day side and reddish at the terminator.
- Night side: warm city lights scattered over habitable land, invisible on the day side.
- Background: starfield with a few colored stars, and a small moon on an inclined orbit that passes
  in front of and behind the planet.
In WebGL compute it in a fragment shader per pixel; in Canvas 2D precompute textures and render
the sphere by ray-sphere intersection per pixel at a reduced resolution, then scale up.

Interaction: the planet rotates slowly by default; drag rotates it freely with inertia; the wheel
zooms between whole-planet view and a close view of the surface.

Control panel (right side, collapsible): seed field with a dice button, sea level, mountain height,
noise octaves, continent size, moisture, temperature (moves the ice caps), cloud cover, cloud speed,
rotation speed, sun angle, atmosphere strength, and a quality selector. The planet updates live
while dragging a slider (lower quality while dragging is fine).

Presets: Earth-like (default at load), desert world, ice world, ocean world with islands, volcanic
world (dark rock, glowing lava cracks instead of oceans).

Extras: the current parameters are written to the URL hash and restored from it; a "Save PNG"
button; a small info box with the seed, land percentage and the dominant biome.

Acceptance checklist:
- the same seed and parameters always produce the same planet;
- there are no seams anywhere on the sphere;
- the night side shows city lights only over land;
- the page stays responsive while rotating.

Deliver the one file `procedural_planet_{{MODEL_ID}}_01.html`.
