Build an original arcade racing game with a pseudo-3D road in a single self-contained file
(Canvas 2D, no WebGL, no external libraries, no image files: draw the car, scenery and sprites in
code). Invent your own theme, names, characters and look; do not copy an existing game.

Renderer: the road is a list of segments projected to the screen with perspective; curves shift
the road sideways cumulatively, hills change segment heights, and segments are drawn back to front
with clipping against hills. Alternating rumble strips and lane markings show speed. Roadside
sprites (trees, signs, rocks, buildings) are scaled by depth. Tunnels, bridges and a parallax sky
and mountain background that scrolls with the curves.

Driving: speed, acceleration, braking, off-road slowdown, centrifugal force in curves, a drift with
a boost meter that fills while drifting and is spent with a button, and collisions with sprites and
cars that bounce the player. Eight AI opponents that follow racing lines, overtake and avoid each
other, with rubber-banding kept modest.

Content: five tracks with distinct themes (coast, desert, city at night, snowy pass, storm with rain
and lightning) built from track data in the code; three laps per race, position, lap times, a
minimap of the track shape, speedometer and countdown start. Engine sound whose pitch follows the
RPM and a simple soundtrack with the Web Audio API.

Modes: championship over five races with points, time trial with a ghost car replaying the best
lap, and practice. Records and the best-lap ghost are saved to localStorage. Keyboard, touch
buttons and gamepad controls. Title, pause and results screens.

Deliver the one file `pseudo3d_racer_{{MODEL_ID}}_01.html`.
