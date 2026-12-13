Build an original isometric city-building simulation in a single self-contained file (Canvas or
WebGL, no external libraries, no image files: draw tiles, buildings and vehicles in code). Invent your own theme, names, characters and look; do not copy an existing game.

Map: an isometric grid of at least 64x64 with generated terrain (water, beaches, forests, slopes),
smooth zoom, pan, rotation in four directions, and correct depth sorting of tiles and buildings.

Building: roads (drag to draw, with automatic intersections and curves), residential, commercial
and industrial zones painted by drag, power plants and power lines, water pumps and pipes (an
underground view), parks, police, fire stations, schools and hospitals with coverage radii.
Bulldoze. Every action costs money.

Simulation (runs on ticks, with pause and three speeds): demand for each zone type shown as bars;
zoned lots grow into buildings of increasing density when they have road access, power, water,
demand and good land value, and decline otherwise. Power and water spread through connected
networks (flood fill or graph search) with capacity limits. Citizens commute from homes to jobs:
cars move along the road graph with pathfinding and congestion slows them. Pollution spreads from
industry and traffic, land value depends on services, parks, water and pollution. Budget per month
with taxes per zone, service upkeep, income and expenses chart, and loans.

Overlays: power, water, traffic, pollution, land value, crime and service coverage as color maps.
Events: fires that spread unless a fire station covers them, and a random storm. A day and night
cycle with lit windows and street lights. Advisors give messages based on the simulation state.

Interface: toolbar with icons drawn in code, info panel on click (a building's residents, jobs,
needs), population and money graphs, milestones that unlock buildings. Save and load several cities
in localStorage, and a new-city dialog with a seed.

Deliver the one file `isometric_city_{{MODEL_ID}}_01.html`.
