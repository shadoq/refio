Build a progressive path tracer in a single self-contained file using Canvas 2D and plain
JavaScript (no WebGL, no external libraries).

Goal: a physically based image that visibly converges from noise to a clean render with soft
shadows, color bleeding and a caustic, while the page stays responsive.

Scene (default): a Cornell-box style room (red left wall, green right wall, white floor, ceiling
and back wall) with an area light on the ceiling, containing at least six spheres:
1. a large glass sphere (refractive index 1.5) that throws a caustic on the floor;
2. a mirror sphere;
3. a gold rough metal sphere (roughness 0.3);
4. a white diffuse sphere;
5. a small emissive sphere in a corner;
6. a glossy plastic sphere (diffuse base with a specular coat).
A second preset is an outdoor scene: a large ground plane, a sky gradient as environment light,
and a row of spheres with different roughness values.

Renderer:
- Camera rays with sub-pixel jitter for anti-aliasing.
- Intersection with spheres and planes (or quads), nearest hit.
- Materials: Lambertian diffuse with cosine-weighted sampling, perfect mirror, rough metal
  (perturbed reflection), dielectric glass with Snell's law, total internal reflection and Schlick's
  Fresnel approximation, emissive.
- Direct light sampling of the area light (next event estimation) to reduce noise, combined with
  random bounces; maximum depth adjustable (default 6) with Russian roulette after depth 3.
- Accumulation buffer in floating point; the displayed image is the running average with gamma
  correction and simple tone mapping.

Responsiveness: render in time-sliced chunks of rows per frame (about 12 ms of work per frame) or
in Web Workers that each own a band of rows; the UI must never freeze. Show the sample count per
pixel, samples per second, rays per second, and elapsed time.

Camera: drag to orbit around the scene center, wheel to zoom, Shift-drag to pan. Any camera or
scene change clears the accumulation and starts again from one sample.

Controls panel: max bounces (1-12), depth of field toggle with aperture and focus distance (click
on the image to set focus on the clicked object), resolution scale (25%, 50%, 100%), scene preset,
material editor for the selected sphere (click a sphere to select: color, roughness, type), a
"denoise preview" toggle that blurs the image slightly during the first 8 samples, and "Save PNG".

Layout: the render canvas on the left at the largest size that fits, the panel on the right, stats
under the canvas.

Acceptance checklist:
- after 100 samples the noise is clearly reduced;
- the glass sphere refracts and focuses light on the floor;
- the walls tint the white sphere (color bleeding);
- dragging restarts accumulation;
- the page reacts to input at all times.

Deliver the one file `path_tracer_{{MODEL_ID}}_01.html`.
