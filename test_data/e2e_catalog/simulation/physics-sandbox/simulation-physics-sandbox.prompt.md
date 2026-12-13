Build a 2D rigid-body physics sandbox in a single self-contained file (Canvas 2D, no physics or
other libraries; write the engine yourself).

Goal: a small but real physics engine with stable stacking, friction and joints, presented as a
playful sandbox with preset scenes and debugging views.

Engine:
1. Bodies: circles, boxes and convex polygons (3-8 vertices) with mass, moment of inertia computed
   from the shape, position, angle, linear and angular velocity, restitution and friction. Static
   bodies have infinite mass.
2. Integration: semi-implicit Euler with a fixed time step of 1/120 s and an accumulator, so the
   simulation is independent of the frame rate.
3. Broad phase: axis-aligned bounding boxes with a uniform grid or sort-and-sweep.
4. Narrow phase: separating axis theorem for polygon pairs, analytic tests for circle-circle and
   circle-polygon; contact manifolds with up to two points via reference and incident edge
   clipping.
5. Solver: sequential impulses with 10 velocity iterations (adjustable), accumulated impulses with
   clamping, warm starting from the previous step, restitution, Coulomb friction, and Baumgarte or
   split-impulse positional correction with a small slop.
6. Sleeping: bodies whose velocity stays below a threshold for half a second sleep and wake on
   contact or interaction.
7. Constraints: distance joint, revolute (pin) joint with optional motor, and ropes as chains of
   small segments connected by revolute joints.

Scenes (buttons and keys 1-5):
1. Pyramid of 12 rows of boxes on the ground that must stand still (default at load).
2. Newton's cradle of five pendulums.
3. Chain bridge across a gap with crates dropped on it.
4. Ragdoll figures falling down stairs.
5. Domino run of 30 dominoes ending in a ball.

Interaction: left drag on a body grabs it with a spring joint to the cursor; right click spawns the
shape chosen in the toolbar (circle, box, triangle, random polygon) with a random color; middle drag
or Space + drag pans; wheel zooms. Space alone pauses, S single-steps, R resets the scene.

Debug toggles: contact points and normals, bounding boxes, velocity vectors, joint anchors, sleeping
bodies drawn grey, slow motion (0.25x).

HUD: body count, contact count, physics step time in ms, FPS, and a small graph of the step time.

Rendering: bodies filled with soft colors and a darker outline, a line from center to one vertex to
show rotation, a clean background grid.

Acceptance checklist:
- the 12-row pyramid stands still for a full minute;
- the cradle transfers momentum;
- a box rests on a 20-degree slope without sliding with friction 0.6 and slides with friction 0.1;
- the step stays under 4 ms with 200 bodies.

Deliver the one file `physics_sandbox_{{MODEL_ID}}_01.html`.
