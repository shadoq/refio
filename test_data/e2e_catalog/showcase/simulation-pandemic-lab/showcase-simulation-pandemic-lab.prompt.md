Create "pandemic_lab_{{MODEL_ID}}_01.html",
a single self-contained file (HTML + CSS + JavaScript inline; no external libraries such as Chart.js,
no backend): an interactive epidemic laboratory that compares an agent-based world with the classic SEIR equations.

AGENT WORLD
- A city map generated in code with homes, workplaces, schools and shops;
  2000-5000 agents with daily schedules (moving between places along streets), ages and states Susceptible,
  Exposed, Infectious, Recovered, Dead.
- Transmission when agents share a place, depending on contact time, place type and masks;
  incubation and infectious periods drawn from distributions.
- Interventions as toggles and sliders: masks, school closure, lockdown percentage, testing with isolation,
  contact tracing, vaccination rate per day by age group.
- Use a spatial grid so the simulation keeps at least 30 fps at 5000 agents.

MATH MODEL
- An SEIR model with the same parameters integrated with the 4th-order Runge-Kutta method,
  plotted alongside the agent results;
  show R0 computed from the parameters and the effective R(t) estimated from the agent run.

VISUALS (the wow part)
- The city rendered on canvas with agents as colored dots moving smoothly, places glowing by infection count,
  and a heatmap overlay toggle.
- Live charts drawn by hand on canvas: stacked area of states over time, daily new cases with a 7-day average,
  and a comparison line of the SEIR prediction.
- Time controls: play, pause, speed 1x-50x, and a scrubber that replays recorded history.

Scenario presets (no intervention, early lockdown, late lockdown, mass vaccination) and CSV export of the daily statistics.
Use a seeded random generator so a scenario can be reproduced exactly.
Every control must work.
