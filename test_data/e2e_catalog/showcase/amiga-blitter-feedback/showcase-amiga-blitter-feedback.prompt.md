Create a “blitter feedback” effect in one HTML file.
Use an offscreen buffer: each frame, copy the previous frame, apply a slight scale/rotate/translate, fade it,
then draw new primitives on top (sprites/lines).

Add a couple of feedback modes: zoom-in tunnel, swirl, and elastic wobble.
Controls: M cycles modes, F changes feedback fade.

Use file name "effect_blitter_feedback_{{MODEL_ID}}_01.html".
