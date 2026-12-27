Create one self-contained file "black_hole_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline with WebGL2
or WebGL; no external libraries, textures or backend): a real-time, cinematic black hole renderer.

PHYSICS
- Render a Schwarzschild black hole by integrating light rays in the fragment shader
  (bend each ray toward the hole with a step integrator derived from the photon geodesic equation in
  the equatorial plane of each ray), not by a simple screen-space distortion.
- An accretion disk between configurable inner and outer radii with procedural turbulent texture,
  Doppler beaming (the approaching side brighter and bluer) and gravitational redshift,
  and the secondary image of the disk visible over and under the shadow.
- A procedural star field and nebula background that is visibly lensed,
  including an Einstein ring when a bright star aligns.

CAMERA AND CONTROLS
- Orbit camera (drag to rotate, wheel to zoom) with inertia;
  an "auto cinematic" mode that flies a smooth path and slowly falls toward the horizon.
- A control panel built in plain HTML: mass, disk inner/outer radius, disk temperature, Doppler strength,
  integration steps, exposure, bloom intensity, quality preset.

POST-PROCESSING (the wow part)
- HDR rendering to a floating-point target, bloom with a multi-pass blur,
  filmic tone mapping and subtle film grain.
- Adaptive quality: measure frame time and lower resolution scale to keep at least 40 fps;
  show fps and current scale.

Include a short overlay explaining the shadow, the photon ring and Doppler beaming.
Fall back to a clear message if WebGL is unavailable.
No placeholders; everything visible must be computed.
