Build an original first-person dungeon game rendered with a raycaster, in a single
self-contained file (Canvas 2D, no external libraries, no image files: generate every texture and
sprite in code). Invent your own setting, characters and look; do not copy an existing game.

Goal: a short, complete game with atmosphere: textured corridors, doors, enemies that hunt the
player, and two levels with a beginning and an end.

Renderer:
1. Internal resolution 480x270 (or similar 16:9), scaled up with crisp pixels to fill the window.
2. Grid-based DDA raycasting per screen column with fisheye correction and correct side
   determination.
3. Wall textures 64x64 generated with code (at least four: stone bricks, wood planks, metal panels,
   mossy rock), with darker shading on one side and distance fog.
4. Floor and ceiling casting with their own textures.
5. Sprites (enemies, pickups, torches, barrels) as billboards scaled by distance, sorted back to
   front and clipped against a per-column depth buffer, with animation frames.
6. Doors that slide open over half a second when the player presses E, and close again later.
7. Light: torches brighten nearby walls; a muzzle flash briefly lights the scene.

Game:
- Movement: WASD with strafing, wall sliding collision with a small radius, mouse look with pointer
  lock (click to capture), arrow keys as an alternative, Shift to run.
- Weapon: a hand-drawn weapon sprite with bobbing and a firing animation; hitscan shooting along the
  view direction; ammo.
- Enemies: at least two types (for example a slow tough brute and a fast weak flyer) with states:
  idle, patrol, chase when they see the player (line of sight by raycast), attack in range, hurt
  flash, and death animation.
- Pickups: health, ammo, a key; a locked door that opens only with the key; an exit tile that ends
  the level.
- Levels: two maps of at least 24x24 tiles defined as arrays in the code, with different textures
  and enemy placement.
- Screens: title screen with controls, level intro, pause (Esc), game over with retry, victory after
  level two with stats (time, kills, secrets).

HUD: health, ammo, key icon, level name, a minimap in the corner showing explored tiles, the
player and the view cone, and FPS.

Sound: Web Audio effects for shots, hits, enemy alerts, doors and pickups, started after the first
click.

Acceptance checklist:
- walls are textured and undistorted;
- sprites hide correctly behind walls;
- enemies notice, chase and attack the player;
- the key opens its door and the exit loads the second level;
- 60 fps at the internal resolution.

Deliver the one file `raycaster_dungeon_{{MODEL_ID}}_01.html`.
