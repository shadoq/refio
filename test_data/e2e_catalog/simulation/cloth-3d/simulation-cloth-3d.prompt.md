Build a 3D cloth simulation in a single self-contained file (Canvas 2D or WebGL, no external
libraries; write the physics and the 3D math yourself).

Goal: a convincing piece of fabric that waves, drapes, collides and tears, viewed in 3D from any
angle.

Physics:
1. A grid of particles, default 50x40 (selector 30x24 to 80x64), spacing adjusted so the cloth is
   about 2 m wide.
2. Verlet integration with damping, gravity (default 9.81, adjustable) and a fixed time step with
   sub-steps (default 4 per frame).
3. Constraints: structural (neighbors), shear (diagonals) and bending (two apart), each with its own
   stiffness, solved by iterative relaxation (default 8 iterations).
4. Wind: a direction and strength with gusts from 3D noise varying in time and space, applied per
   triangle along its normal so the cloth billows realistically.
5. Tearing: a structural constraint breaks when stretched beyond the tear factor (default 3x rest
   length); broken constraints disappear and their triangles are removed.
6. Collisions: with a sphere (movable by dragging with Alt), with the ground plane, and optional
   self-collision approximation by particle repulsion.

Rendering:
- Perspective projection with your own matrices; orbit camera on right drag, zoom with wheel,
  pan with Shift + right drag.
- The cloth drawn as filled triangles sorted back to front (Canvas) or with a depth buffer (WebGL),
  lit by a directional light with per-vertex normals averaged from adjacent triangles.
- Front and back faces in different colors, with a procedural pattern (checks or stripes) mapped by
  the grid coordinates, and a slight specular sheen.
- Ground with a soft shadow of the cloth, the collision sphere shaded, and a light sky background.

Interaction: left drag grabs the nearest particle and pulls it in the camera plane; holding C or a
"cut" tool slices constraints along the mouse path; double click releases all pins.

Presets (buttons):
1. Curtain pinned along the top edge, waving in the wind (default at load).
2. Flag on a pole, pinned along one side, strong wind.
3. Tablecloth dropped over the sphere.
4. Hammock pinned at four corners with a ball dropped into it.

Controls: wind strength and direction, gravity, iterations, sub-steps, stiffness of each constraint
type, tear factor, wireframe toggle, show particles toggle, pause, reset. HUD: particles,
constraints, broken constraints, triangles, FPS.

Acceptance checklist:
- the cloth stays stable without exploding at default settings;
- the curtain billows visibly in the wind at load;
- cutting creates clean tears;
- the tablecloth drapes around the sphere without passing through it;
- 50x40 runs at 60 fps.

Deliver the one file `cloth_3d_{{MODEL_ID}}_01.html`.
