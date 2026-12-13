Build an original vertical bullet-hell space shooter in a single self-contained file (Canvas or
WebGL, no external libraries, no image files: draw ships, bullets and effects in code). Invent your own theme, names, characters and look; do not copy an existing game.

Engine: a fixed-step game loop, object pools for bullets, enemies and particles so that at least
3000 bullets on screen keep 60 frames per second, and spatial hashing for collisions. Bullet
patterns are data-driven: a small pattern description (emitter count, angle step, speed, spin,
acceleration, delay, aimed or fixed) interpreted by one emitter system, so spirals, rings, aimed
bursts, waves and flower patterns come from data rather than hand-written loops.

Player: the ship moves smoothly; holding Shift enters focus mode (slower, shows the tiny hitbox).
Grazing bullets close by gives score and fills a bomb meter; a bomb clears bullets with a big effect.
Power-ups raise the weapon level (spread, homing missiles, laser), lives and bombs are shown.

Content: three stages with scrolling parallax star or nebula backgrounds, waves of at least six
enemy types entering along paths (Bezier curves), mid-bosses, and a final boss per stage with at least
three phases, each with its own patterns and a health bar. Score multiplier chains, a results screen
per stage, and difficulty levels that change pattern density.

Feel: particles, screen flash and shake on big hits, hit-stop on boss phase changes, sound effects
and an energetic generated soundtrack with the Web Audio API. Title screen, pause, game over,
continue, and a top-10 high score table saved in localStorage. Keyboard and gamepad. A debug overlay
(toggle F3) shows FPS, bullet count and pool usage.

Deliver the one file `bullet_hell_{{MODEL_ID}}_01.html`.
