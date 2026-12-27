Build a layered photo editor in a single self-contained file (Canvas 2D, no external libraries,
no network).

Goal: an editor that feels like a compact desktop photo app: layers with blend modes,
non-destructive adjustments, real pixel filters, selections and a full history.

Document:
- Open an image from disk (file input or drag and drop onto the window) or start with a generated
  demo image at 1600x1000: a procedural landscape painted in code with sky gradient, sun, mountains,
  a lake with reflection and trees, so the editor is usable without a file (default at load).
- Zoom (fit, 25-800%, wheel around the cursor) and pan (Space + drag); checkerboard behind
  transparent areas.

Layers panel:
- Add raster layer, delete, duplicate, merge down, flatten; reorder by drag; rename by double click;
  visibility eye, lock, opacity slider.
- Blend modes implemented per pixel or with matching composite operations: normal, multiply,
  screen, overlay, soft light, darken, lighten, difference, color, luminosity.
- Thumbnails that update after each change.

Adjustment layers (non-destructive, editable later, affect everything below):
brightness and contrast, hue, saturation and lightness, levels (black, gamma, white with input
histogram), curves (editable spline curve with points added by click, per channel RGB, R, G, B and a
live histogram), color balance (shadows, midtones, highlights), and black and white with channel
mixing.

Filters (destructive, applied to the active layer, inside the selection if there is one), each with
a dialog and live preview:
Gaussian blur (separable kernel, radius 1-50), unsharp mask (amount, radius, threshold), edge
detect (Sobel), emboss, median noise reduction (radius 1-5), pixelate, vignette, and posterize.
Long operations must not freeze the page: process in chunks with a progress bar or in a worker.

Tools (toolbar on the left with keyboard shortcuts):
move (V), rectangle and ellipse selection (M), lasso (L), magic wand with tolerance (W), brush (B)
and eraser (E) with size, hardness and opacity and smooth strokes, clone stamp (S, Alt-click to set
the source), crop with ratio presets (C), text (T) with font, size and color, eyedropper (I), and
fill (G). Selections show marching ants, can be feathered, inverted (Ctrl+Shift+I) and cleared.

History panel: every step listed by name; undo and redo (Ctrl+Z, Ctrl+Shift+Z) across all tools,
with at least 30 steps.

Export: flattened PNG or JPEG with a quality slider and a size preview; save the whole project
(layers, adjustments, names, blend modes) as a JSON file and open it again.

Layout: menu bar, tool column left, canvas center, panels right (layers, adjustments, history),
status bar with zoom, cursor position and pixel color.

Acceptance checklist:
- a Gaussian blur of radius 10 on the demo image finishes without freezing;
- hiding an adjustment layer restores the original look;
- filters respect the selection;
- a saved project reopens with all layers.

Deliver the one file `photo_lab_{{MODEL_ID}}_01.html`.
