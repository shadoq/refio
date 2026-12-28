Build an interactive 2D fluid and smoke simulation in a single self-contained file (Canvas 2D or
WebGL, no external libraries).

Goal: colorful smoke that swirls and mixes realistically under the mouse, computed by a real fluid
solver, running smoothly in the browser.

Solver ("stable fluids", Jos Stam), on a grid of at least 128x128 cells (default 192 on the short
side, matched to the window aspect ratio):
1. Velocity field (u, v) and three dye density fields (R, G, B).
2. Add sources: forces and dye from the mouse and the demo emitter.
3. Vorticity confinement: compute the curl, push velocity along the gradient of its magnitude,
   strength adjustable (default 30).
4. Diffusion of velocity (viscosity) and of dye (diffusion), solved implicitly with Gauss-Seidel
   or Jacobi iterations.
5. Pressure projection: compute divergence, solve the pressure Poisson equation iteratively
   (default 20 iterations, adjustable 1-60), subtract the pressure gradient so velocity is
   divergence free.
6. Semi-Lagrangian advection of velocity and dye with bilinear interpolation.
7. Boundary conditions: solid walls on all four edges (velocity reflected), and dye fade per frame
   (default 0.995).
On WebGL, run the steps as fragment shader passes on floating point textures; on Canvas 2D, use
typed arrays and draw through an ImageData buffer scaled to the canvas.

Interaction: dragging injects velocity proportional to the mouse movement and dye whose hue cycles
slowly over time, in a soft circular splat (radius adjustable). A click without movement makes a
radial burst. Touch works the same way. Right click or Shift-drag injects velocity only.

Demo emitter: on by default at load, two or three emitters that orbit slowly and shoot dye of
different colors toward the center, so the screen is full of swirls within two seconds without any
input. A button toggles it.

View modes: dye (default, with optional bloom or gamma boost), velocity field (color wheel by
direction, brightness by speed), pressure (diverging color map), and curl. A "show arrows" option
overlays a sparse grid of velocity arrows.

Controls panel (collapsible, top right): viscosity, diffusion, vorticity, pressure iterations, dye
fade, splat radius, splat force, grid resolution (64, 128, 192, 256; changing it restarts), and
time step. Buttons: pause (P), clear (C), demo on or off (D), screenshot to PNG (S). Show FPS, grid
size and the solver time per frame in milliseconds.

Layout: the canvas fills the whole window and resizes with it; the panel floats over it.

Acceptance checklist:
- swirls persist and curl into vortices instead of fading into a blur;
- dye never leaks through the walls;
- the pressure view shows high pressure where flows collide;
- 60 fps on a 128x128 grid on an ordinary laptop.

Deliver the one file `fluid_smoke_{{MODEL_ID}}_01.html`.
