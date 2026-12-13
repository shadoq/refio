Build an original turn-based roguelike in a single self-contained file (Canvas, no external
libraries). Render with tiles drawn in code or with colored glyphs on a grid. Invent your own theme, names, characters and look; do not copy an existing game.

Dungeon: ten floors generated from a seed. Use at least two generators: rooms and corridors (binary
space partitioning or random placement with a minimum spanning tree of connections plus a few
loops) and cellular-automata caves, with connectivity guaranteed by a flood fill. Doors, stairs,
traps, secret doors, and special rooms (treasure, shrine, shop).

Vision: field of view by recursive or symmetric shadowcasting with a light radius; explored tiles
are remembered and drawn dimmed; monsters are only shown inside the field of view.

Turns: an energy or speed system so fast and slow creatures act at different rates. At least twelve
monster types with distinct behavior (melee, ranged, fleeing at low health, summoning, invisible,
splitting, stationary), moving with A* pathfinding toward what they see or last saw.

Character: health, attack, defense, experience and levels with a choice of one of three perks at
each level. Items: weapons and armor with stats, potions and scrolls with unidentified random names
per game that become known when used, wands with charges, food and hunger, gold. Inventory with
equip, use, drop, throw; the shop trades gold.

Interface: a side panel with stats and equipment, a scrolling message log with colors, a minimap,
hover or look mode that describes a tile, and key help. Keyboard controls (arrow keys, numpad and
vi keys) plus mouse click-to-move with auto-explore. A final boss on floor ten, a victory and a death
screen with the cause of death and a run summary, and a hall of fame in localStorage. Permadeath: the
game state is saved on each new floor and deleted on death.

Deliver the one file `roguelike_{{MODEL_ID}}_01.html`.
