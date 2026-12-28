Create a single self-contained file "mars_mission_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend): plan and fly a spacecraft from Earth to Mars with real orbital mechanics.

PHYSICS
- The Sun, Mercury to Jupiter with real orbital elements (semi-major axis, eccentricity, inclination,
  period) positioned from Kepler's equation solved with Newton's method;
  the spacecraft integrated with a symplectic or RK4 integrator under the gravity of the Sun and nearby planets,
  with adaptive time steps.
- Time warp from 1x to 10^7x that stays stable.

MISSION PLANNING (the wow part)
- A porkchop plot: compute transfer delta-v for a grid of departure
  and arrival dates by solving Lambert's problem, and render it as a colored contour map.
  Click a cell to load that trajectory.
- A maneuver node editor: place a node on the orbit,
  drag prograde/normal/radial handles and see the predicted trajectory update live,
  with closest approach to Mars and the required delta-v.
- Sphere-of-influence handling: patched conics view near planets,
  an orbit insertion burn at Mars and a final orbit readout (periapsis, apoapsis, period).

VISUALS
- A 3D solar system view with orbit lines, planets as shaded spheres with procedural textures, a starfield,
  smooth camera focus switching between bodies, and trails of the spacecraft path colored by speed.
- A HUD with date, velocity, distance to target,
  remaining fuel (rocket equation with given Isp and mass) and the mission timeline.

Include a tutorial mission that walks the player through a Hohmann-like transfer, and a free sandbox.
Every control must work and the numbers must be physically consistent.
