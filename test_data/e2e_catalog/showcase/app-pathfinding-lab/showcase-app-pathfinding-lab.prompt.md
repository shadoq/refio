Build a pathfinding and maze lab in a single self-contained file (HTML, CSS and JavaScript, no
external libraries).

Goal: show visually and honestly how classic search algorithms explore a grid, how weights and
heuristics change their behavior, and how they compare on the same map.

Grid: 50 columns by 30 rows by default (size selector: small 30x18, medium 50x30, large 80x48),
square cells scaled to fit the window. Start (green, default at column 5, row 15) and goal (red,
default at column 45, row 15) can be dragged.

Editing with the mouse: left drag paints walls, Shift + left drag paints mud (cost 5) and
Ctrl + left drag paints water (cost 10), right drag erases. A legend explains all cell types.

Maze generators, animated cell by cell with the speed slider:
1. Recursive backtracker (depth-first carving).
2. Randomized Prim.
3. Recursive division (with one random gap per wall).
4. "Random terrain": 25% walls plus patches of mud and water from noise.

Search algorithms, animated step by step:
1. Breadth-first search (ignores weights).
2. Dijkstra.
3. Greedy best-first search.
4. A* with heuristic choice: Manhattan, Euclidean, Octile, or zero (equals Dijkstra).
Option to allow diagonal moves (cost 1.414, no corner cutting through walls). Ties are broken
consistently so runs are repeatable.

Animation colors: frontier (open set) light blue, visited (closed set) dark blue fading slowly,
current node orange, final path yellow drawn as a smooth line from start to goal. If there is no
path, the grid flashes briefly and a message says "No path".

Statistics panel for the last run: nodes visited, path length in steps, path cost, maximum frontier
size, and wall time.

Race mode: a button shows four small copies of the current grid side by side (2x2 on narrow
screens), one per algorithm, animated together at the same speed. Each copy shows its statistics
and, when done, its rank by nodes visited; a summary table highlights which algorithms found an
optimal-cost path.

Controls: algorithm selector, heuristic selector, diagonal toggle, speed slider (1 to 500 steps per
second plus "instant"), Run (Enter), Step (Right arrow), Pause (Space), Clear path (C), Clear all
(X), and preset maps (empty, maze, mud valley, spiral).

State on load: a recursive backtracker maze already generated, A* with Manhattan selected, and a
finished run displayed, so the page shows a solved path immediately.

Acceptance checklist:
- BFS ignores weights while Dijkstra and A* avoid mud when a cheaper detour exists;
- A* with Manhattan visits fewer nodes than Dijkstra and finds the same cost;
- greedy best-first can find a longer path;
- all controls work with the keyboard.

Deliver the one file `pathfinding_lab_{{MODEL_ID}}_01.html`.
