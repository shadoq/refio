In one HTML file, create a zooming and rotating “picture” effect with shear.

Use a procedural image (e.g., gradient + noise + shapes) as a source bitmap.
Each frame: apply rotation+scale and then a per-scanline shear (x offset based on y and time).

Add motion blur via feedback and a retro scanline overlay.
Controls: K toggles shear strength, V toggles feedback blur.

Use file name "effect_zoom_rotate_shear_picture_{{MODEL_ID}}_01.html".
