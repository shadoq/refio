Build an N-body solar system simulator in a single self-contained file (Canvas 2D or WebGL, no external libraries).

Physics: Newtonian gravity between all major bodies (a star, at least six planets, and moons around
at least two planets), integrated with a symplectic method (velocity Verlet or leapfrog) with a
fixed time step and sub-stepping. An asteroid belt of at least 1000 particles feels the star and the
largest planet but not each other. Start from orbital elements so the system is stable. Show the
total energy and its relative drift live; with the default time step the drift must stay small.

View: zoomable and pannable 2D top view with an optional tilted 3D view, orbit trails that fade,
labels, the option to follow any body, and a starfield. Time warp from 1 day per second to 1 year per
second, pause, reverse time.

Mission mode: the user aims a probe from the third planet with a direction and a speed, sees the
predicted trajectory for the next months as a dotted line, launches it, and tries to reach the
outer target planet; a gravity assist around a planet on the way must visibly change the probe's
speed. Show the probe's speed, distance to the target and mission time; announce success when it
gets close enough.

Panel: inspector for the selected body (mass, distance, speed, period), sliders for the time step
and the gravitational constant, and a "chaos" button that adds a rogue star passing through.

Deliver the one file `solar_system_{{MODEL_ID}}_01.html`.
