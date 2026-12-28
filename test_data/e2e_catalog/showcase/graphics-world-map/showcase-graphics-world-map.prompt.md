Create a single self-contained file "world_forge_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend): a fantasy world map generator that produces a believable,
beautiful map from a seed.

GENERATION
- Place 5000-20000 points with Poisson-disk sampling,
  build a Voronoi diagram (your own Delaunay triangulation, for example Bowyer-Watson) and use the cells as the map grid.
- Elevation from layered simplex noise plus continent masks; sea level slider;
  coastlines traced from cell borders.
- Climate: temperature by latitude and altitude, prevailing winds carrying moisture,
  rain shadows behind mountains, and biomes from a Whittaker-style table (ice, tundra, taiga, temperate forest,
  grassland, desert, savanna, rainforest, swamp).
- Rivers that flow downhill from rainfall, merge, widen and end in lakes or the sea,
  computed with a flow accumulation pass.
- Civilization: cities placed by habitability,
  kingdoms grown by a weighted flood fill with natural borders along rivers and mountains,
  roads found with A* between cities,
  and generated names from syllable tables with a consistent style per kingdom.

MAP STYLES (the wow part)
- At least three renderers: a colored relief map with hillshading,
  an old parchment atlas with hand-drawn-looking coastlines, hatched mountains and a compass rose,
  and a political map with kingdom colors and labels placed without overlaps.
- Smooth zoom and pan; hover a cell to see its biome, elevation, temperature, rainfall and owner.

Controls for seed, number of points, continents, sea level, temperature, moisture and kingdom count;
regenerate in under 3 seconds for 10000 cells with a progress bar per stage.
Export the map as PNG and the world data as JSON.
Every control must work.
