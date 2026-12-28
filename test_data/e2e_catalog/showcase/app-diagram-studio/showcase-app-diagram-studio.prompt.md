Build a diagram editor in a single self-contained file (SVG or Canvas, no external libraries).

Goal: an editor good enough to draw a real flowchart or architecture diagram quickly, with
connectors that behave like those in professional tools.

Canvas:
- Infinite canvas with a dot grid; pan with Space + drag or the middle button; zoom with the wheel
  centered on the cursor (10% to 400%), zoom buttons and "fit to content".
- Minimap in the bottom right showing all shapes and the viewport rectangle, which can be dragged.

Shapes (toolbar on the left, drag from it or click then click on the canvas): rectangle, rounded
rectangle, ellipse, diamond, parallelogram, cylinder (database), document, note (folded corner),
text only, and a frame/container that moves its children with it.
Each shape has text editable by double click (multi-line, wraps inside the shape), and properties in
a right panel: fill, stroke color, stroke width, dashed stroke, corner radius, font size, bold,
alignment, opacity.

Editing:
- Select by click, add with Shift, rubber-band selection, Ctrl+A.
- Move by drag or arrow keys (Shift for 10 px), resize with eight handles (Shift keeps ratio),
  rotate with a handle (Shift snaps to 15 degrees).
- Snapping to the grid and to other shapes' edges and centers, with pink alignment guides and
  equal-spacing indicators.
- Duplicate (Ctrl+D), copy and paste (Ctrl+C, Ctrl+V) including between sessions via localStorage,
  delete, group and ungroup (Ctrl+G), bring forward and send back, align and distribute buttons for
  multiple shapes, lock.

Connectors:
- Hovering a shape shows four connection points; dragging from one creates a connector that snaps
  to a target shape's point or to its outline.
- Routing: orthogonal (default) with automatic paths that avoid other shapes and use few bends;
  also straight and curved (Bezier) styles.
- Connectors stay attached and reroute live when shapes move or resize.
- Arrowheads at either end (none, arrow, open arrow, diamond, circle), label text placed at the
  middle and draggable along the path, dashed style, color and width.

History: undo and redo for every operation (Ctrl+Z, Ctrl+Shift+Z) and a history panel listing the
steps; clicking one jumps there.

Files: autosave to localStorage; New, Open and Save as a JSON document; export to SVG (clean,
standalone) and PNG at 1x or 2x; print view.

Templates: flowchart (default at load, a small "order processing" chart with a decision and a
loop), system architecture (clients, load balancer, services, database, queue), and org chart.

Acceptance checklist:
- moving a shape keeps all its connectors attached and routed around obstacles;
- undo restores every kind of change including text and connector edits;
- exported SVG opens in a browser and looks identical;
- the template diagram is visible at load.

Deliver the one file `diagram_studio_{{MODEL_ID}}_01.html`.
