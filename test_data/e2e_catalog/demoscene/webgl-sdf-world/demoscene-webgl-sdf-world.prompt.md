Build a raymarched 3D world rendered entirely in a WebGL fragment shader, in a single
self-contained file (raw WebGL or WebGL2, no three.js or other libraries).

Goal: a cinematic, explorable landscape where every object is a signed distance function, running
in real time in the browser.

Setup: one full-screen quad (two triangles); all scene logic in the fragment shader; uniforms for
time, resolution, camera position and orientation, sun direction and settings. Render at an
adjustable internal resolution (render scale) and upscale to the canvas.

Scene, all as signed distance functions:
1. Terrain: height from fractal Brownian motion of value or gradient noise (at least 6 octaves),
   evaluated with a lower octave count for distant samples.
2. Water at a fixed height with animated normal perturbation, reflection of the sky and terrain,
   and a Fresnel blend.
3. At least three sculpted landmarks built from primitives (sphere, box, torus, capsule, cylinder)
   with smooth union, subtraction and domain repetition, for example a floating crystal with
   twisted facets, a natural arch, and a ruined tower with repeated windows.

Rendering:
- Sphere tracing with a maximum step count (default 160) and a distance-dependent epsilon.
- Normals from the SDF gradient (central differences or the tetrahedron technique).
- Materials by object id: rock, grass on flat slopes, snow on high flat areas, crystal with
  emissive glow, water.
- Lighting: a sun with soft shadows (penumbra by the minimum distance ratio along the shadow ray),
  sky ambient, ambient occlusion from a few samples along the normal, and a rim light.
- Atmosphere: exponential distance fog tinted toward the sun, a sky gradient with a sun disk, and a
  day and night cycle that moves the sun, changes the sky and fog colors, and shows stars at night.
- Gamma correction and a gentle filmic tone mapping.

Camera: an auto-tour on at load that flies a smooth spline path past every landmark. Clicking the
canvas switches to free flight with pointer lock: WASD to move, mouse to look, Space and Shift for
up and down, scroll wheel for speed. Esc returns the cursor; T restarts the tour.

Overlay UI: FPS and frame time, a render scale slider (0.25 to 1, default 0.5), a time-of-day
slider, toggles for shadows, ambient occlusion, fog and a step-count heat map (blue few steps, red
many) for debugging performance.

Robustness: if WebGL is unavailable or the shader fails to compile, show a readable message with the
compiler log on the page instead of a blank canvas.

Acceptance checklist:
- the auto-tour moves at load and shows the landmarks;
- shadows are soft and ambient occlusion darkens creases;
- the heat map works;
- at render scale 0.5 the scene runs at 30 fps or more on an integrated GPU.

Deliver the one file `sdf_world_{{MODEL_ID}}_01.html`.
