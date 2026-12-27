Build one self-contained file "fourier_artist_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend): draw anything and watch a chain of rotating circles redraw it.

INPUT
- The user draws a closed path with the mouse or a finger;
  also type text and convert it to a path by sampling the outline of the glyphs rendered on an offscreen canvas;
  also at least 5 built-in shapes (heart, star, treble clef, a map outline,
  a portrait silhouette) defined as point lists in code.
- Resample the path to N evenly spaced points (N adjustable 64-2048).

MATH
- Compute the complex DFT of the path yourself (and an FFT when N is a power of two),
  sort the terms by amplitude and draw the epicycles:
  each circle rotates at its frequency and the tip of the chain traces the curve.
- A slider for the number of circles used, from 1 to N, with the reconstruction updating live,
  and an error metric showing how close the trace is to the original.

VISUALS (the wow part)
- Glowing circles and radius lines, a fading neon trail, smooth 60 fps animation,
  optional 3D tilt of the whole scene.
- A side panel with the amplitude spectrum as bars, where hovering a bar highlights its circle in the chain.
- A "morph" mode that interpolates the Fourier coefficients of two shapes,
  so one drawing smoothly turns into another.
- Export the animation frames as a PNG sequence download or a WebM recording via MediaRecorder,
  and the coefficients as JSON.

Explain the idea in a short collapsible panel in plain language. Every control must work.
