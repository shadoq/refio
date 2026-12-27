Build "living_garden_{{MODEL_ID}}_01.html",
one self-contained file (HTML + CSS + JavaScript inline; no external libraries or backend):
a procedural 3D garden where plants grow from L-system grammars.

GRAMMARS
- A parametric, stochastic L-system engine: rules with probabilities, parameters (for example F(l) -> F(l*0.8)),
  and conditions; 3D turtle commands for yaw, pitch, roll, push/pop, width and leaf/flower symbols.
- An editor for the axiom, rules, angle and iterations, with syntax errors shown inline.
  At least 8 presets: fractal tree, fern, bush, willow, pine, flowering shrub, seaweed,
  and a Hilbert curve in 3D.

RENDERING
- Your own small 3D pipeline on canvas 2D or WebGL: perspective projection,
  branches as tapered cylinders or lines with width, leaves and flowers as small colored polygons,
  depth sorting or a depth buffer, directional light with simple shading and soft shadows on the ground plane.
- An orbit camera with smooth damping.

THE WOW PART
- Growth animation: each plant grows over time, segment by segment, branches extend and leaves unfold;
  plants sway in a procedural wind field whose strength is adjustable.
- Click on the ground to plant the selected species with a random seed; up to 30 plants in a garden;
  a day-night cycle with changing sky color and light direction.
- Seasons slider: leaves change color, fall in autumn as particles, and regrow in spring.

Show the expanded L-system string length and the segment count,
warn before an iteration count would freeze the page, and keep at least 30 fps for a full garden.
Save and load gardens as JSON.
Every control must work.
