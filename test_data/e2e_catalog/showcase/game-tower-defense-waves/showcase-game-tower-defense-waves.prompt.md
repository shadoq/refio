Build an original tower defense game in a single self-contained file (Canvas 2D, no external libraries, no image files: draw
everything in code). Invent your own theme, names and look; do not copy an existing game.

Maps: three maps.
Two have a fixed path; the third is an open field where enemies find their way with
A* or flow-field pathfinding around the towers the player places (mazing), and a tower may not be
placed if it would block every route.

Towers: five types with distinct roles (fast single target, splash, slow, chain lightning, long-range
sniper), each with targeting modes (first, last, strongest, closest), a range circle, and two
upgrade paths of three levels each, plus selling for part of the cost.

Enemies: at least ten types with different speed, health, armor and resistances (for example
flying units that ignore the maze, shielded, splitting on death, healers, fast swarms), and a boss
every tenth wave. At least 30 waves with a preview of the next wave, a call-next-wave-early bonus,
lives, money and score.

Feel: particle effects for hits and explosions, floating damage numbers, health bars, screen shake on
the boss, sound effects with the Web Audio API, game speed 1x, 2x and 3x, pause. Title screen, map
selection, game over and victory screens. Unlocked maps and best scores are saved to localStorage.

Deliver the one file `tower_defense_waves_{{MODEL_ID}}_01.html`.
