# Test prompts

Prompts for testing models and the Refio agent: games, demoscene effects, websites, apps, machine learning visualizations, benchmark tasks and e2e scenarios. Almost all of them ask for a single HTML file. Every task writes its result to a file of its own, `task_name_{{MODEL_ID}}_01.html`: replace `{{MODEL_ID}}` with the model's identifier and `01` with the number of the attempt (`02`, `03`...), so that results do not overwrite each other.

Every prompt is in a code block, so it can be copied as a whole.

## Table of contents

1. [JavaScript games](#javascript-games) - 11
2. [2D demoscene effects (dat.gui)](#2d-demoscene-effects-datgui) - 27
3. [3D effects in JavaScript](#3d-effects-in-javascript) - 10
4. [Amiga demoscene - classic effects](#amiga-demoscene---classic-effects) - 32
5. [Demoscene - more effects](#demoscene---more-effects) - 12
6. [Demoscene - oldschool](#demoscene---oldschool) - 5
7. [Demoscene - GPU and shaders](#demoscene---gpu-and-shaders) - 5
8. [Demoscene - software rendering (hard for weak models)](#demoscene---software-rendering-hard-for-weak-models) - 5
9. [Single-file business websites](#single-file-business-websites) - 7
10. [Animations](#animations) - 2
11. [Multi-page website (Next.js)](#multi-page-website-nextjs) - 1
12. [Single-file websites](#single-file-websites) - 10
13. [Single-file web apps](#single-file-web-apps) - 10
14. [Neural networks - educational visualizations](#neural-networks---educational-visualizations) - 12
15. [Neural networks - extended variants with a more detailed interface description](#neural-networks---extended-variants-with-a-more-detailed-interface-description) - 10
16. [Benchmark: Games](#benchmark-games) - 15
17. [Benchmark: Simulations](#benchmark-simulations) - 6
18. [Benchmark: Demoscene and graphics](#benchmark-demoscene-and-graphics) - 4
19. [Benchmark: Single-file apps](#benchmark-single-file-apps) - 12
20. [Benchmark: Websites](#benchmark-websites) - 6
21. [Benchmark: Neural networks](#benchmark-neural-networks) - 2
22. [Benchmark: Other](#benchmark-other) - 4
23. [E2E: Platformer game](#e2e-platformer-game) - 1
24. [E2E: Browser games](#e2e-browser-games) - 10
25. [E2E: Browser apps](#e2e-browser-apps) - 10
26. [New prompts with a wow effect - various topics](#new-prompts-with-a-wow-effect---various-topics) - 16

## JavaScript games

### Snake (3 modes)

```text
Write a snake game in javascript, css, html in one file.
Build a classic Snake game on a 30x30 grid.

The snake moves continuously in one of four directions and grows when eating food.
If it hits a wall or itself, the game ends.

Implement keyboard controls for player movement.
Add a CPU-controlled snake mode that automatically searches for food.
Add the three game modes: human vs human, cpu vs human, cpu vs cpu.
Display the score during gameplay.
Include a start menu and game over screen.
Allow restarting the game with a keypress.

Use file name "snake_{{MODEL_ID}}_01.html"
```

### Snake (with a 3 CPU mode)

```text
Write a snake game in javascript, css, html in one file.
Build a classic Snake game on a 30x30 grid.

The snake moves continuously in one of four directions and grows when eating food.
If it hits a wall or itself, the game ends.

Implement keyboard controls for player movement.
Add a CPU-controlled snake mode that automatically searches for food.
Add the three game modes: human vs human, cpu vs human, cpu vs cpu, cpu vs cpu vs cpu (3 cpu players).
Display the score during gameplay.
Include a start menu and game over screen.
Allow restarting the game with a keypress.

Use file name "snake3cpu_{{MODEL_ID}}_01.html"
```

### Breakout

```text
Create breakout clone using javascript, css, html in one file.
Develop a Breakout-style arcade game with a paddle, a bouncing ball, and a wall of colored bricks.

The ball reflects off walls and bricks, breaking them on contact.
The player controls the paddle with the mouse or keyboard to keep the ball in play.
Losing all lives ends the game.

Add a score counter based on destroyed bricks.
Include basic sound effects for hits.
Show a "Game Over" screen with a restart option.
Bricks can be arranged in multiple levels or random patterns.

All production code in one file file name "breakout_classic_{{MODEL_ID}}_01.html".
```

### Pong with AI players

```text
Design Pong with AI players using javascript, css, html in one file.
Create a two-player Pong game with rectangular paddles and a ball bouncing between them.

The left paddle is controlled by the player, the right by a simple AI.
The ball bounces off the paddles and top/bottom screen edges.
A player scores when the opponent misses the ball.
Display each player's score on screen.
Add a start screen with a “Player vs AI” and “AI vs AI” mode.
Keep gameplay fast and smooth.
Include sound effects and restart functionality.

All production code in one file file name "pong_{{MODEL_ID}}_01.html".
```

### Tetris

```text
Develop simple Tetris using javascript, css, html in one file.
Implement a working Tetris clone with falling tetrominoes that players can rotate and move.

When a row is completely filled, it disappears and the player gains points.
The falling speed increases as the player progresses.

End the game when blocks reach the top of the screen.
Use a side panel to show the next piece and current score.
Allow pausing and resuming the game.
Design with a minimalistic interface and keyboard-only controls.
Include a title screen and restart option after game over.

All production code in one file name "tretis_{{MODEL_ID}}_01.html", do not generate tests files.
```

### Maze with a solver

```text
Make maze solver using javascript, css, html in one file.
Generate a random maze layout using a basic maze generation algorithm.

Visualize the maze as a grid with walls and paths.
Let the user choose between manual control or automatic solving using an algorithm like BFS or DFS.
Animate the solving process step-by-step for clarity.
Add start and end points clearly marked on the grid.

Show a summary screen with number of steps and time taken.
Provide a reset button to generate a new maze.
Use simple but readable graphics.

All production code in one file name "maze_{{MODEL_ID}}_01.html".
```

### Flappy Bird

```text
Build flappy bird using javascript, css, html in one file.
Clone the classic Flappy Bird game with vertically scrolling pipes and simple physics.

The player controls a bird that flaps upward when the spacebar is pressed.
The bird must navigate between pairs of pipes with a fixed gap.
Colliding with a pipe or the ground ends the game.

Include a score counter for each pipe passed.
Add a splash screen, game over screen, and the ability to restart.
Use smooth animations and background movement.
Optional: play background music or flapping sound.
Add the level selector with game difficulty, default is low bir down speed.

All production code in one file name "flappy_{{MODEL_ID}}_01.html".
```

### Minesweeper

```text
Implement minesweeper using javascript, css, html in one file.
Recreate the Minesweeper logic with three grid sizes: small, medium, and large.

Place a number of hidden mines randomly across the board.
The player left-clicks to uncover a cell and right-clicks to flag it as suspected mine.
Revealed cells show a number indicating nearby mines.
Hitting a mine ends the game with all mines revealed.
Win by flagging all mines without mistakes.
Include reset and difficulty selection.
Use basic icons or colors to represent numbers and flags.

All production code in one file name "minesweeper_classic_{{MODEL_ID}}_01.html".
```

### Platformer (5 levels)

```text
Create basic platformer using javascript, css, html in one file.
Build a side-scrolling platformer with character movement, gravity, and jumping mechanics.

The level should include solid platforms, empty space, and collectable items like coins.
The player moves left/right with arrow keys and jumps with spacebar.
Add a simple HUD showing collected items.
Introduce at least one enemy that moves back and forth.
Touching the enemy causes a reset or health reduction.
Design a win condition (e.g., collect all coins or reach the goal).
Include background music and tile-based level graphics.
Write a 5 levels and switch between level.

All production code in one file name "basic_platformer_{{MODEL_ID}}_01.html"
```

### Tower defense

```text
Make simple tower defense using javascript, css, html in one file.
Design a tower defense game with a fixed path where waves of enemies follow a route.

The player can place towers along the path edges to attack passing enemies.
Each tower has a range, fire rate, and damage.
Enemies reduce the player’s health when they reach the end.
Display remaining health, wave number, and currency for building.
Include basic upgrades like faster fire rate or increased damage.
Implement a "start next wave" button.
Use a grid or tile system for positioning towers.

All production code in one file name "tower_defenses_{{MODEL_ID}}_01.html".
```

### Memory

```text
Write memory match game using javascript, css, html in one file.
Create a simple memory game with a grid of face-down cards.

Clicking reveals a card; selecting two matching cards removes them from play.
Non-matching pairs are flipped back after a short delay.
The game ends when all pairs are matched.

Count and display the number of attempts.
Include a start and win screen.
Use colored shapes or icons for card faces.
Add a “reset” button to shuffle and replay.

All production code in one file name "memory_match_{{MODEL_ID}}_01.html".
```

## 2D demoscene effects (dat.gui)

### Raster Bars Effect

```text
Raster Bars Effect using javascript, css, html in one file.
Create colorful horizontal bars that scroll vertically or stay fixed at different screen heights.

Each bar should be a solid horizontal line of color, changing hues rapidly or smoothly.
The effect should simulate the look of hardware raster timing,
where the color register is changed during screen rendering.
Bars may wave, bounce, or remain static while cycling through colors.
Include multiple bar layers with different speeds or amplitudes.
Try to emulate phosphorescent color blending and soft CRT-style transitions.
The background should stay black or dark to enhance contrast.
Add sync with music tempo if applicable.
Vertical resolution and color fidelity should resemble a C64/Atari output.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file name "demo_raster_bars_{{MODEL_ID}}_01.html".
```

### Starfield Simulation (Parallax Stars)

```text
Starfield Simulation (Parallax Stars) using javascript, css, html in one file.
Simulate a field of stars moving towards the viewer, giving the illusion of depth and 3D space.

Place a set of white or slightly colored dots randomly on the screen.
Each star should move outward from the center or along a vector, growing brighter and larger as it approaches.
Use different layers of stars moving at different speeds to create a parallax effect.
Stars that leave the screen should be reset to the background at random positions.
Speed and density can be adjusted dynamically.
Optionally, respond to user input or simulate camera rotation.
Maintain a smooth, fluid framerate and fade effects if desired.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file file.
All production code in one file name "demo_parallax_stars_{{MODEL_ID}}_01.html".
```

### Plasma Effect (Color Cycling Grid)

```text
Plasma Effect (Color Cycling Grid) using javascript, css, html in one file.
Create a wavy, psychedelic background using sine wave blending and color cycling.

The screen should display a constantly moving, organic color pattern with flowing gradients.
Use a grid where each cell's color is determined by combining multiple sine functions of time and position
(e.g., sin(x), sin(y), sin(x+y), etc.).
Colors should transition smoothly in a repeating palette, ideally 256-color lookup table.
The motion should resemble liquid or fire-like movement, without sharp edges.
Add a subtle vertical or horizontal drift for realism.
Include an option to modify amplitude or frequency over time.
No fixed shapes or symmetry - the effect should be continuous and abstract.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file name "demo_plasma_simple_{{MODEL_ID}}_01.html".
```

### Scrolling Text with Sinus Curve

```text
Scrolling Text with Sinus Curve using javascript, css, html in one file with parameters controls gui.
Render a line of text that scrolls horizontally across the screen,
each character following a sine wave in the vertical direction.

The characters move from right to left in a smooth, continuous motion.
Use a monospaced retro pixel font.
The vertical sine movement should cause each letter to appear to wave up and down independently,
like riding a sine curve.
Loop the message infinitely and allow dynamic text updates.
Background can be black or include raster bars.
Ensure consistent speed and timing.
Optionally, include per-letter color cycling to match C64-style effects.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file name "demo_scroll_text_{{MODEL_ID}}_01.html".
```

### Checkerboard Zoomer (Zooming Grid)

```text
Checkerboard Zoomer (Zooming Grid).
Create a full-screen checkerboard pattern that appears to zoom in or out.

The checkerboard should consist of alternating black and white squares (or colored tiles).
The illusion of zoom is created by scaling the pattern - either with matrix transformation
or by redrawing the grid with changing size and spacing.
Optionally add rotation as the zoom occurs, either clockwise or counter-clockwise.
The effect should loop smoothly.
Use interpolation or pixel-snapping to keep tiles crisp.
You can simulate a vanishing point by keeping the center stable while zooming the outer tiles.
Include timing control for zoom speed.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file name "demo_checkerboard_zoomer_{{MODEL_ID}}_01.html".
```

### Wobbly Logo Distortion

```text
Wobbly Logo Distortion.
Display a bitmap logo or text that distorts in a sine or cosine wave pattern across the horizontal axis.

The entire image should appear to "wobble" smoothly as if it were underwater.
The wave can be horizontal only or applied in both axes for extra distortion.
The image should stay recognizable despite the warping.
Use alpha or background transparency for a clean visual.
Allow parameters for wave frequency, amplitude, and speed.
This can be implemented by remapping each scanline's horizontal offset.
Loop the effect infinitely and keep performance smooth.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file name "demo_wobble_{{MODEL_ID}}_01.html".
```

### Copper Bars with Dynamic Palette

```text
Copper Bars with Dynamic Palette.
Simulate "copper bars" by drawing multiple horizontal bars whose colors change according to a predefined palette gradient.

The bars should move smoothly up and down (or stay static) while their color segments shift in brightness and hue.
Use multiple overlapping bars with semi-transparent blending or hard edges.
Animate palette transitions - e.g., red to orange to yellow.
Create a glowing look with soft transitions between color stops.
Sync movement to a loop or soundtrack.
Keep bar edges sharp but flicker-free.
This effect is reminiscent of Amiga copper lists but achievable via CPU or GPU.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file name "demo_copper_bars_{{MODEL_ID}}_01.html".
```

### Pixel Fire (Procedural Flame)

```text
Pixel Fire (Procedural Flame).
Generate a vertically rising fire effect with flickering colors from red to yellow to white in TypeScript.

Use a grid of pixels that simulate fire motion using cellular automata or noise functions.
The base of the fire emits high intensity and the pixels gradually fade and scatter upward.
Add random horizontal shifts and decay to create a realistic flame effect.
Update the fire field every frame for continuous motion.
Use a fixed color palette and fade toward transparency at the top.
You can optionally burn text or shapes by increasing intensity in those areas.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file name "demo_pixel_fire_{{MODEL_ID}}_01.html".
```

### Tunnel Effect

```text
Tunnel Effect.
The tunnel effect is a classic visual from the 90s demoscene,
simulating an endless 3D tunnel that appears to zoom toward or away from the viewer.

The illusion of depth is achieved by mapping a repeating texture or pattern onto a virtual cylinder or vortex,
and then projecting it onto the 2D screen using mathematical transformations.
The tunnel's walls seem to flow past the viewer, often twisting or spiraling to enhance the dynamic,
immersive sensation of movement.
The center of the tunnel acts as a vanishing point, and the texture can animate in response to speed,
rotation, or user input, creating the impression of flying through space.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file name "demo_tunnel_{{MODEL_ID}}_01.html".
```

### Sine wave color

```text
Sine wave color.
Render an animated plasma tunnel where the colors transition smoothly through sinusoidal gradients,
creating a swirling, pulsating 3D-like surface.

The effect is generated by combining several sine and cosine functions per pixel and animating their parameters over time.
Add motion along the Z-axis (depth) and allow rotation on X/Y axes for extra dynamism.

Add the GUI to control all parameters, use a "dat.gui" library.
All production code in one file name "demo_sine_wave_{{MODEL_ID}}_01.html".
```

### Starfield Parallax

```text
Starfield Parallax.
Create a classic starfield effect-hundreds of white dots ("stars") move towards the viewer at varying speeds,
simulating depth via parallax.

Use multiple star layers for depth illusion.
As stars approach the center, increase their size and brightness,
and reset their position when they move off-screen.
Allow control over star count, speed, and color.

Add the GUI to control all parameters, use a "dat.gui" library.
All producion code in one file using javascript, css,
html file name "demo_starfield_parallax_{{MODEL_ID}}_01.html"
```

### Bump Mapping (Pseudo 3D Light)

```text
Bump Mapping (Pseudo 3D Light).
Display a static or slowly moving "bumpy" pattern (e.g., text, logo, or noise) with a simulated animated light source.

Each pixel calculates its brightness based on the height gradient of its neighbors, faking 3D lighting.
Animate the light direction for a dynamic effect.
GUI should allow changes to light direction, contrast, and background color.

Add the GUI to control all parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html file name "demo_bump_mapping_{{MODEL_ID}}_01.html"
```

### Vector Balls (Dot Tunnel)

```text
Vector Balls (Dot Tunnel).
Render multiple colored circles ("balls") arranged in a spiraling or helical tunnel formation,
animating smoothly to create a sense of 3D movement.

The tunnel shape can dynamically morph (wave, twist), and colors shift along a gradient.

Add the GUI to control all parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html file name "demo_vector_balls_{{MODEL_ID}}_01.html"
```

### Scrolling Checkerboard

```text
Scrolling Checkerboard.
Display a classic checkerboard pattern that scrolls smoothly in any direction.

Add a perspective transformation (tilted "floor") to simulate a 3D scene with vanishing points.
The animation tests tiling, perspective projection, and smooth animation.

Add the GUI to control all parameters, use a "dat.gui" library.
All producion code in one file using javascript, css,
html file name "demo_scroll_checkerboard_{{MODEL_ID}}_01.html"
```

### Twister Bar

```text
Twister Bar.
Animate a vertical "twister"-a bar made from thin color segments that bends side to side in a sine wave.

The whole bar rotates around its vertical axis, with segment colors smoothly shifting over time.

Add the GUI to control all parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
File name "demo_twister_bar_{{MODEL_ID}}_01.html".
```

### Water Ripple Distortion

```text
Water Ripple Distortion.
Apply a dynamic "water ripple" distortion to a background (solid color, gradient, or image).

Offset pixel positions using two perpendicular sine waves, animated over time,
to create flowing, intersecting ripples.
Controls for depth, frequency, and water color via GUI.

Add the GUI to control all parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
File name "demo_water_ripple_{{MODEL_ID}}_01.html".
```

### Dot Matrix (Digi Tunnel)

```text
Dot Matrix (Digi Tunnel).
Create a digital tunnel made of small circles (dot matrix) forming a 3D "flight through tunnel" effect.

Dots change size, brightness, and color as they move toward or away from the viewer.
Tunnel shape and color gradients are configurable.
GUI for dot count, speed, and color mode.

Add the GUI to control all parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
File name "demo_dot_matrix_{{MODEL_ID}}_01.html".
```

### Vector Grid Warp

```text
Vector Grid Warp.
Draw a grid of points connected by thin lines on an HTML `<canvas>`.

The entire mesh is dynamically warped using a mathematical function,
such as a sinusoidal wave or attraction/repulsion source.
Lines undulate smoothly to simulate real-time space deformation.
Provide a GUI to change grid resolution, deformation type, and animation speed.

Add the GUI to control all parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
File name "demo_vector_grid_{{MODEL_ID}}_01.html".
```

### Rotating Wireframe Cube

```text
Rotating Wireframe Cube.
Render a classic 3D wireframe cube using only lines.

The cube rotates on one or more axes, with all 3D-to-2D projection handled in JavaScript.
GUI controls allow changing rotation speed, cube color, and axis of rotation.
Use HTML `<canvas>` for drawing, CSS for positioning, and JavaScript for matrix math,
3D transformation, and animation.

Add the GUI to control all parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
File name "demo_rotating_wireframe_{{MODEL_ID}}_01.html".
```

### Polygon Morphing

```text
Polygon Morphing.
Draw a polygon (e.g., pentagon, hexagon) on `<canvas>` and animate its vertices
so the shape morphs smoothly into another polygon.

Each vertex interpolates between its starting and target positions,
with morphing looping or triggered via GUI.
GUI also lets you select polygon types, morph speed, and number of vertices.
JavaScript manages interpolation, CSS handles controls and layout.

Add the GUI to control all effect parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
File name "demo_polygon_morphing_{{MODEL_ID}}_01.html".
```

### Vector Logo (Bezier Curve Animation)

```text
Vector Logo (Bezier Curve Animation).
Render a logo or text made from Bézier curves or vector lines.

Animate the logo by "drawing" each segment in sequence or by dynamically distorting segments (wave, stretch, bounce).
Use either `<canvas>` or inline `<svg>` for vector paths, CSS for GUI and effects,
and JavaScript to control drawing order, animation speed, and path morphing.

Add the GUI to control all effect parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
File name "demo_vector_logo_{{MODEL_ID}}_01.html".
```

### Rotating Vector Starfield

```text
Rotating Vector Starfield.
Draw many thin lines radiating from a single point, forming a "vector star."

Animate the entire star rotating around its center;
ray lengths and counts may also oscillate (e.g., via sine wave).
Color each ray with a gradient that shifts over time.
GUI for number of rays, rotation speed, and blur.

Add the GUI to control all effect parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
File name "demo_rotating_vector_starfield_{{MODEL_ID}}_01.html".
```

### Classic Shadebobs (Additive Circles)

```text
Classic Shadebobs (Additive Circles).Render multiple soft,
semi-transparent circles (“bobs”) moving smoothly over a black background using HTML `<canvas>`.

Each bob is drawn with a radial gradient from a bright center fading to full transparency,
and their colors are added (additive blending) where they overlap, creating glowing color mixes.
Bobs follow sinusoidal or circular paths with independently adjustable speed, size, and color.
The GUI lets you set the number of bobs, size, speed, and color palette.

Add the GUI to control all effect parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
Use filename "demo_shadebobs_classic_{{MODEL_ID}}_01.html"
```

### Shadebobs Trails (Motion Blur)

```text
Shadebobs Trails (Motion Blur).
Create moving shadebobs as in the classic effect,
but add motion blur trails by blending each frame with a slight transparency over the previous one.

This results in smooth glowing streaks following the bobs’ movement.
The GUI allows control over trail length (fade amount), number of bobs, and bob speed.

Add the GUI to control all effect param
eters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
Use filename "demo_shadebobs_blur_{{MODEL_ID}}_01.html".
```

### Monochrome Shadebobs (Single Hue)

```text
Monochrome Shadebobs (Single Hue).
Implement classic shadebobs but restricted to shades of a single color (e.g., blue or green),
blending by intensity rather than hue.

Each bob’s brightness is added where they overlap.
GUI lets you pick the base hue and intensity, as well as bob count and size.

Add the GUI to control all effect parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
Use filename "demo_single_hue_boobs_{{MODEL_ID}}_01.html"
```

### Multi-Layered Shadebobs (Depth Layers)

```text
Multi-Layered Shadebobs (Depth Layers).
Draw two or more layers of shadebobs, each with different sizes, speeds, and blending.

Bobs move on the screen.
The background layer moves slower and is larger and dimmer; the foreground is faster and more intense.
Layers interact visually but not physically.
The GUI allows adjustment of number of layers, bob count per layer, and individual color/size/speed per layer.

Use HTML, CSS, JS in one file.
Add the GUI to control all effect parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
Use filename "demo_shadebobs_depth_layers_{{MODEL_ID}}_01.html"
```

### Shadebobs Masked by Text (Text Mask)

```text
Shadebobs Masked by Text (Text Mask).
Animate shadebobs, but their visible area is masked to only show inside a text shape (“HELLO”, “DEMO”, etc.).

Bobs move normally but are only visible where the text is drawn.
GUI lets you change the mask text and font, as well as bob parameters.
Use `<canvas>` 2D API with `globalCompositeOperation` to implement masking.

Add the GUI to control all effect parameters, use a "dat.gui" library.
All producion code in one file using javascript, css, html.
Use filename "demo_shadebobs_text_mask_{{MODEL_ID}}_01.html"
```

## 3D effects in JavaScript

### Gouraud Shading Demo

```text
Gouraud Shading Demo.

Write a Gouraud shading demo in javascript, css, html in one file.
Render a rotating 3D cube using the HTML5 canvas.
Implement vertex-based lighting so that each vertex of the cube has a calculated color,
and colors are smoothly interpolated across each face (Gouraud shading).

Allow the user to change the rotation speed and the light direction with keyboard controls.
Display the cube’s current rotation angles and the light vector on the screen.

Add the GUI to control all effect parameters, camera position, light and object position, etc,
use a "dat.gui" library.
All producion code in one file using javascript, css, html.
Use file name "3d-gouraud_{{MODEL_ID}}_01.html".
```

### Phong Shading Demo

```text
Phong Shading Demo.

Write a Phong shading demo in javascript, css, html in one file.
Render a 3D sphere that rotates continuously on the HTML5 canvas.
Implement per-pixel lighting (Phong shading), so specular highlights move smoothly as the object rotates.

Let the user change material shininess and light direction with UI sliders.
Display the light position and current shininess value.
Add the GUI to control effect, select object, lights, etc use a "dat.gui" library.
All producion code in one file using javascript, css, html.
Include start/stop rotation controls.

Use file name "3d-phong_{{MODEL_ID}}_01.html".
```

### Fractal Box (Mandelbox) 3D Renderer

```text
Fractal Box (Mandelbox) 3D Renderer.

Write a Mandelbox fractal 3D renderer in javascript, css, html in one file.
Use raymarching to display a 3D Mandelbox fractal on the canvas.
Allow the user to rotate the fractal in 3D using mouse drag, and zoom in/out with the scroll wheel.
Provide UI sliders for fractal parameters such as scale and iterations.
Display current camera coordinates and Mandelbox settings on the screen.

Add GUI to setup all efect parameters use a "dat.gui" library.
All producion code in one file using javascript, css, html.
Use file name "3d-fractal_box_{{MODEL_ID}}_01.html".
```

### Raymarching Distance Field Demo

```text
Raymarching Distance Field Demo.

Write a distance field raymarching demo in javascript, css, html in one file.
Render a scene consisting of a sphere and a torus using signed distance functions and raymarching in a canvas.
Allow the user to move the camera around the scene with WASD keys and mouse drag.
Include basic lighting and soft shadows.
Display the current camera position and frame render time.

Add GUI to setup all efect parameters and select diffirent raymarching object, diffrent textures,
object and camera position, object size and types use a "dat.gui" library.
Use file name "3d-raymarch_{{MODEL_ID}}_01.html".
```

### Voxel Cube Engine

```text
Voxel Cube Engine.

Write a simple voxel cube engine in javascript, css, html in one file.
Render a 3D grid of colored cubes (“voxels”) using isometric projection.
Allow the user to add or remove voxels by clicking on the grid.
Let the user rotate the view with keyboard arrows.
Show the number of voxels present in the scene.

Add GUI to setup all efect parameters and use a "dat.gui" library .
Use file name "3d-voxels_{{MODEL_ID}}_01.html".
```

### 3D Rotating Object (Wireframe/Flat/Gouraud Modes)

```text
3D Rotating Object (Wireframe/Flat/Gouraud Modes).

Write a 3D object viewer in javascript, css, html in one file.
Render a wireframe 3D model (e.g., teapot or icosahedron) on canvas.

Allow the user to switch between wireframe, flat shaded, and Gouraud shaded modes with a button.
Enable object rotation with mouse drag and reset with double-click.
Display the current shading mode.
Add GUI to setup all efect parameters.

Use file name "3d-viewer_{{MODEL_ID}}_01.html".
```

### 3D Mirror Reflection Demo

```text
3D Mirror Reflection Demo.

Write a 3D mirror reflection demo in javascript, css, html in one file.
Render a simple 3D scene with a plane acting as a mirror and a few colored spheres.
The mirror should reflect the spheres and the environment realistically.

Allow the user to move the camera with mouse drag.
Show the camera’s position and reflection calculations on the screen.

Add GUI to setup all efect parameters and use a "dat.gui" library.
Use file name "3d-mirror_{{MODEL_ID}}_01.html".
```

### Lightmapping & Shadows

```text
Lightmapping & Shadows.

Write a dynamic lightmapping and shadow demo in javascript, css, html in one file.
Render a 3D scene with several boxes and one moving light source.

Calculate and display dynamic shadows on the ground in real time as the light moves.
Allow the user to control light position with keyboard keys.
Show the current light position and shadow rendering time.

Add GUI to setup all efect parameters and use a "dat.gui" library.
Use file name "3d-lightmap_{{MODEL_ID}}_01.html".
```

### Procedural 3D Shape Morphing

```text
Procedural 3D Shape Morphing.

Write a procedural 3D shape morphing demo in javascript, css, html in one file.
Render a 3D object that smoothly morphs between a cube, a sphere,
and a torus using interpolation of vertex positions.

Animate the morphing loop automatically,
but allow the user to pause/resume and choose morph targets from a menu.
Display the current morph state and time.

Add GUI to setup all efect parameters and use a "dat.gui" library.
Use file name "3d-morph_{{MODEL_ID}}_01.html".
```

### 3D scene editor with objects and lights

```text
The application enables interactive creation and editing of simple 3D scenes directly in the web browser.

The user can add various types of 3D objects, such as cubes, spheres, and tori,
which appear in the scene and can be individually configured.
Each object can be translated, rotated, and scaled,
and assigned a material with a selected texture or color from predefined options.
The application also allows dynamic addition of different types of lights-such as point
and directional lights-with adjustable parameters including position, intensity, and color.
There is an option to enable or disable shadows cast by objects onto a simple ground plane,
as well as to adjust shadow quality.
A control panel (GUI) lets the user manage the list of objects and lights, select items for editing,
and modify their properties in real time.
All changes are immediately reflected in the 3D view.
The application supports scene reset and displays basic statistics such as the number of objects and lights.
Everything runs within a single web page, requires no installation or backend,
and is operated entirely from the browser.
Add GUI to setup all efect parameters and.

All producion code in one file using javascript, css, html.
Use file name "3d-editor_{{MODEL_ID}}_01.html".
```

## Amiga demoscene - classic effects

Classic effects of Amiga 500 demos. Inspiration: [Commodore Amiga 500 Best Demo Effects](https://www.youtube.com/watch?v=G3HUp7LH5ig).

### Copper bitmap zoomer

```text
Create a realtime demoscene-style “copper bitmap zoomer” in one HTML file (HTML/CSS/JS).

Render a pixel-art bitmap (procedurally generated or embedded as a small palette image)
and continuously zoom it in/out with smooth subpixel motion.
Simulate Amiga “copper” by applying per-scanline horizontal offsets and color/palette tweaks
(scanline table updated each frame).
Add optional rotation wobble, easing, and a HUD showing FPS and current zoom.
Use Canvas 2D, no external assets.
Include controls: Space toggles scanline warp, ArrowUp/ArrowDown changes zoom speed.

Use file name "effect_copper_bitmap_zoomer_{{MODEL_ID}}_01.html".
```

### Gouraud shaded cube

```text
Build a realtime Gouraud-shaded rotating cube in a single HTML file using Canvas 2D (no WebGL).

Implement a minimal 3D pipeline: vertices, rotation matrices, perspective projection, backface culling.
Split faces into triangles and do per-vertex lighting (Lambert) then rasterize triangles
with color interpolation (Gouraud shading).

Add a moving light source, wireframe toggle (W), and pause (P).
Display FPS.

Use file name "effect_gouraud_shaded_cube_{{MODEL_ID}}_01.html".
```

### Text zoomer

File: `effect_text_zoomer_{{MODEL_ID}}_01.html`

```text
Create a classic demoscene “text zoomer” in one HTML file.
Use a bitmap-font (procedurally generated pixel font) and animate lines of text that zoom toward the camera,
overshoot, and ease out, with optional rotation and sine-wave wobble.

Add scanlines, slight chromatic offset, and a palette-based look.
Include a small text editor panel (toggle with E) to change the message live.

Use file name "effect_text_zoomer_{{MODEL_ID}}_01.html".
```

### Vector dancers (2D/3D stick-figure vectors)

File: `effect_vector_dancers_{{MODEL_ID}}_01.html`

```text
Create a “vector dancers” demoscene effect in one HTML file.
Represent dancers as animated line/segment rigs (bones + joints) in 3D, project to 2D,
and draw crisp vector lines with glow.

Sync simple choreography to a built-in time-beat function (no audio required): stepping, arm waves, spins.
Add multiple dancers with different phase offsets and camera sweeps.
Controls: 1/2 changes dancer count, C toggles camera auto-rotate.

Use file name "effect_vector_dancers_{{MODEL_ID}}_01.html".
```

### Texture-mapped x-axis rotated cube (Copper-style slice mapping)

File: `effect_texture_mapped_xaxis_cube_{{MODEL_ID}}_01.html`

```text
Implement a texture-mapped cube that rotates mainly around the X axis,
using a “slice / span” style mapper reminiscent of Amiga copper tricks.

Use Canvas 2D and render the cube by drawing many thin horizontal strips
(scanline slices) sampling from a procedural texture.
Add shading, perspective, and an optional copper-like per-scanline color shift.
Controls: S toggles slice thickness, L toggles lighting.

Use file name "effect_texture_mapped_xaxis_cube_{{MODEL_ID}}_01.html".
```

### Copper twister thing

File: `effect_copper_twister_{{MODEL_ID}}_01.html`

```text
Create a classic “twister” effect in one HTML file: a vertical ribbon/tube that twists over time.

Render it as per-scanline horizontal spans (like copper bars),
where each scanline computes an X offset and width based on sine waves,
plus a color gradient across the ribbon.
Add specular highlight and depth cue (darker when “behind”).
Controls: T toggles tube vs ribbon mode, G toggles gradient styles.

Use file name "effect_copper_twister_{{MODEL_ID}}_01.html".
```

### 3D vectors (generic 3D wire objects)

File: `effect_3d_vectors_{{MODEL_ID}}_01.html`

```text
Create a realtime 3D vector-object show in one HTML file.
Implement a minimal 3D engine (matrices, projection,
z-sort for line segments) and cycle through multiple wire models (cube, torus knot approximation,
logo-like polyline, sphere lat/long).

Add camera fly-through, line glow, and a starfield background.
Controls: N switches model, B toggles starfield.

Use file name "effect_3d_vectors_{{MODEL_ID}}_01.html".
```

### Shaded bouncing sphere object

File: `effect_shaded_bouncing_sphere_{{MODEL_ID}}_01.html`

```text
Build a shaded bouncing sphere in one HTML file using Canvas 2D.
Render the sphere with per-pixel shading (fake Phong/Lambert) and a moving highlight.

Animate it bouncing with squash/stretch and a shadow blob on the floor plane.
Add a simple environment reflection band and subtle dithering for a retro look.
Controls: H toggles highlight intensity, D toggles dithering.

Use file name "effect_shaded_bouncing_sphere_{{MODEL_ID}}_01.html".
```

### Blitter feedback (feedback trail / framebuffer echo)

File: `effect_blitter_feedback_{{MODEL_ID}}_01.html`

```text
Create a “blitter feedback” effect in one HTML file.
Use an offscreen buffer: each frame, copy the previous frame, apply a slight scale/rotate/translate, fade it,
then draw new primitives on top (sprites/lines).

Add a couple of feedback modes: zoom-in tunnel, swirl, and elastic wobble.
Controls: M cycles modes, F changes feedback fade.

Use file name "effect_blitter_feedback_{{MODEL_ID}}_01.html".
```

### Copper RGB plasma

File: `effect_copper_rgb_plasma_{{MODEL_ID}}_01.html`

```text
Create an RGB plasma in one HTML file.
Compute plasma values from multiple sine fields (x/y/time) and map to RGB with smooth palette cycling.

Add a “copper” flavor by optionally rendering per-scanline palettes (slightly different RGB mapping per y).
Include 2-3 palette presets and a smooth crossfade between them.
Controls: P cycles palettes, C toggles per-scanline palette mode.

Use file name "effect_copper_rgb_plasma_{{MODEL_ID}}_01.html".
```

### Vector tunnel

File: `effect_vector_tunnel_{{MODEL_ID}}_01.html`

```text
Build a “vector tunnel” in one HTML file.
Render concentric rings or squares in 3D space along Z, project to 2D,
and animate forward motion to simulate flying through a tunnel.

Add camera roll and pulsing line thickness.
Optional: overlay a scrolling message.
Controls: R toggles rings vs squares, O toggles roll.

Use file name "effect_vector_tunnel_{{MODEL_ID}}_01.html".
```

### Texture mapped logo

File: `effect_texture_mapped_logo_{{MODEL_ID}}_01.html`

```text
Create a texture-mapped logo effect in one HTML file.
Generate a procedural “logo” mask (vector path or pixel mask),
then map a moving texture through it (plasma/noise/stripes) with perspective skew and wobble.

Add shine sweep and subtle shadow to give depth.
Controls: X toggles texture type, S toggles shine.

Use file name "effect_texture_mapped_logo_{{MODEL_ID}}_01.html".
```

### Zooming + rotating picture with shear (Blitter + Copper vibe)

File: `effect_zoom_rotate_shear_picture_{{MODEL_ID}}_01.html`

```text
In one HTML file, create a zooming and rotating “picture” effect with shear.

Use a procedural image (e.g., gradient + noise + shapes) as a source bitmap.
Each frame: apply rotation+scale and then a per-scanline shear (x offset based on y and time).

Add motion blur via feedback and a retro scanline overlay.
Controls: K toggles shear strength, V toggles feedback blur.

Use file name "effect_zoom_rotate_shear_picture_{{MODEL_ID}}_01.html".
```

### 1-bitplane c2p zoom rotator

File: `effect_1bitplane_c2p_zoom_rotator_{{MODEL_ID}}_01.html`

```text
Create a 1-bitplane “c2p zoom rotator” in one HTML file.
Simulate chunky-to-planar by rendering to a 1-bit (black/white) buffer with dithering,
then upscale it with rotation+zoom.

Add classic high-contrast patterns,
and a mode that shows the “planar” buffer as separate bitplanes for debugging (even if simulated).
Controls: D toggles dithering pattern, B toggles bitplane debug view.

Use file name "effect_1bitplane_c2p_zoom_rotator_{{MODEL_ID}}_01.html".
```

### Zooming 3D square field (nice Copper-like scanlines)

File: `effect_zooming_3d_square_field_{{MODEL_ID}}_01.html`

```text
Create a zooming 3D square field in one HTML file:
a grid of squares in 3D space moving toward the camera with perspective,
with a copper-like per-scanline gradient that shifts over time.
Add camera bob, depth fog, and occasional “wave” deformations across the grid.
Controls: W toggles wave, G toggles gradient styles.
Use file name "effect_zooming_3d_square_field_{{MODEL_ID}}_01.html".
```

### Bitmap 3D zooming cinema scene (pseudo-3D)

File: `effect_bitmap_3d_cinema_zoom_{{MODEL_ID}}_01.html`

```text
In one HTML file, create a “bitmap 3D zooming cinema scene” illusion:
a corridor/cinema-like environment made from textured quads (floor, ceiling, back wall) using a software texture mapper.

Use procedural textures and animate a smooth zoom/dolly forward with slight camera shake.
Add vignette and film-grain.
Controls: 1/2 changes speed, V toggles vignette/grain.

Use file name "effect_bitmap_3d_cinema_zoom_{{MODEL_ID}}_01.html".
```

### 102 x-axis texture mapped cubes

File: `effect_102_xaxis_texture_cubes_{{MODEL_ID}}_01.html`

```text
Create 102 small texture-mapped cubes rotating mainly around the X axis in one HTML file.
Use a lightweight software renderer: project vertices,
draw cubes as textured quads via scanline strips or affine mapping.

Optimize enough to keep stable FPS (batching, precomputed sin/cos tables).
Add camera fly-through and a cube count slider (up to 200).
Controls: +/- changes count, O toggles optimization debug overlay.

Use file name "effect_102_xaxis_texture_cubes_{{MODEL_ID}}_01.html".
```

### c2p texture mapped sphere

File: `effect_c2p_texture_mapped_sphere_{{MODEL_ID}}_01.html`

```text
Build a texture-mapped rotating sphere in one HTML file.
Use sphere UV mapping and render with scanline spans, sampling a procedural texture.

Simulate “c2p” by rendering to a chunky buffer then converting to a palettized look (limited colors + dithering).
Add shading based on a light vector.
Controls: U toggles texture type, P toggles palette size (8/16/32).

Use file name "effect_c2p_texture_mapped_sphere_{{MODEL_ID}}_01.html".
```

### Rotating dot landscape

File: `effect_rotating_dot_landscape_{{MODEL_ID}}_01.html`

```text
Create a rotating dot landscape in one HTML file.
Generate a heightmap (procedural noise) and render it as a field of dots/particles in 3D with perspective.

Animate camera orbit and gentle waves in the heightmap.
Add distance-based dot size and fog.
Controls: D toggles dots vs small lines, H toggles height exaggeration.

Use file name "effect_rotating_dot_landscape_{{MODEL_ID}}_01.html".
```

### Colour cycling plasma

File: `effect_colour_cycling_plasma_{{MODEL_ID}}_01.html`

```text
Create a classic palette-cycling plasma in one HTML file.
Compute a plasma scalar field, map it through a 256-color palette,
and animate by cycling the palette indices (not recomputing colors each time) to mimic oldschool color cycling.

Add palette editor controls and a “rainbow” + “fire” palette preset.
Controls: P cycles presets, Left/Right adjusts cycle speed.

Use file name "effect_colour_cycling_plasma_{{MODEL_ID}}_01.html".
```

### 102 x-axis texture mapped credits

File: `effect_102_xaxis_texture_credits_{{MODEL_ID}}_01.html`

```text
In one HTML file, create a “102 x-axis texture mapped credits” effect:
multiple textured panels/cards (up to 102) rotating around X while scrolling credits text appears mapped onto them.

Use procedural textures and render panels via scanline slices.
Add perspective and depth sorting.
Controls: +/- changes panel count, T toggles text style (bitmap vs vector).

Use file name "effect_102_xaxis_texture_credits_{{MODEL_ID}}_01.html".
```

### RGB plasma (Angels / Copper Master style)

File: `effect_rgb_plasma_master_{{MODEL_ID}}_01.html`

```text
Create a high-quality RGB plasma in one HTML file with multiple layered sine fields, smooth gradients,
and optional metaball-like warping.

Add a “copper master” mode: per-scanline color modulation and subtle banding like hardware color registers.
Include FPS and a quality slider (pixel size 1-4).
Controls: Q cycles quality, C toggles copper master mode.

Use file name "effect_rgb_plasma_master_{{MODEL_ID}}_01.html".
```

### Texture mapped floor/ceiling

File: `effect_texture_mapped_floor_ceiling_{{MODEL_ID}}_01.html`

```text
Build a floor/ceiling texture-mapping effect in one HTML file (like a simple raycaster plane mapper).

Render a horizon, then map a repeating texture onto floor and ceiling using perspective-correct stepping
(or a fast approximation).
Add camera turns, bobbing, and a logo sprite in the center.
Controls: A/D turn, W/S move, M toggles mip/blur approximation.

Use file name "effect_texture_mapped_floor_ceiling_{{MODEL_ID}}_01.html".
```

### 102 Copper x-axis bitmap logo bounce/stretch

File: `effect_102_copper_logo_bounce_stretch_{{MODEL_ID}}_01.html`

```text
Create a bitmap logo bounce/stretch effect in one HTML file.
Draw a procedural “logo” bitmap and animate it with squash/stretch, bounce easing,
and per-scanline horizontal stretching (copper-bar style).

Add count mode up to 102 logos tiled across the screen with phase offsets.
Controls: +/- changes logo count, B toggles bounce intensity.

Use file name "effect_102_copper_logo_bounce_stretch_{{MODEL_ID}}_01.html".
```

### Copper zooming tunnel

File: `effect_copper_zooming_tunnel_{{MODEL_ID}}_01.html`

```text
Create a copper-style zooming tunnel in one HTML file.
Render a tunnel by drawing many rings/rectangles that scale toward the viewer,
but color and horizontal offsets are controlled per scanline from sine tables.

Add a palette gradient and optional texture bands.
Controls: Z toggles ring shapes, S toggles scanline offset strength.

Use file name "effect_copper_zooming_tunnel_{{MODEL_ID}}_01.html".
```

### Transparent 3D vector

File: `effect_transparent_3d_vector_{{MODEL_ID}}_01.html`

```text
In one HTML file, create “transparent” 3D vector objects:
draw multiple layers of wireframes with alpha blending and depth-based fading to simulate translucency.

Use additive glow lines and rotating camera.
Include at least 3 models and crossfade between them.
Controls: N switches model, A toggles additive vs alpha blend.

Use file name "effect_transparent_3d_vector_{{MODEL_ID}}_01.html".
```

### Filled 3D city

File: `effect_filled_3d_city_{{MODEL_ID}}_01.html`

```text
Create a filled 3D cityscape in one HTML file using a simple software rasterizer.

Procedurally generate buildings on a grid with varying heights and colors;
render as solid faces (triangles/quads) with flat shading and a moving sun direction.
Add camera flyover and fog.
Controls: R regenerates city, F toggles fog.

Use file name "effect_filled_3d_city_{{MODEL_ID}}_01.html".
```

### Zooming plasma

File: `effect_zooming_plasma_{{MODEL_ID}}_01.html`

```text
Create a zooming plasma in one HTML file.
Compute a plasma field, then apply a zoom/rotate transform to the sampling coordinates each frame to
create a “plasma zoomer” feel.

Add palette cycling and a feedback blur mode.
Controls: V toggles feedback, P cycles palettes, +/- adjusts zoom speed.

Use file name "effect_zooming_plasma_{{MODEL_ID}}_01.html".
```

### Line tunnel

File: `effect_line_tunnel_{{MODEL_ID}}_01.html`

```text
Build a “line tunnel” in one HTML file: a tunnel made from many line segments forming rotating frames along Z.

Animate forward motion, camera roll, and pulsating radius.
Add a starfield and occasional lightning flashes.
Controls: L toggles lightning, O toggles roll.

Use file name "effect_line_tunnel_{{MODEL_ID}}_01.html".
```

### Dot tunnel

File: `effect_dot_tunnel_{{MODEL_ID}}_01.html`

```text
Create a dot tunnel effect in one HTML file.
Place dots on circular rings along Z, project to 2D, animate traveling forward.

Add depth-based dot size and brightness, plus a color gradient that cycles.
Controls: C toggles color mode, D toggles dot size scaling.

Use file name "effect_dot_tunnel_{{MODEL_ID}}_01.html".
```

### Dot landscape

File: `effect_dot_landscape_{{MODEL_ID}}_01.html`

```text
In one HTML file, create a dot landscape similar to a 3D heightfield made of particles.

Use procedural noise heightmap, render dots in perspective, animate camera pan and wave motion.
Add a horizon gradient and optional grid lines.
Controls: G toggles grid overlay, N regenerates noise seed.

Use file name "effect_dot_landscape_{{MODEL_ID}}_01.html".
```

### Copper zooming tiles

File: `effect_copper_zooming_tiles_{{MODEL_ID}}_01.html`

```text
Create copper-style zooming tiles in one HTML file.
Render a tiled pattern (procedural checker/ornament) that zooms and rotates
while each scanline can shift the sampling X coordinate (shear) and adjust palette bands,
simulating copper registers.

Add a mode with multiple tile layers at different speeds (parallax).
Controls: P toggles parallax, S toggles scanline shear.

Use file name "effect_copper_zooming_tiles_{{MODEL_ID}}_01.html".
```

## Demoscene - more effects

The demoscene classics (Amiga, PC, oldschool and modern shaders). The effects are chosen to test math, the rendering pipeline, feedback loops, procedural generation and time synchronization.

### Kefrens bars

File: `effect_kefrens_bars_{{MODEL_ID}}_01.html`

```text
Create a classic demoscene "Kefrens bars" effect in one HTML file using HTML/CSS/JavaScript only.

Render multiple horizontal bars moving with sine-based motion across the screen.
Each bar should use smooth gradients and simulate retro hardware color cycling.
Implement layered sine offsets for X position and thickness modulation.

Add palette switching and motion speed control.
Include scanline overlay and FPS counter.
Use Canvas 2D.

Use file name "effect_kefrens_bars_{{MODEL_ID}}_01.html".
```

### Starfield hyperspace

File: `effect_starfield_hyperspace_{{MODEL_ID}}_01.html`

```text
Create a classic demoscene hyperspace starfield in one HTML file.
Generate thousands of stars in 3D space moving toward the camera with perspective projection.

Stars should accelerate into hyperspace mode and stretch into lines during fast movement.
Include depth-based brightness and trail effects.
Add camera wobble and auto speed modulation.
Controls: Space toggles hyperspace mode.
Use Canvas rendering only.

Use file name "effect_starfield_hyperspace_{{MODEL_ID}}_01.html".
```

### Rotozoomer

File: `effect_rotozoomer_{{MODEL_ID}}_01.html`

```text
Implement a realtime rotozoomer in one HTML file.
Use a procedural texture and render it with simultaneous rotation and zoom using affine texture sampling.

Optimize for performance by precomputing sin/cos tables.
Include multiple texture modes (checkerboard, plasma, noise).
Add palette cycling and pixelation toggle for retro look.

Use Canvas 2D and no external libraries.
Use file name "effect_rotozoomer_{{MODEL_ID}}_01.html".
```

### Tunnel texture mapper (classic demo tunnel)

File: `effect_classic_texture_tunnel_{{MODEL_ID}}_01.html`

```text
Create a classic demoscene texture tunnel in one HTML file.
Map a repeating texture into a polar coordinate tunnel illusion.

Animate forward motion through the tunnel using UV coordinate manipulation.
Include dynamic lighting and palette cycling.
Provide at least two procedural textures.
Add subtle distortion waves.

Use file name "effect_classic_texture_tunnel_{{MODEL_ID}}_01.html".
```

### Metaballs / blob effect

File: `effect_metaballs_blob_{{MODEL_ID}}_01.html`

```text
Create a realtime metaballs effect in one HTML file.
Generate multiple moving blobs that merge visually using scalar field thresholding.

Render using marching squares or pixel-based field evaluation.
Include smooth shading and palette gradient.
Add adjustable blob count and speed controls.
Use Canvas rendering.

Use file name "effect_metaballs_blob_{{MODEL_ID}}_01.html".
```

### Fire effect (palette fire)

File: `effect_palette_fire_{{MODEL_ID}}_01.html`

```text
Create a classic demoscene fire effect using palette cycling in one HTML file.
Implement a heat buffer simulation where each frame propagates upward with cooling and randomness.

Map heat values to a predefined palette (fire gradient).
Include retro dithering and optional wind effect.
Controls for intensity and turbulence.

Use file name "effect_palette_fire_{{MODEL_ID}}_01.html".
```

### Scroller with sine wave (scrolltext)

File: `effect_sine_scrolltext_{{MODEL_ID}}_01.html`

```text
Create a demoscene scrolltext in one HTML file.
Render pixel-font text scrolling horizontally while moving vertically along a sine wave path.

Add shadow and glow effects.
Include configurable text speed and wave amplitude.
Provide simple input to change the text dynamically.
Add retro raster bars behind text.

Use file name "effect_sine_scrolltext_{{MODEL_ID}}_01.html".
```

### Plasma tunnel

File: `effect_plasma_tunnel_{{MODEL_ID}}_01.html`

```text
Create a plasma tunnel effect in one HTML file combining plasma shading with radial tunnel mapping.

Use multiple sine functions for color and depth illusion.
Add camera rotation and zoom oscillation.
Include palette cycling and glow effect.
Use Canvas rendering only.

Use file name "effect_plasma_tunnel_{{MODEL_ID}}_01.html".
```

### Raymarching distance field (modern demo effect)

File: `effect_raymarching_sdf_{{MODEL_ID}}_01.html`

```text
Create a realtime raymarching demo effect in one HTML file using Canvas or WebGL (prefer Canvas if possible).

Implement a simple signed distance field scene (sphere, torus, plane) with lighting and shadows.
Animate camera movement.

Include fog and reflective surface option.
Provide debug overlay showing iteration count.

Use file name "effect_raymarching_sdf_{{MODEL_ID}}_01.html".
```

### Procedural voxel landscape

File: `effect_voxel_landscape_{{MODEL_ID}}_01.html`

```text
Create a procedural voxel landscape in one HTML file inspired by classic demoscene terrain effects.

Use heightmap rendering with perspective scaling to simulate flying over terrain.
Include color bands for altitude, fog, and camera movement.
Provide multiple terrain generation modes (noise variants).

Use file name "effect_voxel_landscape_{{MODEL_ID}}_01.html".
```

### Lissajous particle attractor

File: `effect_lissajous_particles_{{MODEL_ID}}_01.html`

```text
Create a demoscene particle effect based on Lissajous curves in one HTML file.
Render thousands of particles following parametric paths with fading trails.

Add color gradients and additive blending look.
Include speed and complexity controls.
Show FPS counter.

Use file name "effect_lissajous_particles_{{MODEL_ID}}_01.html".
```

### Feedback kaleidoscope

File: `effect_feedback_kaleidoscope_{{MODEL_ID}}_01.html`

```text
Create a feedback kaleidoscope effect in one HTML file.
Each frame should transform the previous frame using rotation, scaling,
and mirror symmetry to create fractal-like visuals.

Overlay procedural shapes each frame.
Add symmetry mode switching and color cycling.
Use Canvas rendering only.

Use file name "effect_feedback_kaleidoscope_{{MODEL_ID}}_01.html".
```

## Demoscene - oldschool

Old techniques: they test algorithmic thinking and optimization for the CPU, and reasoning under hardware limits.

### Copper rasterbars

File: `effect_copper_rasterbars_{{MODEL_ID}}_01.html`

```text
Create a classic Amiga-style copper rasterbars effect in one HTML file.
Render horizontal color bands whose colors change per scanline using sine functions.

Simulate hardware raster timing by computing color per y-line.
Include palette cycling, soft gradients, and overlapping bars.

Add scanline CRT overlay.
Controls: change sine frequency and palette.

Use file name "effect_copper_rasterbars_{{MODEL_ID}}_01.html".
```

### Bitplane renderer simulation

File: `effect_bitplane_renderer_{{MODEL_ID}}_01.html`

```text
Create a simulated planar bitplane graphics system in one HTML file.
Render graphics by combining multiple bitplanes (binary layers) into final pixel colors using palette lookup.

Provide visualization of individual bitplanes and final output.
Include animated shapes rendered through planar conversion.

Use file name "effect_bitplane_renderer_{{MODEL_ID}}_01.html".
```

### HAM mode (Hold-And-Modify simulation)

File: `effect_ham_mode_simulation_{{MODEL_ID}}_01.html`

```text
Simulate Amiga HAM mode rendering in one HTML file.
Generate an image where each pixel may modify only one color channel relative to previous pixel.

Visualize encoding artifacts intentionally.
Provide procedural source image.
Include debug overlay showing encoding decisions.

Use file name "effect_ham_mode_simulation_{{MODEL_ID}}_01.html".
```

### Dual playfield parallax

File: `effect_dual_playfield_parallax_{{MODEL_ID}}_01.html`

```text
Create a dual playfield scrolling effect inspired by Amiga hardware in one HTML file.
Render two independently scrolling layers with different speeds and color palettes.
Include transparency and raster color changes.
Use file name "effect_dual_playfield_parallax_{{MODEL_ID}}_01.html".
```

### Software sprite multiplexer

File: `effect_sprite_multiplexer_{{MODEL_ID}}_01.html`

```text
Simulate hardware sprite multiplexing in one HTML file.
Render many sprites using limited virtual hardware slots reused vertically per scanline.

Show debug visualization of slot reuse.
Include bouncing sprites and color cycling.

Use file name "effect_sprite_multiplexer_{{MODEL_ID}}_01.html".
```

## Demoscene - GPU and shaders

Fractal raymarching, distance fields, Shadertoy-style effects. They test mathematical intuition and spatial thinking.

### Mandelbox raymarch

File: `effect_mandelbox_raymarch_{{MODEL_ID}}_01.html`

```text
Create a realtime raymarched Mandelbox fractal in one HTML file.
Implement signed distance field raymarching with dynamic camera movement.

Include lighting, fog, and soft shadows.
Provide performance quality toggle.

Use file name "effect_mandelbox_raymarch_{{MODEL_ID}}_01.html".
```

### Infinite kaleidoscopic shader

File: `effect_infinite_kaleidoscope_{{MODEL_ID}}_01.html`

```text
Create a kaleidoscopic shader effect in one HTML file using procedural UV transformations.
Apply mirror symmetry and radial repetition to generate infinite patterns.
Include palette cycling and animated noise overlay.
Use file name "effect_infinite_kaleidoscope_{{MODEL_ID}}_01.html".
```

### Volumetric light beams

File: `effect_volumetric_beams_{{MODEL_ID}}_01.html`

```text
Create a volumetric light beam effect in one HTML file.
Simulate light shafts using layered alpha blending and radial gradients.

Animate light direction and particle dust.
Include bloom-like glow.

Use file name "effect_volumetric_beams_{{MODEL_ID}}_01.html".
```

### Signed distance tunnel

File: `effect_sdf_tunnel_{{MODEL_ID}}_01.html`

```text
Create a raymarched tunnel using signed distance fields in one HTML file.
Include repeating geometry using modular space repetition.

Animate forward camera motion.
Add neon lighting and reflections.

Use file name "effect_sdf_tunnel_{{MODEL_ID}}_01.html".
```

### Reaction diffusion pattern

File: `effect_reaction_diffusion_{{MODEL_ID}}_01.html`

```text
Create a Gray-Scott reaction diffusion simulation in one HTML file.
Use pixel-based simulation updating each frame.
Include palette mapping and interactive parameter sliders.
Use file name "effect_reaction_diffusion_{{MODEL_ID}}_01.html".
```

## Demoscene - software rendering (hard for weak models)

Software rasterizer, affine versus perspective-correct mapping, triangle filling. The low level of the graphics pipeline, where most models hallucinate.

### Software triangle rasterizer

File: `effect_triangle_rasterizer_{{MODEL_ID}}_01.html`

```text
Implement a software triangle rasterizer in one HTML file.
Support filled triangles using barycentric coordinates.

Include depth buffer and simple shading.
Render rotating 3D object.
Provide wireframe toggle and debug overlay.

Use file name "effect_triangle_rasterizer_{{MODEL_ID}}_01.html".
```

### Perspective correct texture mapping

File: `effect_perspective_texture_mapping_{{MODEL_ID}}_01.html`

```text
Create perspective-correct texture mapping in one HTML file.
Render a textured quad rotating in 3D space.

Implement perspective interpolation instead of affine mapping.
Include comparison mode showing affine vs perspective.

Use file name "effect_perspective_texture_mapping_{{MODEL_ID}}_01.html".
```

### Scanline polygon filler

File: `effect_scanline_polygon_fill_{{MODEL_ID}}_01.html`

```text
Create a scanline polygon fill renderer in one HTML file.
Implement edge tables and active edge list algorithm.

Render animated polygons with shading.
Include debug view of scanline processing.

Use file name "effect_scanline_polygon_fill_{{MODEL_ID}}_01.html".
```

### Mode7 floor renderer

File: `effect_mode7_floor_{{MODEL_ID}}_01.html`

```text
Create a Mode7-style floor renderer in one HTML file.
Map texture onto ground plane using perspective projection.

Animate camera movement.
Include rotation and scaling.
Provide grid debug overlay.

Use file name "effect_mode7_floor_{{MODEL_ID}}_01.html".
```

### Software z-buffer renderer

File: `effect_software_zbuffer_{{MODEL_ID}}_01.html`

```text
Create a software 3D renderer with z-buffer in one HTML file.
Render multiple overlapping objects and resolve depth properly.

Include rotating cubes and camera controls.
Add debug visualization of depth buffer.

Use file name "effect_software_zbuffer_{{MODEL_ID}}_01.html".
```

## Single-file business websites

### Cafe "Pod Bukiem"

```text
Create a modern website for the café “Pod Bukiem,” independently choosing the layout, sections,
tone of communication, CTAs, and sales-oriented narrative.

The site must be in Polish and present the café’s offer (menu, promotions, reservations, catering/events,
location, and hours) while conveying the venue’s unique atmosphere.
Design both desktop and mobile-first versions in line with the latest UX/UI, performance, SEO,
and accessibility best practices (WCAG 2.2 AA), with persuasive microcopy.
Include sticky navigation, a hero section with value and USP, social proof (reviews/ratings), a gallery,
“About Us” section, FAQ, and a footer with schema.org structured data.

Deliver clean, production-ready HTML/CSS/JS code (no frameworks) in a single file named site-cafe_kasztan_{{MODEL_ID}}_01.html,
with Open Graph meta tags, favicons, analytics, semantic markup, aria-labels,
and a Lighthouse score ≥ 90 for Performance/SEO/Accessibility/Best Practices.
All producion code in one file using javascript, css, html.
Use file name "site-cafe_kasztan_{{MODEL_ID}}_01.html".
```

### Real estate agency "Urban Nest Realty"

```text
Create a modern website for “Urban Nest Realty,” independently choosing the layout, sections,
tone of communication, CTAs, and professional sales narrative.

The site must be in English and showcase the agency’s offer (property listings, virtual tours,
market insights, mortgage advice, contact details) while highlighting trust and expertise.
Design for desktop and mobile-first using the latest UX/UI, performance, SEO,
and accessibility best practices (WCAG 2.2 AA), with persuasive real estate microcopy.
Include sticky navigation, a hero section with value proposition and USP, featured listings with filters,
testimonials, “About Us” section, FAQ, and a footer with schema.org structured data.

Deliver clean, production-ready HTML/CSS/JS code (no frameworks) in a single file named site-urban_{{MODEL_ID}}_01.html,
with Open Graph meta tags, favicons, analytics, semantic markup, aria-labels, and Lighthouse score ≥ 90.
All producion code in one file using javascript, css, html.
Use file name "site-urban_{{MODEL_ID}}_01.html".
```

### Gym "Pulse Fitness"

```text
Local Gym & Fitness Studio.
Create a modern website for “Pulse Fitness,” independently choosing the layout, sections,
tone of communication, CTAs, and motivational narrative.

The site must be in English and present the gym’s offer (membership plans, training programs,
personal training, class schedules, and location) while conveying energy and community spirit.
Design desktop and mobile-first versions according to the latest UX/UI, performance, SEO,
and accessibility best practices (WCAG 2.2 AA), with persuasive fitness-oriented microcopy.
Include sticky navigation, a hero section with core benefits and USP, testimonials, photo/video gallery,
“Meet the Trainers” section, FAQ, and a footer with schema.org structured data.

Deliver clean, production-ready HTML/CSS/JS code (no frameworks) in a single file, with Open Graph meta tags,
favicons, analytics, semantic markup, aria-labels, and Lighthouse score ≥ 90.
All producion code in one file using javascript, css, html.
Use file name "site-local-gym_{{MODEL_ID}}_01.html".
```

### Jewelry store "Luna Gems"

```text
Handmade Jewelry E-commerce Store.
Create a modern e-commerce website for “Luna Gems,” independently choosing the layout, sections,
tone of communication, CTAs, and product-focused narrative.

The site must be in English and present the brand’s products (necklaces, earrings, rings), story,
and values while encouraging online purchases.
Design both desktop and mobile-first versions according to UX/UI, performance, SEO,
and accessibility best practices (WCAG 2.2 AA), with persuasive microcopy optimized for conversions.
Include sticky navigation, a hero with featured products, product catalog with filters, customer reviews,
“Our Story” section, FAQ, secure checkout, and a footer with schema.org structured data.

Deliver clean, production-ready HTML/CSS/JS code
(no frameworks) in a single file named **site-handmade-jewelry_{{MODEL_ID}}_01.html**,
with Open Graph meta tags, favicons, analytics, semantic markup, aria-labels, and Lighthouse score ≥ 90.
```

### Photographer portfolio "Evan Brooks"

```text
Personal Portfolio for a Photographer.
Create a modern portfolio website for photographer “Evan Brooks,” independently choosing the layout, sections,
tone of communication, CTAs, and artistic narrative.

The site must be in English and showcase the photographer’s work (portfolio galleries, project stories,
services, client testimonials) while reflecting a unique visual style.
Design desktop and mobile-first versions according to the latest UX/UI, performance, SEO,
and accessibility best practices (WCAG 2.2 AA), with creative and persuasive microcopy.
Include sticky navigation, hero with featured photos, portfolio grid with categories, “About Me” section,
service packages, contact form, and a footer with schema.org structured data.

Deliver clean, production-ready HTML/CSS/JS code
(no frameworks) in a single file named **site-portfolio_{{MODEL_ID}}_01.html**, with Open Graph meta tags,
favicons, analytics, semantic markup, aria-labels, and Lighthouse score ≥ 90.
```

### Foundation "Green Future Foundation"

```text
Nonprofit Organization Website.
Create a modern website for the nonprofit “Green Future Foundation,” independently choosing the layout,
sections, tone of communication, CTAs, and impact-driven narrative.

The site must be in English and present the organization’s mission, projects, volunteer opportunities,
donation options, and events while inspiring trust and participation.
Design for desktop and mobile-first following UX/UI, performance, SEO,
and accessibility best practices (WCAG 2.2 AA),
with persuasive microcopy to encourage donations and engagement.
Include sticky navigation, hero with mission statement and USP, impact stories, project gallery,
volunteer sign-up form, FAQ, and a footer with schema.org structured data.

Deliver clean, production-ready HTML/CSS/JS code
(no frameworks) in a single file named **site-nonprofit_{{MODEL_ID}}_01.html**, with Open Graph meta tags,
favicons, analytics, semantic markup, aria-labels, and Lighthouse score ≥ 90.
```

### Landing page of a data monitoring system

```text
Your task is to generate a new version of a minimalist landing page.
Below is a description of the page, its structure and the character of its copy.

**Goal of the page:**
Get the attention of small business owners and convince them to use a data monitoring system.
The page should be modern, simple and readable, based on black, white and red accents.

**Page layout:**
1. **Header** - logo with a red accent, simplified navigation (Features, Reviews, Demo).
   CTA as a button "See the demo".
2. **Hero (first screen)** - a large headline that stresses the benefits ("You have data.
   We give it meaning.").
   A short tagline, a strong CTA (e.g. "Start a free trial").
   Next to it a visualization of a simple panel with data and alerts.
3. **Features section** - three key benefits described in direct language,
   e.g. "One dashboard instead of a thousand files", "Notifications within a second", "Charts you understand".
   Each benefit with a number and an icon.
4. **Reviews section (social proof)** - short customer quotes (first name, type of business).
   Black background, white text and red accents.
5. **CTA section (repeated)** - a headline ("Start now"), a short description of the benefits ("14 days free.
   No card.
   Zero risk."), two buttons: a red CTA ("Create a free account") and a black outline ("Book a presentation").
6. **Footer** - copyright, links to the privacy policy and the terms of service.

**Visual style:**
- Minimalist, a lot of empty space.
- Colors: white (#fff), black (#000) and red (#E10600).
- Font: sans-serif, modern (e.g. Inter, Poppins).
- The CTA repeated in at least 2 places.

**Language and tone:**
- Direct, simple, understandable for the owner of a small business.
- Emphasis on saving time and ease of use.
- Avoid technical jargon.

**Example CTAs:**
- "Start a free trial"
- "Create a free account"
- "Book a presentation"

Based on this, generate a new version of the landing page in HTML (or in React/Tailwind),
keeping the minimalist design, the simple layout and the red accents.
HTML/CSS/JS must be in one file named **site-data_observer_{{MODEL_ID}}_01.html**
```

## Animations

### Knife slicing a cucumber

```text
Create a single-file HTML/CSS/JS animation.
Depict a realistic side-view scene of a stainless steel chef’s knife slicing through a fresh
cucumber on a wooden cutting board.

The knife should have a reflective metallic blade and a dark handle,
moving in a smooth downward and forward slicing motion.
As the blade cuts, the cucumber should separate into clean round slices with subtle interior texture and moisture highlights.
Include slight compression of the cucumber before each cut, gentle board contact,
and small visual cues like soft shadows and minor vibration to enhance realism.

Filename "anim_knife_{{MODEL_ID}}_01.html"
```

### Frogger-style game

```text
Create a single HTML/CSS/JS Canvas animation of a Frogger-style game.
Show a character (a circle or a simple sprite) at the bottom trying to reach the top.

Animate 4 horizontal lanes moving left/right at different speeds, with
cars/trucks of different sizes.
The character hops forward on its own, stops to avoid cars with close timing,
and goes on when it is safe.
Show "near miss" visual effects (screen shake, slow motion) when it barely avoids a car.
The character safely reaches the top, celebrates briefly with a particle effect,
and then starts again at the bottom, making a smooth loop.

Save the result in the file "anim_frogger_{{MODEL_ID}}_01.html"
```

## Multi-page website (Next.js)

### NEON FORGE - cyberpunk studio (Next.js + Tailwind)

```text
Create a production-ready, visually stunning website with a **cyberpunk product studio** theme.

GOAL
Build a single-page (optional /work/[slug]) website for a fictional studio:
**“NEON FORGE”** - design + engineering for ambitious startups.

TECH STACK (use exactly this unless something breaks)
- Next.js (latest stable) + TypeScript
- Tailwind CSS
- Framer Motion (scroll/entrance animations)
- next/image for optimized images
- No backend required (mock data in code)

DESIGN DIRECTION
- Cyberpunk minimal: near-black base, neon edge highlights,
  subtle scanlines/noise (very light), holographic gradients.
- Palette: #070A12 background, #EAF0FF text, accents: electric blue ↔ hot pink ↔ acid green.
- Typography: premium geometric headings + readable body.
- Micro-interactions: hover glow rings, slight tilt on cards, animated underline,
  shimmering borders, smooth section reveal.
- Responsive: mobile-first; looks excellent on iPhone + 4K desktop.
- Accessibility: contrast, focus states, keyboard nav, semantic headings, aria labels.
- Performance: keep animation lightweight, lazy-load imagery.

PAGES / SECTIONS
1) Sticky glass navbar: logo + anchors (Work, Process, Results, Pricing, Contact) + CTA “Book a Call”.
2) HERO
   - Headline: “Ship products that feel inevitable.”
   - Subtext: short pitch + credibility line (years, launches, etc. mock)
   - Primary CTA: “Start a Project”
   - Secondary CTA: “View Work”
   - Cinematic hero background + animated gradient overlay + subtle noise.
3) SELECTED WORK (grid of 6)
   - Each card: project name, industry tag, 1-line outcome, metric (“+32% conversion” mock)
   - Hover: shimmer, tilt, quick facts reveal
   - Click: modal or /work/[slug] (optional)
4) PROCESS (4 steps)
   - Discover → Design → Build → Launch
   - Animated progress line on scroll + step cards
5) RESULTS
   - Metrics grid (8) + mini case highlights (3)
6) PRICING (3 tiers + custom)
   - “Sprint / Product / Partner”
   - Feature list, “Best for” line, CTA
7) TESTIMONIALS
   - Carousel or stacked cards, include roles & companies (fictional)
8) CONTACT
   - Form fields: name, email, company, budget (select), timeline, message
   - Validate client-side; on submit show toast “Request received”
9) FOOTER
   - Minimal; links; “Image Credits” list

IMAGERY (IMPORTANT)
Use attractive photos **from the web** that are safe to use.
Prefer **Unsplash Source** (no API key).
- Use remote images (do NOT commit copyrighted assets).
- Configure Next.js to allow the remote image domains.
- Provide “Image Credits” in footer.
Use these remote image URLs:
- Hero: https://source.unsplash.com/featured/2400x1400?cyberpunk,city,night
- Work cards:
  1) https://source.unsplash.com/featured/1200x900?neon,interface
  2) https://source.unsplash.com/featured/1200x900?startup,team,night
  3) https://source.unsplash.com/featured/1200x900?ai,lab,lighting
  4) https://source.unsplash.com/featured/1200x900?product,design,dark
  5) https://source.unsplash.com/featured/1200x900?code,terminal,neon
  6) https://source.unsplash.com/featured/1200x900?futuristic,architecture

FEATURE POLISH (make it feel premium)
- Use two Google fonts (e.g., Space Grotesk + Inter).
- Add subtle animated gradient blob behind hero text.
- Thin animated conic-gradient borders for CTAs and key cards.
- Scroll-based section reveal (Framer Motion).
- Active section highlight in navbar while scrolling.
- Floating “Book a Call” button on mobile.
- SEO metadata (title, description, OpenGraph) + nice SVG favicon.

PROJECT STRUCTURE
- /app with layout, page, components folder
- components: Navbar, Hero, WorkGrid, Process, Results, Pricing, Testimonials, ContactForm, Footer
- data: work + testimonials + pricing (typed)
- utilities: classnames helper
- Tailwind config with custom colors, gradients, shadows

DELIVERABLES
1) Complete repo that runs:
   - npm install
   - npm run dev
   - npm run build
2) README.md with:
   - What it is
   - How to run
   - Image credits note
3) Ensure it looks “finished”: spacing, typography scale, consistent radii (rounded-2xl), shadows, transitions.

QUALITY BAR
This must look like a premium studio landing page (Apple-level polish). No template-y feel.

Now implement it end-to-end.
```

## Single-file websites

### AURORA LUXE TRAVEL - futuristic luxury travel

```text
Create a production-ready, visually stunning **single-file** website in ONE
`web_aurora_luxe_{{MODEL_ID}}_01.html` using only **HTML + CSS + Vanilla JS**.

GOAL
Build a single-page website for fictional brand:
**“AURORA LUXE TRAVEL”** - ultra-premium concierge trips.

TECH (STRICT)
- One file: web_aurora_luxe_{{MODEL_ID}}_01.html only
- Inline <style> and <script>
- No external JS/CSS libraries, no build tools
- Remote images only (Unsplash Source)
- Works by just opening the file in a browser

DESIGN DIRECTION
- Futuristic luxury: dark mode, glassmorphism, neon accents, animated gradients,
  premium typography (system fonts; emulate premium).
- Palette: near-black background, icy white text, cyan↔purple↔magenta accents, subtle gold highlights.
- Micro-interactions: hover lift, glow rings, animated borders, smooth section reveal,
  subtle parallax-like hero (CSS/JS).
- Responsive: mobile-first, looks excellent on iPhone + 4K desktop.
- Accessibility + performance + prefers-reduced-motion.

SECTIONS
1) Skip link + Sticky glass navbar (logo + anchors + CTA “Request Itinerary”).
2) HERO with:
   - Big headline “Beyond First Class.”
   - Subtext pitch
   - Primary CTA “Design My Trip”
   - Secondary CTA “Explore Destinations”
   - Hero background image + animated gradient overlay + subtle noise (CSS)
3) DESTINATIONS grid (6 cards):
   - name, region, vibe, “from €X,XXX”
   - hover shimmer + slight tilt + quick facts
   - click opens accessible modal with details (focus trap, ESC close)
4) SIGNATURE EXPERIENCES (3-5)
5) MEMBERSHIP TIERS (3)
6) TESTIMONIALS (carousel built in vanilla JS; keyboard accessible)
7) CONCIERGE FORM:
   - name, email, dates, travelers, interests chips, budget select, notes
   - client validation, inline errors, submit toast “Request received”
8) FOOTER with Image Credits

IMAGERY (USE EXACT URLS; if any fails, pick similar Unsplash Source)
Hero: https://source.unsplash.com/featured/2400x1400?luxury,travel
Cards:
1) https://source.unsplash.com/featured/1200x900?maldives,resort
2) https://source.unsplash.com/featured/1200x900?tokyo,night,skyline
3) https://source.unsplash.com/featured/1200x900?switzerland,alps,luxury
4) https://source.unsplash.com/featured/1200x900?dubai,luxury,hotel
5) https://source.unsplash.com/featured/1200x900?safari,lodge,luxury
6) https://source.unsplash.com/featured/1200x900?yacht,mediterranean

FEATURE POLISH (MUST)
- Section reveal on scroll (IntersectionObserver)
- Active section highlight in navbar while scrolling
- Floating CTA button on mobile
- Animated conic-gradient border around primary CTA + key cards
- Toast system (vanilla)
- Light “aurora blob” gradient behind hero text (CSS animation)
- SEO meta + OG + inline SVG favicon

DELIVERABLE
Return a single `web_aurora_luxe_{{MODEL_ID}}_01.html` file content only.

QUALITY BAR
Must look like a high-end luxury brand landing page.
No template feel.
No lorem ipsum except minimal.
```

### NEON FORGE - cyberpunk studio

```text
Create a production-ready **single-file** website in ONE `web_neon_{{MODEL_ID}}_01.html` using only HTML + CSS + Vanilla JS.

GOAL
Single-page site for **“NEON FORGE”** - design + engineering studio.

TECH (STRICT)
One web_neon_{{MODEL_ID}}_01.html; inline CSS/JS; no libs; remote Unsplash images; open-in-browser.

DESIGN DIRECTION
Cyberpunk minimal: near-black base, neon edges, subtle scanlines/noise, holographic gradients.
Micro: hover glow, tilt, animated underline, “terminal cursor” accent in headings.
A11y + perf + reduced motion.

SECTIONS
1) Skip link + Sticky glass navbar (Work, Process, Results, Pricing, Contact) + CTA “Book a Call”
2) Hero: “Ship products that feel inevitable.” + CTAs
3) Work (6 cards) with tags + outcome metrics; click opens modal with gallery (2 images)
4) Process (4 steps) with animated progress line on scroll
5) Results metrics grid (8)
6) Pricing (3 tiers + custom) with “Best for”
7) Testimonials carousel (JS)
8) Contact form (validation + toast)
9) Footer (social + image credits)

IMAGERY
Hero: https://source.unsplash.com/featured/2400x1400?cyberpunk,city,night
Work:
1) https://source.unsplash.com/featured/1200x900?neon,interface
2) https://source.unsplash.com/featured/1200x900?startup,team,night
3) https://source.unsplash.com/featured/1200x900?ai,lab,lighting
4) https://source.unsplash.com/featured/1200x900?product,design,dark
5) https://source.unsplash.com/featured/1200x900?code,terminal,neon
6) https://source.unsplash.com/featured/1200x900?futuristic,architecture

FEATURE POLISH
- Active section highlight
- IntersectionObserver reveals
- Mobile floating CTA
- Toast + modal focus trap
- SEO + OG + SVG favicon

DELIVERABLE
Single web_neon_{{MODEL_ID}}_01.html only.
```

### EMBER & OAK - coffee roastery (editorial + "steam")

```text
Create a production-ready single-file website in one `web_ember_oak_{{MODEL_ID}}_01.html` (HTML+CSS+Vanilla JS only).

GOAL
Single-page for **“EMBER & OAK”** - specialty coffee + subscription.

TECH (STRICT)
One file; inline CSS/JS; no libs; remote images; works offline except images.

DESIGN
Warm editorial: paper texture (CSS), serif headings, soft shadows, copper accents.
Add subtle “steam” animation near hero mug (CSS).

SECTIONS
Navbar + CTA “Subscribe”
Hero with CTAs + warm overlay
Best Sellers (6 product cards) with hover reveal (origin + tasting notes)
Roast Profiles tabs (Light/Medium/Dark) (JS)
5-step Roast Quiz (JS) => recommended product
Subscription tiers (3)
Brew Guides accordion
Reviews + rating summary
Newsletter form + toast
Footer + credits

IMAGERY
Hero: https://source.unsplash.com/featured/2400x1400?coffee,roastery
1) https://source.unsplash.com/featured/1200x900?coffee,beans
2) https://source.unsplash.com/featured/1200x900?espresso,shot
3) https://source.unsplash.com/featured/1200x900?pour-over,coffee
4) https://source.unsplash.com/featured/1200x900?latte,art
5) https://source.unsplash.com/featured/1200x900?coffee,roasting
6) https://source.unsplash.com/featured/1200x900?coffee,cafe,interior

FEATURE POLISH
Active nav highlight, scroll reveals, modal for product details, a11y forms, SEO+OG+favicon.
```

### LUMINA ARCHITECTS - portfolio gallery + filters + modal

```text
Create a production-ready single-file website in one `web_luma_architect_{{MODEL_ID}}_01.html` (HTML/CSS/Vanilla JS).

GOAL
Portfolio for **“LUMINA ARCHITECTS”** with gallery-first design.

TECH (STRICT)
One file; no libs; remote images; inline CSS/JS.

DESIGN
High-end gallery: strong grid, brutalist accents, lots of whitespace.
Hover zoom (subtle), animated captions.

SECTIONS
Navbar + CTA “Request Proposal”
Hero full-bleed + statement
Projects (8) masonry-like grid:
- filter chips: Residential/Commercial/Interior
- click opens accessible modal:
  - image gallery (left/right buttons + keyboard)
  - focus trap, ESC close
Philosophy manifesto
Services (6)
Awards timeline
Testimonials
Contact form with budget/timeline selects + validation + toast
Footer credits

IMAGERY
Hero: https://source.unsplash.com/featured/2400x1400?architecture,modern
Projects:
1) https://source.unsplash.com/featured/1200x900?concrete,architecture
2) https://source.unsplash.com/featured/1200x900?minimal,interior
3) https://source.unsplash.com/featured/1200x900?glass,building
4) https://source.unsplash.com/featured/1200x900?architecture,stairs
5) https://source.unsplash.com/featured/1200x900?wood,interior,modern
6) https://source.unsplash.com/featured/1200x900?museum,architecture
7) https://source.unsplash.com/featured/1200x900?villa,architecture
8) https://source.unsplash.com/featured/1200x900?architecture,night

FEATURE POLISH
Scroll reveal, active nav, reduced motion support, SEO+OG+favicon.
```

### STELLAR SOUND - hi-fi product page + "frequency wave"

```text
Create a production-ready single-file website in one `web_stellar_sound_{{MODEL_ID}}_01.html` using HTML+CSS+Vanilla JS only.

GOAL
Landing for **“STELLAR SOUND”** - audiophile headphones & speakers.

TECH (STRICT)
One file; no external libs; remote images; inline CSS/JS.

DESIGN
Dark premium: black base, silver text, subtle spectrum gradient accents.
Add animated “frequency wave” background (CSS or lightweight canvas in vanilla JS).

SECTIONS
Navbar + CTA “Preorder”
Hero with product spotlight + wave overlay
Product lineup (4) cards with key spec
Features (6)
Specs comparison table (responsive + accessible)
Reviews + rating breakdown
Warranty/Guarantee
Preorder form with validation + toast
Footer credits

IMAGERY
Hero: https://source.unsplash.com/featured/2400x1400?headphones,studio
1) https://source.unsplash.com/featured/1200x900?headphones,black
2) https://source.unsplash.com/featured/1200x900?speaker,modern
3) https://source.unsplash.com/featured/1200x900?audio,gear
4) https://source.unsplash.com/featured/1200x900?music,studio,lights

FEATURE POLISH
Active nav, reveals, conic CTA border, SEO/OG/favicon.
DELIVERABLE: one web_stellar_sound_{{MODEL_ID}}_01.html only.
```

### POLARIS HEALTH - trust-first clinic + great forms

```text
Create a production-ready single-file website in one `web_polaris_health_{{MODEL_ID}}_01.html` (HTML/CSS/Vanilla JS).

GOAL
Site for **“POLARIS HEALTH”** - concierge clinic.

TECH
One file; no libs; remote images; inline CSS/JS.

DESIGN
Bright, calm, trust-first. Glass cards, soft gradients, teal accents.
Minimal motion, reassuring.

SECTIONS
Navbar + CTA “Book Visit”
Hero + trust badges (mock)
Services (8)
Doctors (6) with modal profiles
Patient journey timeline (5)
Pricing packages (3)
Testimonials
Booking form:
- name/email/phone, preferred date, service, notes
- client validation, inline errors, toast + confirmation modal
Footer credits + legal placeholder

IMAGERY
Hero: https://source.unsplash.com/featured/2400x1400?clinic,modern
1) https://source.unsplash.com/featured/1200x900?doctor,portrait
2) https://source.unsplash.com/featured/1200x900?medical,team
3) https://source.unsplash.com/featured/1200x900?hospital,interior
4) https://source.unsplash.com/featured/1200x900?healthcare,consultation
5) https://source.unsplash.com/featured/1200x900?stethoscope,desk
6) https://source.unsplash.com/featured/1200x900?wellness,clinic

FEATURE POLISH
A11y-first forms, active nav, section reveals, SEO/OG/favicon.
DELIVERABLE: single web_polaris_health_{{MODEL_ID}}_01.html.
```

### NOVA FINANCE - fintech landing + animated phone mock

```text
Create a production-ready single-file website in one `web_nova_finance_{{MODEL_ID}}_01.html` using HTML/CSS/Vanilla JS only.

GOAL
Landing for **“NOVA FINANCE”** - personal finance autopilot.

TECH (STRICT)
One file; no libs; remote images; inline CSS/JS.

DESIGN
Clean + trustworthy. Optional theme toggle (light/dark).
Animated phone mock with rotating screens (CSS/JS).

SECTIONS
Navbar + CTA “Join Waitlist”
Hero + phone mock + CTAs
Features (6)
Security (badges)
How it works (3)
Pricing (3)
Testimonials carousel (JS)
Waitlist form (validation + consent checkbox + toast)
Footer credits

IMAGERY
Hero: https://source.unsplash.com/featured/2400x1400?finance,abstract
1) https://source.unsplash.com/featured/1200x900?mobile,app,ui
2) https://source.unsplash.com/featured/1200x900?chart,finance
3) https://source.unsplash.com/featured/1200x900?bank,modern

FEATURE POLISH
Active nav, scroll reveals, smooth transitions, SEO/OG/favicon.
DELIVERABLE: web_nova_finance_{{MODEL_ID}}_01.html only.
```

### GREENHIVE - zero-waste + impact calculator

```text
Create a production-ready single-file website in one `web_greenhive_{{MODEL_ID}}_01.html` (HTML/CSS/Vanilla JS only).

GOAL
Brand site for **“GREENHIVE”** - plastic-free essentials.

TECH
One file; no libs; remote images; inline CSS/JS.

DESIGN
Earthy premium: organic shapes, paper texture, calm motion.

SECTIONS
Navbar + CTA “Build a Bundle”
Hero + impact badges
Categories grid (6)
Bundles (3)
Impact calculator (JS):
- sliders: household size + usage frequency
- outputs: estimated plastic saved/month
How it’s made timeline
Reviews
Newsletter form + toast
Footer credits

IMAGERY
Hero: https://source.unsplash.com/featured/2400x1400?sustainable,products
1) https://source.unsplash.com/featured/1200x900?bamboo,brush
2) https://source.unsplash.com/featured/1200x900?reusable,bottle
3) https://source.unsplash.com/featured/1200x900?soap,bar
4) https://source.unsplash.com/featured/1200x900?eco,kitchen
5) https://source.unsplash.com/featured/1200x900?plants,minimal
6) https://source.unsplash.com/featured/1200x900?recycling,home

FEATURE POLISH
Active nav, reveals, floating CTA mobile, SEO/OG/favicon.
DELIVERABLE: web_greenhive_{{MODEL_ID}}_01.html only.
```

### SKYLINE FITNESS - schedule grid + filters + trial booking

```text
Create a production-ready single-file website in one `web_skyline_fitness_{{MODEL_ID}}_01.html` (HTML/CSS/Vanilla JS only).

GOAL
Landing for **“SKYLINE FITNESS”** - boutique gym.

TECH
One file; no libs; remote images; inline CSS/JS.

DESIGN
Energetic dark mode, bold type, gradients, punchy micro-interactions.

SECTIONS
Navbar + CTA “Book a Trial”
Hero + class highlights
Schedule:
- weekly grid with time slots
- filter chips (HIIT/Yoga/Strength)
- mobile agenda fallback
Trainers (6) modal bios
Membership tiers (3)
Testimonials
Trial form with goals chips + validation + toast
Footer credits

IMAGERY
Hero: https://source.unsplash.com/featured/2400x1400?gym,training
1) https://source.unsplash.com/featured/1200x900?fitness,coach
2) https://source.unsplash.com/featured/1200x900?workout,weights
3) https://source.unsplash.com/featured/1200x900?yoga,studio
4) https://source.unsplash.com/featured/1200x900?hiit,training
5) https://source.unsplash.com/featured/1200x900?gym,interior
6) https://source.unsplash.com/featured/1200x900?boxing,training

FEATURE POLISH
Active nav, floating CTA mobile, section reveals, SEO/OG/favicon.
DELIVERABLE: web_skyline_fitness_{{MODEL_ID}}_01.html only.
```

### ARTIFACT: MUSEUM NIGHT - event + .ics generator

```text
Create a production-ready single-file website in one `web_museum_night_{{MODEL_ID}}_01.html` (HTML/CSS/Vanilla JS only).

GOAL
Event landing for **“ARTIFACT: Museum Night”** - ticketed (no payment).

TECH
One file; no libs; remote images; inline CSS/JS.

DESIGN
Cinematic: dark velvet, spotlight gradients, serif headlines, gold accents sparingly.

SECTIONS
Navbar + CTA “Get Tickets”
Hero with date/time/place + CTAs
Program timeline (hour-by-hour)
Artists/Speakers (8) modal
Venue (SVG map mock + travel tips)
Ticket tiers (3) “select tier” opens modal checkout mock
FAQ accordion
Newsletter form + toast
Footer credits

SPECIAL FEATURE (MUST)
“Save to calendar” button generates downloadable .ics file (client-side JS) with correct date/time/location.

IMAGERY
Hero: https://source.unsplash.com/featured/2400x1400?museum,night
1) https://source.unsplash.com/featured/1200x900?gallery,art
2) https://source.unsplash.com/featured/1200x900?exhibition,lights
3) https://source.unsplash.com/featured/1200x900?sculpture,museum
4) https://source.unsplash.com/featured/1200x900?museum,crowd
5) https://source.unsplash.com/featured/1200x900?art,installation
6) https://source.unsplash.com/featured/1200x900?theater,stage

FEATURE POLISH
Active nav, reveals, accessible modals, SEO/OG/favicon.
DELIVERABLE: web_museum_night_{{MODEL_ID}}_01.html only.
```

## Single-file web apps

These apps are **single-file** too: one HTML page, but with an **internal router** (hash routing) and state in JS (optionally localStorage). Every app has a file of its own, `name_{{MODEL_ID}}_01.html`.

### TASK ATLAS - kanban+calendar+reports (hash router)

```text
Create a production-ready **single-file web app** in ONE `app_task_atlas_{{MODEL_ID}}_01.html` using only HTML + CSS + Vanilla JS.

GOAL
Build **“TASK ATLAS”** - tasks, kanban, calendar, reports - as a single-page app with hash routes:
#/dashboard, #/board, #/calendar, #/reports, #/settings (and #/login optional).

TECH (STRICT)
- One file: app_task_atlas_{{MODEL_ID}}_01.html only (inline CSS/JS)
- No external libs
- Use hash routing (location.hash) + simple view renderer
- Data is mock in JS; may persist via localStorage

DESIGN DIRECTION
Modern SaaS UI: clean layout, sidebar + topbar, light/dark toggle, consistent spacing.
A11y + perf + reduced motion support.

CORE UI
- App shell: sidebar nav (active highlight), topbar search, avatar menu (mock).
- Toast system, modal system (focus trap).

FEATURES (MUST)
1) Board (Kanban): Backlog/In Progress/Review/Done
   - Move tasks via accessible “Move to…” menu (drag optional)
   - Task modal: title, description, labels chips, assignee, due date, checklist
2) Calendar:
   - Month grid + agenda list
   - Create task from selected date
3) Reports:
   - Lightweight charts using pure CSS/JS (no libraries): bar chart + donut (SVG)
   - Insights cards computed from mock data
4) Settings:
   - Theme toggle
   - Reset demo data
   - Export/Import JSON (client-side)

DATA
- Seed 20 tasks, 6 labels, 4 assignees in JS
- Optional localStorage persistence with versioning

IMAGERY
Avatars can be initials; optional remote:
https://source.unsplash.com/featured/256x256?portrait

DELIVERABLE
Return only the single app_task_atlas_{{MODEL_ID}}_01.html content.

QUALITY BAR
Feels like a real SaaS product UI, coherent flows, no broken states.
```

### INVOICE PILOT - invoices + clients + print CSS

```text
Create a production-ready single-file web app in ONE `app_invoice_pilot_{{MODEL_ID}}_01.html` (HTML/CSS/Vanilla JS only).

GOAL
Build **“INVOICE PILOT”** - clients + invoices - as SPA with hash routes:
#/dashboard, #/clients, #/client/:id, #/invoices, #/invoice/new, #/invoice/:id, #/settings

TECH (STRICT)
One app_invoice_pilot_{{MODEL_ID}}_01.html; inline CSS/JS; no libs; hash routing; localStorage optional.

DESIGN
Accounting SaaS: tables, forms, clarity, excellent print layout.

FEATURES (MUST)
- Clients CRUD (name, email, address, tax id mock, notes)
- Invoice builder:
  - line items table (desc, qty, unit price, VAT rate, discount)
  - totals net/VAT/gross computed live
  - statuses Draft/Sent/Paid/Overdue (computed by due date)
- Invoice preview:
  - “Print / Save as PDF” button using window.print
  - dedicated @media print CSS for clean PDF-like layout
- Export/Import JSON
- Validation + inline errors + toasts + confirm dialogs

IMAGERY
Minimal. Logo as inline SVG. No external assets.

DELIVERABLE
Single app_invoice_pilot_{{MODEL_ID}}_01.html only. Must be fully usable.
```

### BUG SENTRY - issue tracker + bulk actions + timeline

```text
Create a production-ready single-file web app in ONE `app_bug_sentry_{{MODEL_ID}}_01.html` (HTML/CSS/Vanilla JS only).

GOAL
Build **“BUG SENTRY”** - issue tracker - SPA with routes:
#/issues, #/board, #/issue/:id, #/settings

TECH
One file; no libs; hash routing; localStorage optional.

FEATURES
- Issues table with filters + search + sorting
- Bulk select + bulk actions (status/assignee/label)
- Board lanes (New/Triaged/In Progress/QA/Done) with accessible move menu
- Issue detail with:
  - tabs (Details/Activity/Related)
  - activity timeline of events
  - markdown-like preview (basic: **bold**, `code`, lists)
- SLA badge computed from createdAt
- Toasts + empty states + skeletons

DELIVERABLE
Single app_bug_sentry_{{MODEL_ID}}_01.html.
```

### MEALCRAFT - planner + shopping list + print mode

```text
Create a production-ready single-file web app in ONE `app_mealcraft_{{MODEL_ID}}_01.html`.

GOAL
Build **“MEALCRAFT”** - recipes + weekly plan + shopping list - SPA routes:
#/plan, #/recipes, #/recipe/:id, #/shopping, #/settings

TECH
One file; no libs; hash routing; localStorage optional.

FEATURES
- Recipe editor (ingredients with qty/unit, steps, tags)
- Weekly plan grid (7 days × 3 meals) with add/move
- Shopping list aggregated from plan, grouped by category, checkbox “purchased”
- Pantry exclusions in settings
- Print mode for shopping list (@media print)

IMAGERY
Recipe covers via Unsplash Source:
https://source.unsplash.com/featured/1200x900?healthy,meal
https://source.unsplash.com/featured/1200x900?pasta,food
https://source.unsplash.com/featured/1200x900?salad,bowl
https://source.unsplash.com/featured/1200x900?breakfast,healthy

DELIVERABLE
Single app_mealcraft_{{MODEL_ID}}_01.html.
```

### FOCUS ROOM - pomodoro + tasks + stats (keyboard)

```text
Create a production-ready single-file web app in ONE `app_focus_room_{{MODEL_ID}}_01.html`.

GOAL
Build **“FOCUS ROOM”** - Pomodoro timer + tasks + stats - SPA routes:
#/timer, #/tasks, #/stats, #/settings

TECH
One file; no libs; hash routing optional (or tabs); localStorage optional.

FEATURES
- Timer with configurable intervals and cycles
- Keyboard shortcuts: Space start/pause, R reset
- Progress ring (SVG/CSS)
- Tasks with estimated pomodoros + completion
- Stats: 7-day focus minutes chart (SVG) + streak counter
- Reduced motion support

IMAGERY (optional subtle)
https://source.unsplash.com/featured/2400x1400?desk,night,workspace

DELIVERABLE
Single app_focus_room_{{MODEL_ID}}_01.html.
```

### STOCKBOARD - watchlist + deterministic series + alerts

```text
Create a production-ready single-file web app in ONE `app_stockboard_{{MODEL_ID}}_01.html`.

GOAL
Build **“STOCKBOARD”** - watchlist, asset view, alerts - SPA routes:
#/watchlist, #/asset/:symbol, #/alerts, #/settings

TECH
One file; no libs; hash routing; localStorage optional.

FEATURES
- Deterministic fake price generator from symbol string
- Watchlist table with sparkline (SVG)
- Asset chart with timeframe toggles (30d/90d/1y)
- Alerts (above/below threshold) simulated on interval + toast “Triggered”
- Export/Import JSON

IMAGERY (optional header)
https://source.unsplash.com/featured/2400x1400?finance,city,night

DELIVERABLE
Single app_stockboard_{{MODEL_ID}}_01.html.
```

### LEARNHUB - courses + lesson player mock + progress

```text
Create a production-ready single-file web app in ONE `app_learnhub_{{MODEL_ID}}_01.html`.

GOAL
Build **“LEARNHUB”** - course catalog + course + lesson - SPA routes:
#/courses, #/course/:id, #/lesson/:id, #/profile, #/settings

TECH
One file; no libs; hash routing; localStorage optional.

FEATURES
- Catalog search + filters
- Course detail with modules/lessons + progress
- Lesson page: player mock, notes panel, bookmark
- “Continue where you left off”
- Empty states + skeletons

IMAGERY
https://source.unsplash.com/featured/1200x900?coding,course
https://source.unsplash.com/featured/1200x900?design,course
https://source.unsplash.com/featured/1200x900?data,learning
https://source.unsplash.com/featured/1200x900?ai,education

DELIVERABLE
Single app_learnhub_{{MODEL_ID}}_01.html.
```

### EVENTOPS - check-in + schedule + CSV export

```text
Create a production-ready single-file web app in ONE `app_eventops_{{MODEL_ID}}_01.html`.

GOAL
Build **“EVENTOPS”** - attendee ops dashboard - SPA routes:
#/attendees, #/schedule, #/announcements, #/settings

TECH
One file; no libs; hash routing; localStorage optional.

FEATURES
- Attendees table with filters + bulk check-in
- Stats header (total/checked-in)
- Schedule timeline view
- Announcements feed + create
- Export attendees CSV (client-side)
- Toasts + confirmations

IMAGERY (optional)
https://source.unsplash.com/featured/2400x1400?conference,venue

DELIVERABLE
Single app_eventops_{{MODEL_ID}}_01.html.
```

### ASSET VAULT - file manager mock + inspector + activity log

```text
Create a production-ready single-file web app in ONE `app_asset_vault_{{MODEL_ID}}_01.html`.

GOAL
Build **“ASSET VAULT”** - folder tree, file list/grid, tags, preview, activity log - SPA routes:
#/files, #/tags, #/activity, #/settings

TECH
One file; no libs; hash routing; localStorage optional.

FEATURES
- Split-pane UI: folders / files / inspector
- Actions: create folder, rename, move (modal), tag, delete (confirm)
- Preview modal for images (remote)
- Activity log of actions
- Export/Import JSON

IMAGERY (as file previews)
https://source.unsplash.com/featured/1200x900?texture,abstract
https://source.unsplash.com/featured/1200x900?branding,minimal
https://source.unsplash.com/featured/1200x900?mountains,photo
https://source.unsplash.com/featured/1200x900?city,photo

DELIVERABLE
Single app_asset_vault_{{MODEL_ID}}_01.html.
```

### SUPPORT DESK LITE - inbox + ticket view + macros + analytics

````text
```
Create a production-ready single-file web app in ONE `app_support_desk_lite_{{MODEL_ID}}_01.html`.

GOAL
Build **“SUPPORT DESK LITE”** - support inbox UI - SPA routes:
#/inbox, #/ticket/:id, #/macros, #/analytics, #/settings

TECH
One file; no libs; hash routing; localStorage optional.

FEATURES
- Inbox list with statuses + SLA badges + filters
- Ticket detail split view: thread + reply composer
- Internal notes tab
- Macros CRUD and macro picker in composer
- “Send” simulates: toast + status update + timeline entry
- Analytics: KPIs + simple charts (SVG)
- Keyboard accessibility

IMAGERY
Avatar: https://source.unsplash.com/featured/256x256?portrait
Credits in Settings/About.

DELIVERABLE
Single app_support_desk_lite_{{MODEL_ID}}_01.html only.

---------------

Generate a highly detailed, single-file HTML/CSS/JS animation of a realistic man fluidly
and continuously juggling three balls (red, blue, and green) in an infinite loop.
Ensure the animation occupies the entire fullscreen viewport and utilizes advanced CSS keyframes
and JavaScript for smooth, physics-based motion without relying on any external assets.
All producion code in one file using javascript, css, html.
Use filename "anim_man_{{MODEL_ID}}_01.html"
````

## Neural networks - educational visualizations

### Simple 2D perceptron - the basics

```text
Write an interactive neural network visualization in javascript, css, html in one file.
Build a visual demo of a single-layer perceptron that classifies 2D points on a coordinate plane.
Show input points from two classes with different colors.
Display the perceptron as a neuron with weighted inputs, bias, and output.
Visualize the decision boundary line updating during training.
Add controls to start, pause, reset, and step through training one iteration at a time.
Show current weights, bias, learning rate, epoch number, and classification accuracy.
Allow the user to generate random datasets and switch between linearly separable and non-linearly separable data.
Animate how the weights change after each mistake.
Include short explanations in the UI describing what the perceptron is doing.
Add a small panel that explains why a single-layer perceptron cannot solve XOR.

Use this exact interface layout for this perceptron demo:
- top toolbar with title, dataset preset selector, start, pause, step, reset, and randomize dataset controls,
- left configuration panel for learning rate, dataset type, point count, class noise, and perceptron parameters,
- center workspace split into two permanently visible sections:
  left section shows the 2D point plane with decision boundary,
  right section shows the perceptron architecture diagram with inputs, weights, bias, and output,
- right diagnostics panel showing current weights, bias, epoch, current sample, prediction, error,
  and short explanation of the current update,
- bottom analysis section showing accuracy history, mistake count, and event log.
Do not hide the architecture diagram behind tabs or modals.
The point plane and the perceptron schematic must stay visible at the same time.
Use file name "network_perceptron_{{MODEL_ID}}_01.html"
```

### MLP - multilayer network with forward propagation

```text
Write an interactive neural network visualization in javascript, css, html in one file.
Build a visual demo of a multilayer perceptron with an input layer, one hidden layer, and an output layer.
Show neurons as circles and weighted connections as lines whose thickness and opacity depend on weight magnitude.
Animate forward propagation step by step,
showing how input values travel through the network and how activations are computed in each neuron.
Allow the user to edit the number of input neurons, hidden neurons, and output neurons.
Display values for weights, biases, weighted sums, and activation outputs.
Add controls for play, pause, next step, reset, and randomize parameters.
Let the user switch between sigmoid, tanh,
and ReLU activation functions and explain how each changes the behavior.
Show a side panel with equations for each layer and highlight currently active calculations during animation.
Include a clean start screen and an information panel for beginners.

Use this exact interface layout for this MLP forward-pass demo:
- top toolbar with title, preset selector, play, pause, next step, reset, and randomize network controls,
- left configuration panel for number of inputs, number of hidden layers, neurons per hidden layer,
  number of outputs, activation function, and example input values,
- center workspace split into two permanently visible sections:
  left section shows the editable network architecture diagram,
  right section shows the live forward-pass animation with values moving through the layers,
- right diagnostics panel showing active layer, weights, biases, weighted sums, activations,
  and explanation of the current calculation,
- bottom analysis section showing equations, value tables, and step timeline.
The network diagram must update immediately when architecture parameters change,
and both the diagram and process animation must remain visible together at all times.
Use file name "network_mlp_forward_pass_{{MODEL_ID}}_01.html"
```

### Backpropagation - how a network learns step by step

```text
Write an interactive neural network visualization in javascript, css, html in one file.
Build a visual educational demo of a small neural network that learns using backpropagation.
Show a network with two input neurons, one hidden layer, and one output neuron.
Animate the full training cycle: forward pass, loss calculation, backward pass,
gradient calculation, and weight update.
Highlight the active neurons and connections during each phase.
Display the current input sample, predicted output, expected output, error value,
gradients, and updated weights.
Add controls for play, pause, single-step, next sample, next epoch, and reset.
Include sliders for learning rate and dataset size.
Provide preset datasets such as AND, OR, XOR, and simple regression.
Show the loss curve updating live during training.
Add short beginner-friendly explanations for forward propagation, loss, gradient descent, and backpropagation.

Use this exact interface layout for this backpropagation demo:
- top toolbar with title, dataset preset selector, play, pause, single-step, next sample,
  next epoch, and reset controls,
- left configuration panel for number of inputs, hidden layers, neurons per hidden layer, outputs,
  learning rate, activation function, and dataset settings,
- center workspace split into two permanently visible sections:
  left section shows the editable network architecture diagram,
  right section shows the active training phase visualization for forward pass, loss, backward pass,
  gradients, and weight updates,
- right diagnostics panel showing current sample, expected output, prediction, loss, gradients, updated weights,
  and explanation of the current training phase,
- bottom analysis section showing loss curve, accuracy curve, gradient tables, and event history.
Never use tabs to separate the architecture diagram from the training visualization;
both must stay visible simultaneously.
Use file name "network_backpropagation_visualizer_{{MODEL_ID}}_01.html"
```

### Comparison of learning methods

```text
Write an interactive neural network visualization in javascript, css, html in one file.
Build an educational comparison app that shows different neural network training methods side by side.
Include at least the following methods: supervised learning, unsupervised learning,
and reinforcement learning.
For supervised learning, show a small classifier learning from labeled points.
For unsupervised learning, show clustering or dimensional grouping of unlabeled points.
For reinforcement learning, show a simple agent learning to reach a goal on a grid using rewards and penalties.
Present each method in a separate panel with its own animation and controls.
Add a comparison summary showing training data type, feedback type, goal,
and typical use cases for each method.
Include start, pause, reset, and step buttons for every panel.
Add concise explanations aimed at non-experts.
Make the layout clear and modern, with visible labels and legends.

Use this exact interface layout for this learning-method comparison demo:
- top toolbar with title, shared preset selector, synchronized run controls, and comparison mode label,
- left configuration panel for dataset selection, environment selection, animation speed,
  and method-specific settings,
- center workspace with three permanently visible columns: supervised learning panel,
  unsupervised learning panel, and reinforcement learning panel,
- within each column, show the method-specific architecture or control schematic above the live visualization
  so the user sees both structure and behavior together,
- right diagnostics panel showing synchronized comparison notes, current status for all methods,
  and explanation of the main differences,
- bottom analysis section showing comparative charts, summary table, and event logs.
Do not make the user switch tabs to compare methods.
All three methods must be visible in parallel in one view.
Use file name "network_learning_methods_compare_{{MODEL_ID}}_01.html"
```

### Comparison of batch, mini-batch and stochastic gradient descent

```text
Write an interactive neural network visualization in javascript, css, html in one file.
Build an educational demo that compares three training strategies for neural networks: batch gradient descent,
mini-batch gradient descent, and stochastic gradient descent.
Show the same small neural network and the same dataset for all three strategies.
Animate how weights are updated under each method and display how often updates happen.
Show live charts for loss, update frequency, and convergence speed.
Allow the user to adjust dataset size, batch size, learning rate, and noise level.
Add clear labels explaining the trade-offs between stability, speed, and randomness.
Include controls to start, pause, reset, and step through updates.
Add a visual indicator showing whether the model is currently processing one sample,
a mini-batch, or the full dataset.
Include a short summary panel explaining when each strategy is commonly used.

Use this exact interface layout for this gradient-descent comparison demo:
- top toolbar with title, dataset preset selector, start, pause, step, reset, and synchronized speed controls,
- left configuration panel for batch size, learning rate, dataset size, noise level, number of inputs,
  hidden layers, neurons per hidden layer, and outputs,
- center workspace with three permanently visible side-by-side sections for batch gradient descent,
  mini-batch gradient descent, and stochastic gradient descent,
- inside each section, show the same network architecture diagram above the live update visualization
  so the user sees structure and weight updates together,
- right diagnostics panel showing current batch or sample, update frequency, active weights,
  and explanation of the current optimization step,
- bottom analysis section showing loss curves, convergence speed, update counters, and comparison summary.
All three optimization modes must remain visible together for direct comparison.
Use file name "network_gradient_descent_compare_{{MODEL_ID}}_01.html"
```

### Visualization of overfitting, underfitting and generalization

```text
Write an interactive neural network visualization in javascript, css, html in one file.
Build a visual demo that explains underfitting, good fit, and overfitting in neural network training.
Show a training dataset and a validation dataset on a chart.
Animate the training process of models with different complexity levels and display their predictions over the data.
Include at least three model modes: too simple, balanced, and too complex.
Show training loss and validation loss curves over time.
Clearly mark the point where overfitting begins.
Add controls to start, pause, reset, and step by epoch.
Let the user adjust model complexity, training duration, and noise in the data.
Include short explanations of why a model can memorize instead of generalize.
Make the UI friendly for beginners and visually clear.

Use this exact interface layout for this fitting and generalization demo:
- top toolbar with title, preset selector, start, pause, step by epoch, and reset controls,
- left configuration panel for model complexity, number of inputs, hidden layers, neurons per hidden layer,
  outputs, learning rate, training duration, and data noise,
- center workspace split into two permanently visible sections:
  left section shows the editable network architecture diagram for the selected model,
  right section shows the data plot with training and validation predictions,
- right diagnostics panel showing current epoch, training loss, validation loss, complexity level,
  overfitting indicator, and explanation of what is happening,
- bottom analysis section showing training and validation curves, generalization summary, and event log.
The architecture diagram and the prediction plot must stay visible together
so the user can connect model complexity with behavior.
Use file name "network_overfitting_demo_{{MODEL_ID}}_01.html"
```

### CNN visualization - how a convolutional network works

```text
Write an interactive neural network visualization in javascript, css, html in one file.
Build an educational demo that explains how a convolutional neural network processes an image.
Show a small input image as a grid of pixels.
Animate a convolution filter sliding across the image and producing a feature map.
Include multiple filters and show how each detects different patterns such as edges or simple shapes.
Then visualize a pooling layer and a final dense classification layer.
Add controls to play, pause, reset, and step through each operation.
Let the user switch between different kernels and see how the output changes.
Display intermediate feature maps and highlight the currently active receptive field.
Include short explanations for convolution, kernel, feature map, pooling, and classification.
Keep the math simple but visible.

Use this exact interface layout for this CNN demo:
- top toolbar with title, image preset selector, play, pause, next step, reset, and kernel selector controls,
- left configuration panel for input size, number of convolution layers, filters per layer, kernel sizes,
  pooling settings, dense layer sizes, and output classes,
- center workspace split into two permanently visible sections:
  left section shows the CNN architecture diagram with input, convolution, pooling, flatten, and dense blocks,
  right section shows the live image-processing visualization with receptive field,
  feature maps, and current operation,
- right diagnostics panel showing active layer, active kernel, current feature-map values, output probabilities,
  and explanation of the current transformation,
- bottom analysis section showing intermediate feature maps, tensor-size table, and operation timeline.
The CNN block diagram must always stay visible next to the live feature-map animation.
Use file name "network_cnn_visualizer_{{MODEL_ID}}_01.html"
```

### RNN / sequence visualization - learning from data ordered in time

```text
Write an interactive neural network visualization in javascript, css, html in one file.
Build an educational demo that explains how a recurrent neural network processes sequences over time.
Show a sequence of input tokens entering the network step by step.
Visualize the hidden state being passed from one time step to the next.
Animate how each new input updates the internal state and contributes to the final prediction.
Include examples such as predicting the next character, classifying a short sequence,
or processing a simple time series.
Add controls for play, pause, next step, reset, and random example generation.
Show the hidden state values, current input, output probabilities, and final prediction.
Add a comparison note explaining how sequence processing differs from a standard feedforward neural network.
Include concise beginner-friendly explanations.

Use this exact interface layout for this RNN sequence demo:
- top toolbar with title, sequence preset selector, play, pause, next step, reset, and random example controls,
- left configuration panel for sequence length, input size, hidden state size, number of recurrent layers,
  output size, activation settings, and task type,
- center workspace split into two permanently visible sections:
  left section shows the recurrent architecture diagram with inputs, recurrent hidden state flow, time steps,
  and outputs, right section shows the live sequence-processing animation over time,
- right diagnostics panel showing current time step, input token or value, hidden state, output probabilities,
  and explanation of the current update,
- bottom analysis section showing hidden-state history, output history, and step timeline.
The user must always see both the recurrent architecture and the temporal processing at the same time.
Use file name "network_rnn_sequence_demo_{{MODEL_ID}}_01.html"
```

### Complete mini course in one file

```text
Write an interactive educational web app in javascript, css, html in one file.
Build a beginner-friendly visual guide to neural networks.
Include multiple chapters or tabs: 1) what a neuron is, 2) how layers are built, 3) forward propagation,
4) loss calculation, 5) backpropagation, 6) gradient descent, 7) supervised learning,
8) unsupervised learning, 9) reinforcement learning, and 10) overfitting vs generalization.
Each tab should contain animated visualizations, short explanations, and interactive controls.
Show neural networks as diagrams with neurons and weighted connections.
Allow the user to interact with small datasets and watch parameters update during training.
Include charts for loss and accuracy where relevant.
Add navigation, start and reset controls, and a clean modern UI.
Make everything work without external dependencies.

Use this exact interface layout for this neural-network mini-course:
- top toolbar with title, chapter selector, next chapter, previous chapter, play, pause, and reset controls,
- left configuration panel for chapter-specific parameters and architecture settings relevant to the current lesson,
- center workspace split into two permanently visible sections:
  left section shows the current network or model architecture diagram,
  right section shows the live chapter visualization,
- right diagnostics panel showing chapter explanation, current lesson step, active values, and glossary notes,
- bottom analysis section showing chapter-specific charts, timelines, comparisons, or logs.
Each chapter may adapt the internal controls,
but the overall layout must remain consistent so the user always knows where to find architecture,
visualization, explanation, and metrics.
Use file name "network_neural_network_course_{{MODEL_ID}}_01.html"
```

### Showcase version - an impressive visualization for a presentation

```text
Write an interactive neural network visualization in javascript, css, html in one file.
Build a polished presentation-style demo that visually explains how neural networks are constructed and trained.
Show animated layers of neurons, weighted connections, data flowing forward, loss being calculated,
and gradients flowing backward.
Include sections for single neuron, multilayer perceptron, backpropagation, supervised learning,
unsupervised learning, reinforcement learning, and optimization methods.
Use smooth transitions, modern UI panels, live charts, and animated diagrams.
Add controls for switching scenarios, pausing animations, stepping through stages, and resetting.
Include concise educational text directly in the interface.
Make it visually impressive but still technically correct and easy to understand for beginners.

Use this exact interface layout for this showcase demo:
- top toolbar with title, scenario selector, play controls, reset controls, and current topic badge,
- left configuration panel for architecture settings, animation speed, view toggles,
  and topic-specific parameters,
- center workspace split into two permanently visible sections:
  left section shows a polished animated network architecture diagram,
  right section shows the live process visualization for the currently selected topic,
- right diagnostics panel showing concise explanation, active step, key metrics,
  and technical details on demand,
- bottom analysis section showing charts, matrices, timelines, and comparison widgets for the active topic.
Even in showcase mode, the architecture diagram must stay visible continuously
and must not be replaced by full-screen animation.
Use file name "network_showcase_{{MODEL_ID}}_01.html"
```

### Shared booster - a version tuned for a coding agent

```text
The app must be fully self-contained in a single HTML file with embedded CSS and JavaScript.

Do not use external frameworks or CDNs.
Make the UI responsive and readable on desktop screens.
Use clear labels, legends, and tooltips.
Include short explanations for non-technical users, but keep the implementation technically correct.
Focus on visualization and interactivity rather than production-grade machine learning accuracy.
```

### Shared booster - a more technical variant

```text
Use only vanilla JavaScript, HTML, and CSS in one file.
Implement the math and animations directly in code without external libraries.
Keep the code structured and readable, with clear sections and comments.
The primary goal is educational visualization, not high-performance training.
```

## Neural networks - extended variants with a more detailed interface description

### Transformer - full visualization of how it works

```text
Write an interactive educational visualization in javascript, css, html in one file.
Build a complete beginner-friendly visual demo that explains how a Transformer neural network works.
The application should focus on showing the flow of data through the main Transformer components step by step,
including tokenization, embeddings, positional encoding, self-attention, multi-head attention,
feed-forward layers, residual connections, layer normalization, and final token prediction.

The app must be fully self-contained in a single HTML file with embedded CSS and JavaScript.
Do not use external frameworks or CDNs.
Use only vanilla JavaScript, HTML, and CSS.
The goal is educational visualization, not production-grade model inference.

The UI should be split into clearly visible sections:
1. A top header with the title and a short explanation of what a Transformer is.
2. A left control panel with buttons, sliders, dropdowns, and switches.
3. A large center visualization area where the model is animated.
4. A right explanation panel showing the currently active concept in simple language.
5. A bottom timeline panel showing the current stage of processing.

The control panel must include:
- a text input where the user can type a short sentence,
- preset example sentences,
- a start button,
- pause button,
- next step button,
- previous step button,
- reset button,
- speed slider for animation,
- toggle to show simplified mode or advanced mode,
- dropdown to switch between encoder-only, decoder-only, and encoder-decoder style visualizations,
- toggle to show or hide mathematical details.

The visualization must show:
- how text is split into tokens,
- how each token is converted into an embedding vector,
- how positional encoding is added,
- how attention scores are computed between tokens,
- how attention weights are normalized,
- how token representations are updated after attention,
- how multiple heads process information in parallel,
- how outputs are concatenated and projected,
- how feed-forward layers transform the data,
- how residual connections and normalization stabilize the result,
- how the final output token probabilities are produced.

Represent tokens as labeled blocks.
Represent embedding vectors visually as small colored bars or grids.
Represent attention using animated connection lines or a heatmap matrix.
The attention matrix should update live and clearly show which token attends to which other token.
Multi-head attention should be presented as multiple smaller attention panels shown side by side.

The explanation panel must update during the animation and explain the currently active step in beginner-friendly language.
For advanced mode, also show simplified equations and tensor shapes.
Display concepts such as Q, K, and V in a visually understandable way and explain what they mean.

Add several tabs or subviews:
- Overview,
- Tokenization,
- Embeddings,
- Self-Attention,
- Multi-Head Attention,
- Feed Forward,
- Output Prediction.

Each tab should contain both animation and short educational text.

Add tooltips for all major concepts such as token, embedding, attention, head, residual connection,
normalization, and logits.
Use clean colors, clear spacing, visible labels, and a modern UI.
Make the layout readable on desktop.

Include a small example mode that visualizes the sentence “The cat sat on the mat”
and shows how attention flows between tokens.
Add another example that demonstrates long-range dependency between words.

Use this exact interface layout for this full Transformer demo:
- top toolbar with title, example sentence selector, model type selector, play, pause, previous step,
  next step, and reset controls,
- left configuration panel for sequence length, embedding size, number of encoder layers,
  number of decoder layers when applicable, number of attention heads, feed-forward size,
  vocabulary or token settings, and simplified versus advanced mode,
- center workspace split into two permanently visible sections:
  left section shows the Transformer architecture diagram with token input, embeddings, positional encoding,
  attention blocks, feed-forward blocks, normalization, residual paths, and output head,
  right section shows the live step-by-step visualization of the currently active stage,
- right diagnostics panel showing current tokens, Q/K/V views, attention scores, tensor shapes,
  output probabilities, and explanation of the current stage,
- bottom analysis section showing attention heatmaps, token tables, stage timeline, and event log.
Do not use tabs to hide the model diagram.
The Transformer block diagram and the active process visualization must stay visible together at all times.
Use file name "network_transformer_visualizer_{{MODEL_ID}}_01.html"
```

### Transformer - focus on self-attention

```text
Write an interactive educational visualization in javascript, css, html in one file.
Build a detailed visual demo focused specifically on self-attention in Transformer networks.
The purpose of the app is to help beginners understand how tokens attend to one another
and how contextual meaning is created.

The app must be fully self-contained in one HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.
Do not use external libraries.

The interface should contain:
- a top title and short introduction,
- a left panel with input controls,
- a central panel showing token interactions,
- a right panel explaining the currently selected token and its attention distribution,
- a bottom matrix view showing the attention heatmap.

The user must be able to:
- enter a sentence,
- load example sentences,
- click on individual tokens,
- hover over tokens to see how attention changes,
- step through the attention computation process,
- switch between a simplified conceptual mode and a more technical mode,
- enable or disable multiple attention heads,
- adjust the number of heads shown,
- slow down or speed up animation.

The visualization should explain and animate:
- token creation,
- embedding vectors,
- projection into query, key, and value vectors,
- similarity scoring between tokens,
- softmax normalization of attention scores,
- weighted sum of values,
- updated token representation.

When the user selects a token, highlight:
- that token’s query,
- all compared keys,
- the resulting attention scores,
- the weighted combination of values.

Use animated arrows or lines between tokens to show attention strength.
The attention heatmap should use cell intensity to show stronger or weaker attention.
Display simplified vector blocks and labels for Q, K, and V.

Add a guided explanation mode that automatically walks the user through one example sentence step by step.
Include at least two example sentences:
- one simple sentence,
- one sentence where meaning depends on another distant word.

The explanation panel should describe why self-attention is useful and how it differs from older sequence models.
In technical mode, show simplified formulas for score calculation and weighted averaging.
Keep the math readable and educational.

Include a legend, tooltips, and clear labels.
Make the interface clean, modern, and suitable for someone seeing attention for the first time.

Use this exact interface layout for this self-attention demo:
- top toolbar with title, example sentence selector, play, pause, previous step, next step, and reset controls,
- left configuration panel for sequence length, embedding size, number of heads,
  simplified versus technical mode, and token selection settings,
- center workspace split into two permanently visible sections:
  left section shows the attention architecture diagram with tokens, embedding stage,
  query/key/value projections, attention heads, and output merge,
  right section shows the live token-to-token attention visualization,
- right diagnostics panel showing the selected token, its query, compared keys, value combination,
  attention weights, and explanation of the current interaction,
- bottom analysis section showing the attention matrix heatmap, token tables, and step timeline.
The user must always be able to see both the self-attention schematic and the live attention behavior.
Use file name "network_self_attention_demo_{{MODEL_ID}}_01.html"
```

### Reinforcement learning - grid world with live learning

```text
Write an interactive educational visualization in javascript, css, html in one file.
Build a complete visual demo of reinforcement learning in a 2D grid world.
The app should show an agent learning through trial and error while moving on a grid to reach a goal and avoid penalties.

The app must be fully self-contained in a single HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.
Do not use external libraries.

The interface must be clearly divided into:
1. top header with title and explanation,
2. left panel with controls and training settings,
3. center panel with the animated game board,
4. right panel with live learning statistics and explanation,
5. bottom charts panel for reward and performance over time.

The grid world should include:
- a starting position,
- a goal tile with positive reward,
- penalty tiles,
- optional walls or obstacles,
- optional bonus items,
- episode reset when the goal is reached or max steps are exceeded.

The app must visualize the learning process in real time. Show:
- the current agent position,
- the action chosen at each step,
- the reward received,
- the current episode number,
- total reward in the episode,
- exploration vs exploitation behavior,
- the learned values or Q-values for each state or state-action pair.

Add controls for:
- start training,
- pause training,
- single step,
- single episode,
- reset training,
- randomize map,
- choose map preset,
- speed slider,
- epsilon slider,
- learning rate slider,
- discount factor slider,
- maximum steps per episode.

Add mode selection for:
- Q-learning,
- SARSA,
- random agent baseline.

The visualization must show Q-values directly on the grid using arrows, numbers,
or small directional indicators inside each cell.
The currently selected action should be highlighted.
The interface should make it easy to see how the policy improves over time.

Add charts showing:
- reward per episode,
- average reward,
- success rate,
- episode length,
- exploration rate over time.

The explanation panel should describe what reinforcement learning is, what state, action, reward, policy,
and value mean, and how the chosen algorithm updates knowledge after each step.

Include a beginner mode with very simple explanations and an advanced mode with update formulas.
The advanced mode should display the current update equation with actual values substituted during training.

Use this exact interface layout for this reinforcement-learning grid world demo:
- top toolbar with title, map preset selector, algorithm selector, start training, pause, single step,
  single episode, and reset controls,
- left configuration panel for grid size, obstacle density, reward settings, epsilon, learning rate,
  discount factor, maximum steps, and if a neural approximator is used then also number of inputs,
  hidden layers, neurons per hidden layer, and outputs,
- center workspace split into two permanently visible sections:
  left section shows the agent architecture or Q-table or policy-network schematic,
  right section shows the live grid world with agent, goal, penalties, and chosen actions,
- right diagnostics panel showing current state, selected action, reward, Q-values or policy values,
  episode statistics, and explanation of the update,
- bottom analysis section showing reward curve, success rate, episode length, exploration history,
  and optional policy map.
The control model schematic and the environment simulation must remain visible together at all times.
Use file name "network_reinforcement_gridworld_{{MODEL_ID}}_01.html"
```

### Reinforcement learning - a game that learns while it plays, agent collecting rewards

```text
Write an interactive educational game in javascript, css, html in one file.
Build a simple 2D game in which an AI agent learns during gameplay using reinforcement learning.
The game should clearly show that the agent starts with little or no knowledge
and gradually improves by collecting rewards and avoiding mistakes.

The app must be fully self-contained in one HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.

The game concept should be simple and visually readable. The world should contain:
- a player-controlled or AI-controlled character,
- collectible reward items,
- harmful obstacles or traps,
- a clear score system,
- repeated episodes so that learning can continue over time.

The app must support three modes:
1. human plays manually,
2. AI learns and plays,
3. split-screen or side-by-side comparison between human and AI.

The interface should include:
- a start menu,
- game area,
- score display,
- current episode display,
- current reward display,
- exploration rate display,
- action log,
- training statistics panel,
- charts for reward and score progression,
- explanation panel describing what the AI is currently learning.

The AI mode should visibly demonstrate learning.
At first the agent should move inefficiently or randomly,
but over time it should become better at collecting rewards and avoiding danger.
Show current chosen action, reward after action, and updated internal values.

Add controls for:
- start,
- pause,
- reset,
- next step,
- next episode,
- switch mode,
- change training speed,
- adjust epsilon,
- adjust learning rate,
- adjust map difficulty.

The game should visually highlight:
- states being visited,
- actions being chosen,
- rewards received,
- improvement over time.

Add an optional overlay showing the learned policy or action preference on the map.
Show a chart of reward per episode and a chart of success rate.

The explanation panel should clearly describe what is happening in plain language, for example:
“The agent tried moving right because it is still exploring”
or “The agent now prefers moving toward reward tiles because those actions produced better long-term reward.”

Make the UI polished, readable, and educational. 

Use this exact interface layout for this RL learning game:
- top toolbar with title, mode selector, start, pause, next step, next episode, and reset controls,
- left configuration panel for map difficulty, reward rules, epsilon, learning rate, discount factor,
  episode length, and if a neural policy or value model is used then editable architecture parameters,
- center workspace split into two permanently visible sections:
  left section shows the policy or value model schematic,
  right section shows the live game area where the agent moves and learns,
- right diagnostics panel showing current state, current action, reward received,
  exploration versus exploitation status, score, and explanation of the current choice,
- bottom analysis section showing reward-per-episode chart, success-rate chart, action log,
  and policy overlay summary.
Never make the user switch away from the game to inspect the control model.
Both must stay visible in the same view.
Use file name "network_rl_learning_game_{{MODEL_ID}}_01.html"
```

### Maze game with reinforcement learning

```text
Write an interactive educational game in javascript, css, html in one file.
Build a maze game in which an AI agent learns to reach the exit using reinforcement learning.
The app should make the learning process visible and understandable during gameplay.

The app must be self-contained in a single HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.
No external frameworks.

The maze should include:
- start point,
- goal point,
- walls,
- optional trap cells,
- optional reward cells,
- multiple maze layouts.

The interface must include:
- top title and short intro,
- left settings panel,
- center maze visualization,
- right panel with learning information,
- bottom performance charts.

The settings panel should include:
- start training,
- pause,
- single step,
- next episode,
- reset,
- maze preset selector,
- random maze generator,
- algorithm selector,
- learning rate,
- discount factor,
- epsilon,
- speed slider.

Support at least:
- Q-learning,
- SARSA,
- random movement baseline.

The maze view should animate each move of the agent.
Highlight the current cell, available actions, selected action, received reward, and visited path.
Add an optional heatmap showing which areas have been explored most often.
Add an optional overlay showing the currently learned best action for each cell.

The right panel should show:
- current episode,
- current step,
- cumulative reward,
- success or failure,
- exploration percentage,
- current update formula,
- simplified explanation of the current decision.

The bottom charts should show:
- success rate over time,
- reward per episode,
- average episode length.

Include a human mode where the user can play the maze manually and compare that path with the learned AI path.
Add a side-by-side comparison mode showing untrained vs trained agent behavior.

The design should be clean and easy to read.
This is an educational visualization first and a game second.

Use this exact interface layout for this RL maze trainer:
- top toolbar with title, maze preset selector, algorithm selector, start training, pause, single step,
  next episode, and reset controls,
- left configuration panel for maze generation, epsilon, learning rate, discount factor, reward settings,
  maximum steps, and if a neural controller is used then architecture parameters,
- center workspace split into two permanently visible sections:
  left section shows the agent controller schematic or Q-table structure,
  right section shows the live maze with current path, visited cells, goal, traps, and chosen action,
- right diagnostics panel showing current position, action options, chosen action, reward,
  current update formula, and explanation of the decision,
- bottom analysis section showing success-rate chart, reward curve, episode length chart,
  and exploration heatmap.
The maze and the controller schematic must remain visible together so the learning logic is never hidden.
Use file name "network_rl_maze_trainer_{{MODEL_ID}}_01.html"
```

### Reward-catching game with a visible learning process

```text
Write an interactive educational game in javascript, css, html in one file.
Build a simple arcade-style game where an AI agent learns during play to catch falling rewards and avoid falling penalties.
The app should clearly visualize reinforcement learning while the game is running.

The app must be fully self-contained in a single HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.

The gameplay should be simple:
- objects fall from the top of the screen,
- some objects are worth positive reward,
- some objects are worth negative reward,
- the agent can move left, right, or stay still,
- episodes run repeatedly so the AI can improve.

The app should include these modes:
- manual human control,
- AI training mode,
- AI evaluation mode after training.

The interface should include:
- start menu,
- game screen,
- live score,
- reward counter,
- episode counter,
- current action display,
- exploration indicator,
- training charts,
- explanation panel.

The AI training should visibly improve behavior over time.
The agent should initially behave poorly, then gradually learn to catch good objects and avoid bad ones.
Show decision-making in real time by highlighting the chosen action and optionally displaying action values.

Add controls for:
- start,
- pause,
- reset,
- train for one episode,
- train continuously,
- switch mode,
- speed control,
- learning rate,
- epsilon,
- difficulty.

Add a chart for reward per episode and another chart for average score over time.
Add an optional debug overlay showing state information and action preferences.

The explanation panel should narrate the learning in simple language.
For example, explain that the agent is discovering patterns between positions of falling objects and future reward outcomes.

Use a clean and modern UI with readable text and smooth animation. 

Use this exact interface layout for this reward-catching RL game:
- top toolbar with title, game mode selector, start, pause, train one episode,
  train continuously, and reset controls,
- left configuration panel for falling speed, difficulty, reward rules, epsilon, learning rate, discount factor,
  and if a neural model is used then architecture parameters,
- center workspace split into two permanently visible sections:
  left section shows the policy or value-model schematic,
  right section shows the live arcade game where the agent catches rewards and avoids penalties,
- right diagnostics panel showing current state, chosen action, reward outcome, exploration level, score,
  and explanation of the current policy update,
- bottom analysis section showing reward history, average score curve, action distribution,
  and debug state summary.
Keep the game and the controller diagram visible at the same time; do not put either one behind tabs.
Use file name "network_reward_catcher_rl_{{MODEL_ID}}_01.html"
```

### Interactive comparison: supervised learning vs reinforcement learning

```text
Write an interactive educational web app in javascript, css, html in one file.
Build a side-by-side visual comparison of supervised learning and reinforcement learning.
The purpose is to help users understand the difference between learning from labeled examples
and learning from reward feedback.

The app must be self-contained in one HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.

Split the screen into two main panels:
- left side for supervised learning,
- right side for reinforcement learning.

In the supervised panel, show a simple classifier learning from labeled data points.
In the reinforcement panel, show an agent learning to reach a goal in a small environment.

Both panels must include:
- start,
- pause,
- reset,
- step,
- speed control,
- live statistics,
- explanatory text.

The app should visualize:
- what data is given to the model,
- what kind of feedback is received,
- how model parameters or policies change,
- what success looks like.

Add a summary section under both panels showing:
- input type,
- feedback type,
- objective,
- common use cases,
- training signal timing,
- examples from real-world AI systems.

Use strong educational UI design with labels, legends, tooltips, and short explanatory cards.
The app should be visually appealing and easy for beginners to follow.

Use this exact interface layout for this supervised-versus-RL comparison demo:
- top toolbar with title, shared preset selector, synchronized playback controls, and comparison labels,
- left configuration panel for shared dataset or environment settings, architecture settings for both sides,
  and learning parameters,
- center workspace split into two permanently visible vertical comparison panels:
  left panel shows supervised learning, right panel shows reinforcement learning,
- inside each panel, place the local model or controller schematic above the live visualization so structure
  and behavior are visible together,
- right diagnostics panel showing synchronized comparison notes, current state of each side,
  and explanation of the conceptual differences,
- bottom analysis section showing comparative charts, summary table, and event history.
Both learning paradigms must remain visible side by side without tabs or modal switching.
Use file name "network_supervised_vs_rl_{{MODEL_ID}}_01.html"
```

### Transformer + attention as an educational game

```text
Write an interactive educational explorable game in javascript, css, html in one file.
Build a game-like interface that teaches how Transformer attention works by letting the user explore
token relationships interactively.
The application should feel like a visual puzzle or strategy sandbox rather than a static diagram.

The app must be self-contained in one HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.

The core concept is that the user works with tokens from a sentence and explores how attention links them together.
The app should present tokens as movable or clickable elements and let the user inspect how attention changes context.

The interface should include:
- title screen,
- tutorial mode,
- sandbox mode,
- challenge mode,
- controls panel,
- explanation panel,
- score or progress indicator.

In tutorial mode, explain:
- tokens,
- embeddings,
- query, key, value,
- attention scores,
- contextual representation.

In sandbox mode, allow the user to:
- enter custom text,
- click tokens,
- see attention lines,
- switch between different attention heads,
- compare attention patterns,
- toggle simplified and technical views.

In challenge mode, create small educational tasks such as:
- find which token attends most strongly to another,
- identify long-distance dependency,
- match tokens based on context flow,
- predict which attention map fits a sentence pattern.

The app should include animations, hovering effects, heatmaps, and interactive highlighting.
The explanation panel should update based on what the user is inspecting.
The experience should feel playful but remain technically correct.

Use this exact interface layout for this Transformer attention game:
- top toolbar with title, mode selector, tutorial controls, challenge controls, and reset,
- left configuration panel for example sentence selection, custom text input, number of heads, embedding size,
  simplified versus technical mode, and challenge settings,
- center workspace split into two permanently visible sections:
  left section shows the Transformer attention schematic with tokens, Q/K/V, heads, and output merge,
  right section shows the live interactive puzzle or sandbox visualization,
- right diagnostics panel showing selected token, active head, attention weights, challenge objective, progress,
  and explanation of the current interaction,
- bottom analysis section showing attention heatmap, token relationship table,
  score or progress summary, and step history.
The game-like interaction must not replace the technical schematic;
both must stay visible together throughout the experience.
Use file name "network_transformer_attention_game_{{MODEL_ID}}_01.html"
```

### Shared ending to append to every prompt

```text
The application must have a polished and modern interface with clear visual hierarchy, readable typography,
consistent spacing, and visible labels.

Add a short onboarding overlay or help modal for first-time users.
Include legends, tooltips, and contextual explanations directly in the UI.
Use smooth animations but keep performance reasonable.
Structure the code clearly into sections for state, rendering, controls, simulation,
and educational explanations.
The result should be educational, interactive, visually impressive, and understandable for beginners.
```

### Prompt template for similar demos

```text
Write an interactive educational visualization in javascript, css, html in one file.
Build a self-contained explorable demo about [TOPIC].
The goal is to teach a beginner how [TOPIC] works through animation, interactivity, and clear UI explanations.

The app must be fully self-contained in a single HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.
Do not use external libraries or CDNs.

The interface should include:
- a title and short introduction,
- a left control panel,
- a large central visualization area,
- a right explanation panel,
- a bottom timeline, metrics area, or charts section.

Add controls for:
- start,
- pause,
- reset,
- next step,
- speed adjustment,
- preset selection,
- simplified mode,
- advanced mode.

The visualization must clearly show:
- [MAIN VISUAL ELEMENT 1],
- [MAIN VISUAL ELEMENT 2],
- [MAIN VISUAL ELEMENT 3],
- [STATE CHANGES OVER TIME],
- [METRICS OR VALUES],
- [LEARNING OR PROCESS PROGRESSION].

The explanation panel must update live and describe what is currently happening in beginner-friendly language.
In advanced mode, also show formulas, internal state, or parameter values.

Use clean visual design, smooth animation, visible labels, legends, and tooltips.
Add a short tutorial or onboarding overlay.
Make the result educational, interactive, polished, and easy to understand for desktop users.

Use file name "network_custom_topic_{{MODEL_ID}}_01.html"
```

## Benchmark: Games

Prompts of the benchmark tasks exactly as the model gets them. The description under each title says what the judge checks. The other Snake prompts are not repeated here, they are above in "JavaScript games".

### Snake 4CPU

`games-snake4cpu` - Classic 30x30 Snake with a 4-CPU-players mode: continuous movement, growth, wall/self collision, arrow keys, CPU search-for-food, three modes (human vs human, cpu vs human, 4 cpu), live score, start + game-over screens, restart.

```text
Write a snake game in javascript, css, html in one file. Build a classic Snake game on a 30x30
grid. The snake moves continuously in one of four directions and grows when eating food. If it
hits a wall or itself, the game ends. Implement keyboard controls for player movement. Add a
CPU-controlled snake mode that automatically searches for food. Add the three game modes: human vs
human, cpu vs human, 4 cpu (4cpu players). Display the score during gameplay. Include a start menu
and game over screen. Allow restarting the game with a keypress. Use file name
"snake4cpu_{{MODEL_ID}}_01.html".
```

### CHIP-8 emulator (8-bit easy)

`games-chip8-emulator` - Single-file CHIP-8 emulator: full instruction set, timers, keypad, 64x32 canvas display with sprite collision, built-in demo ROM, ROM loading, pause, step, speed control, register debugger.

```text
Create a complete single self-contained file `chip8_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, CDNs, assets or backend). Build a working CHIP-8 emulator.

Implement the interpreter properly: 4 KB of memory with the font set loaded at 0x050 and programs at 0x200,
sixteen 8-bit registers V0 to VF, the 16-bit index register, the program counter, a call stack, and the
delay and sound timers counting down at 60 Hz. Decode and execute the complete instruction set of 35
instructions, including the arithmetic and logic group with the carry and borrow flags in VF, the shift
instructions, jumps and calls, the random instruction, BCD conversion, register save and load, and the key
tests.

The display is 64 by 32 pixels drawn on a canvas scaled to a readable size, with sprites drawn by XOR and
the collision flag set in VF.
The 16-key keypad is mapped to a 4 by 4 block of keyboard keys shown in the
interface; key press and release must both reach the emulator.

Include a small demo ROM as a byte array inside the file: a real program, assembled by you, that draws a
sprite and moves or reacts to a key, so that the emulator can be tried without any download.
Also allow
loading a ROM from a local file.

Add run, pause, single step and reset controls, an adjustable instructions-per-frame speed, and a debugger
panel showing the registers, the index register, the program counter, the stack and the decoded current
instruction. Every visible control must work. Deliver the one file `chip8_{{MODEL_ID}}_01.html`.
```

### CHIP-8 emulator (8-bit advanced)

`games-chip8-emulator-advanced` - Single-file CHIP-8 workbench to a detailed spec: all 34 opcodes with explicit compatibility settings, separate CPU/timer/render timing, Web Audio beep, styled display, full debugger (register editing, disassembly, memory view, breakpoints, 200-step trace), annotated demo ROM and built-in self-tests.

```text
Create a polished, working CHIP-8 emulator and visual debugger in one self-contained file:
chip8_advanced_{{MODEL_ID}}_01.html.

Use inline HTML, CSS and JavaScript only: no libraries, CDNs, external assets, backend or network requests.
It must work offline via file://.
Every control must work and every displayed value must reflect real emulator state.

1. EMULATOR CORE

Implement 4096 writable memory bytes, the standard 80-byte font at 0x050, ROM loading at 0x200,
sixteen 8-bit registers V0-VF, 16-bit I and PC, a 16-entry return stack, DT/ST timers,
a 64x32 framebuffer and 16-key input.
Support self-modifying code.

Implement all 34 executable base CHIP-8 patterns:
00E0, 00EE, 1NNN, 2NNN, 3XNN, 4XNN, 5XY0, 6XNN, 7XNN,
8XY0, 8XY1, 8XY2, 8XY3, 8XY4, 8XY5, 8XY6, 8XY7, 8XYE,
9XY0, ANNN, BNNN, CXNN, DXYN, EX9E, EXA1, FX07, FX0A,
FX15, FX18, FX1E, FX29, FX33, FX55, FX65.

Recognize legacy SYS 0NNN, often counted as instruction 35; report it as unsupported after decoding 00E0/00EE.
Do not emulate native COSMAC 1802 routines or add partial SUPER-CHIP/XO-CHIP support.

Decode exact patterns: 5XY1 and 9XY1 are invalid.
Handle carry, no-borrow including equality, shifted-out bits, BCD and inclusive V0-VX transfers correctly.
Capture operands before writes; write arithmetic/shift results before VF.
Test X=F, Y=F and X=Y.
Capture sprite coordinates before clearing VF.
7XNN does not separately modify VF.

2. COMPATIBILITY AND TIMING

Use these explicit default compatibility settings:
- Shifts use VX; FX55/65 preserve I; BNNN uses NNN+V0.
- Logic operations do not separately reset VF.
- Drawing starts at coordinates modulo 64/32, then clips at right/bottom edges.
- FX1E wraps I to 16 bits and leaves VF unchanged.
- FX29 uses 0x050 + 5*(VX & 0x0F).
- FX0A waits for a fresh keydown, ignoring previously held keys and repeats.
- DXY0 draws nothing and sets VF=0; no vertical-blank drawing wait.

While paused, allow switching shift source VX/VY, preserving/incrementing I after transfers,
logic VF reset and sprite clipping/wrapping.
Show active settings.

Separate CPU execution, timers and rendering.
Use elapsed-time accumulators, not instructions per animation frame.
Provide a 60-6000 instructions/second slider and numeric input, default 600.
DT/ST decrement independently at 60 Hz while running, including during FX0A waits.

Pause freezes CPU and timers.
Single Step attempts one instruction without advancing timers.
Auto-pause when the document becomes hidden; discard background elapsed time.

Use Web Audio for a quiet beep while running with ST>0, with mute, volume and a visual activity indicator.
Initialize audio after a user gesture; silence it on pause/fault.

3. VISUAL DESIGN AND DISPLAY

Create a cohesive "CHIP-8 Workbench": dark graphite surfaces, restrained cyan/amber accents,
readable system fonts, monospace data, consistent spacing and subtle highlights.
Show {{MODEL_ID}} in the header.

Place ROM/status/transport controls at the top; a large display beside registers and stack; disassembly,
memory and trace below in organized panels or tabs.
Keep the keypad accessible.
Reflow for desktop and mobile, with internal table scrolling, clear labels and visible keyboard focus.

Render real framebuffer pixels on canvas with nearest-neighbor scaling and a 2:1 aspect ratio.
Implement XOR sprites and VF collision when any lit pixel becomes unlit.

Include scale/fit controls, optional pixel grid, green/amber/monochrome palettes, optional subtle scanlines,
fullscreen where supported and framebuffer PNG export.
Effects must not alter emulation state.

4. INPUT AND CONTROLS

Show the conventional keypad mapping with both virtual and physical labels:
1 2 3 C -> 1 2 3 4
4 5 6 D -> Q W E R
7 8 9 E -> A S D F
A 0 B F -> Z X C V

Use KeyboardEvent.code; handle press/release and simultaneous keys.
Add mouse/touch keypad input with pointer capture and cancellation.
Combine input sources correctly and clear held keys on blur.
Do not intercept typing in editable fields.

Implement Run, Pause, Single Step, Reset, Load ROM and Load Demo, plus file picker and drag-and-drop loading.
Show filename, size, address range and PAUSED/RUNNING/WAITING/BREAKPOINT/FAULT status.

Start with the demo loaded and paused.
Reject empty ROMs and files over 3584 bytes without replacing the current program.
Reset restores the original current ROM and complete machine state while preserving UI preferences and valid breakpoints.
Avoid duplicate execution loops.

5. CPU AND STACK DEBUGGER

Show V0-VF in hex and decimal, plus I, PC, stack depth, DT, ST, instruction count and next opcode.
Distinguish VF; highlight changes after each step.

Allow validated editing of registers and timers while paused.
Show all 16 stack entries, active slots, top marker and return addresses.
Clicking a return address navigates to it in disassembly.

6. DISASSEMBLY AND MEMORY

Provide live disassembly with address, raw bytes, mnemonic, operands and a brief explanation.
Mark PC as the NEXT instruction and separately mark the last executed instruction.
Include Follow PC, go-to-address, branch/call targets and breakpoint markers.

Share the decoder with execution.
Reflect memory edits and self-modifying code immediately.
Show the actual byte pair at PC even at odd addresses.
Mark invalid instructions; explain that linear disassembly can interpret sprite data as code
and does not recover original source.

Provide a hex dump of all 4 KB, 16 bytes per row, with ASCII, go-to-address,
jump-to-PC/I and distinct PC/I/font/ROM markers.
Highlight memory writes from the latest step, including unchanged-value writes.
Allow validated byte editing while paused.

Add an 8-pixel-wide sprite preview from I or a selected address, height 1-15,
with corresponding byte values and safe end-of-memory handling.

7. BREAKPOINTS AND TRACE

Add/remove address breakpoints from the disassembly gutter and a list.
Stop BEFORE execution.
Resuming bypasses the current breakpoint once, then honors later visits;
Single Step executes through it without removing it.

Keep the last 200 completed instructions in a ring buffer: sequence, previous PC, opcode/mnemonic,
resulting PC, register changes, memory writes and stack-depth changes.
Log FX0A once when completed, not repeatedly while waiting.
Include clear and follow-latest controls.

8. BUILT-IN DEMO

Embed an original ROM as a byte array with annotated assembly comments.
All behavior must execute through CHIP-8 instructions.

Create an interactive sprite demo with:
- Movement using CHIP-8 keys 2/4/6/8 and visible physical bindings.
- XOR erase/redraw and DT-paced movement.
- A real CALL/RET drawing subroutine.
- A key-triggered ST beep and an FX0A start interaction.
- Movement near screen edges to demonstrate clipping/wrapping.

Do not animate the demo directly in JavaScript or fabricate debugger values.

9. ROBUSTNESS AND VERIFICATION

Detect unknown opcodes, invalid fetches, out-of-bounds memory access and stack overflow/underflow.
Validate full transfer ranges before writing.
Do not silently wrap invalid addresses into RAM.
Faults pause execution, silence audio and preserve inspectable state with the faulting address, opcode and explanation.

Add "Run Self-tests" using isolated instances of the real core.
Check arithmetic/flag edge cases, shifts, skips, CALL/RET, BCD, register transfers, compatibility switches,
XOR collision, input waits, timer ticks, invalid operations and reset after self-modification.
Use deterministic random input for CXNN tests.
Show actual expected/observed results and pass/fail totals without changing the user's session.

Keep UI rendering separate from the testable core.
Throttle debugger refresh while running; update immediately after pause, step and edits.
Avoid unbounded loops and rebuilding all memory/disassembly per instruction.

Verify offline startup, demo execution, key release, pause, stepping, breakpoint resume and repeatable reset.
Do not claim browser or external ROM tests passed unless actually run.

Deliver exactly chip8_advanced_{{MODEL_ID}}_01.html, complete and functional, with no placeholders or omitted code.
If attachments are unavailable, output the entire HTML in one code block.
```

### Chess against a built-in engine (self-tested)

`games-chess-engine` - Playable chess vs a built-in engine: full legal move generation (castling, en passant, promotion, mate, stalemate, draws), alpha-beta search, board UI with SAN log; move generator verified with perft in Node before delivery.

```text
Build a playable chess game against a built-in engine in a single self-contained file (no external libraries,
no network, no images: draw the pieces with
Unicode or SVG).

Rules: complete legal move generation, including castling (with all its conditions), en passant,
promotion with a choice of piece, check, checkmate, stalemate, the fifty-move rule, threefold
repetition and insufficient material.

Engine: iterative deepening alpha-beta (negamax) with move ordering (captures by MVV-LVA, killer
moves), quiescence search for captures, and an evaluation with material plus piece-square tables.
Strength selector: easy, medium, hard (time limit per move). The search must not freeze the page:
run it in a Web Worker created from a Blob, or in time-sliced steps.

UI: board with drag-and-drop and click-to-move, legal target highlighting, last move highlight,
check highlight, choice of side, flip board, undo, new game, move list in SAN notation, the
engine's evaluation and search depth, and a result banner at the end of the game.

Verification is part of the job. Keep the rules and engine in plain JavaScript that does not touch
the DOM, so the same code can run in Node. Before you finish, write a Node script that loads this
code and runs perft (the count of legal move sequences) and check that it gives these exact
numbers: from the starting position depth 1 = 20, depth 2 = 400, depth 3 = 8902, depth 4 = 197281;
from the position "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"
depth 1 = 48, depth 2 = 2039, depth 3 = 97862. Run it, fix the move generator until every number
matches, and report the final results in your last message.

Deliver the one file `chess_engine_{{MODEL_ID}}_01.html`.
```

### Raycaster dungeon crawler

`games-raycaster-dungeon` - Original first-person dungeon game in a pseudo-3D raycaster: textured walls generated in code, floor and ceiling casting, sprites with depth sorting, doors, enemies with simple AI, shooting, minimap, HUD and levels.

```text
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
```

### Sudoku studio with generator and explained hints (self-tested)

`games-sudoku-studio` - Sudoku with a generator that guarantees a unique solution at four difficulties, a solver, pencil marks, conflict highlighting, explained hints by solving technique and saved progress; generator and solver verified in Node before delivery.

```text
Build a Sudoku studio in a single self-contained file (HTML, CSS and JavaScript, no external
libraries, no network).

Goal: a polished Sudoku app whose generator guarantees fair puzzles and whose hints teach the
player real solving techniques.

Generator:
1. Create a full valid grid with randomized backtracking.
2. Remove clues one by one in random symmetric pairs; after each removal run a solution counter
   (backtracking with constraint propagation that stops at two solutions) and keep the removal only
   if exactly one solution remains.
3. Rate the puzzle with a logical solver that applies techniques in order of difficulty: naked
   single, hidden single, naked pair, hidden pair, pointing pair, box-line reduction, naked triple,
   X-wing. The hardest technique needed sets the difficulty: easy (singles only), medium (pairs),
   hard (pointing and box-line), expert (triples, X-wing, or guessing). Regenerate until the
   requested difficulty is met, with a progress message.

Board:
- 9x9 grid with thicker 3x3 box borders, given digits in bold, user digits in a different color.
- Select a cell with the mouse or arrow keys; type 1-9; Backspace or 0 clears.
- Pencil mode (toggle with N or a button): small candidate digits in a 3x3 layout inside the cell.
  Auto-remove candidates from the row, column and box when a digit is placed. A button fills all
  candidates automatically.
- Highlighting: the selected cell's row, column and box; all cells with the same digit; conflicts
  in red.
- Number pad on screen with a counter of how many of each digit remain.
- Undo and redo (Ctrl+Z, Ctrl+Y) for every action including pencil marks.
- Timer (pauses when the tab is hidden), mistakes counter (optional mistake checking), and a
  completion screen with time, mistakes and hints used.

Hints: the hint button runs the logical solver on the current state and explains the next step in a
sentence such as "Hidden single in row 4: 7 can only go in column 2", highlighting the cells
involved and the eliminated candidates; a second click applies it. If the player has made an error,
the hint says so first.

Extras: an animated "solve" that fills the grid step by step; a paste field for importing an
81-character puzzle (dots or zeros for blanks) that reports invalid, unsolvable, multiple
solutions, or the difficulty; light and dark themes; the game in progress and statistics per
difficulty (games played, best time) saved in localStorage.

Verification is part of the job. Keep the generator, the solution counter and the solvers in plain
JavaScript that does not touch the DOM, so the same code can run in Node. Before you finish, write a
Node script that generates at least 20 puzzles per difficulty and checks each has exactly one
solution, that the brute-force solution is a valid grid, that the logical solver's difficulty
matches the requested one, and that a known puzzle with two solutions is reported as not unique.
Run it, fix what fails, and report the results in your last message.

State on load: a medium puzzle ready to play.

Deliver the one file `sudoku_studio_{{MODEL_ID}}_01.html`.
```

### Tower defense

`games-tower-defense` - Original tower defense game: three maps, five tower types with two upgrade paths, ten enemy types with resistances, waves with a boss, mazing with pathfinding, particle effects, sound, saved progress.

```text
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
```

### 3x3x3 puzzle cube with a solver (self-tested)

`games-puzzle-cube-solver` - Interactive 3D 3x3x3 puzzle cube with animated face turns, mouse and keyboard control in standard notation, scramble, undo, timer, and a layer-by-layer solver that animates its solution; solver verified in Node on random scrambles.

```text
Build an interactive 3x3x3 twisty puzzle cube with a solver in a single self-contained file (WebGL
or Canvas 2D with your own 3D math, no external
libraries).

Model: a cube state with 54 stickers (or 26 cubies with orientation) and the 18 face turns in
standard notation (U, D, L, R, F, B with ', 2), plus slice and whole-cube rotations. Turns must be
correct: four quarter turns of any face return to the start, and the sequence (R U R' U') six times
returns to the start.

3D view: the cube drawn in perspective with rounded cubies, lighting and a background; drag the
background to orbit the camera, drag on a face to turn the layer under the cursor in the direction
of the drag, and type moves on the keyboard. Every turn animates smoothly; queued moves play in
order.

Features: scramble with a random 25-move sequence shown as text, undo and redo, a move counter and a
speedcubing timer (inspection, start on first move, stop when solved), a move-sequence input that
plays any algorithm, and a 2D unfolded net view that stays in sync.

Solver: a layer-by-layer solver (cross, first layer corners, second layer edges, last layer) that
works from any reachable state and returns a move list. The solve button animates the solution
with the current stage named on screen, at an adjustable speed.

Verification is part of the job. Keep the cube model and the solver in plain JavaScript that does
not touch the DOM, so the same code can run in Node. Before you finish, write a Node script that
checks the move identities above, then applies at least 200 random scrambles and verifies that the
solver's solution always returns the cube to the solved state, and reports the average solution
length. Run it, fix what fails, and report the results in your last message.

Deliver the one file `puzzle_cube_{{MODEL_ID}}_01.html`.
```

### Jigsaw puzzle of famous paintings

`games-masterpiece-jigsaw` - Canvas jigsaw game on six public-domain paintings from Wikimedia Commons: classic tab-and-blank pieces cut with curves, drag and snap with merging groups, optional rotation, 24 to 300 pieces, edge sorting, ghost preview, timer, saved progress and painting facts on completion.

```text
Build a jigsaw puzzle game in a single self-contained file (Canvas, no external libraries).

Use these paintings:
- https://thumb.wikimedia.org/wikipedia/commons/thumb/d/d8/Pieter_Bruegel_the_Elder_-_Hunters_in_the_Snow_%28Winter%29_-_Google_Art_Project.jpg/1280px-Pieter_Bruegel_the_Elder_-_Hunters_in_the_Snow_%28Winter%29_-_Google_Art_Project.jpg
  Pieter Bruegel the Elder, Hunters in the Snow,
  1565 | Pieter Bruegel the Elder | Public domain |
  https://commons.wikimedia.org/wiki/File:Pieter_Bruegel_the_Elder_-_Hunters_in_the_Snow_(Winter)_-_Google_Art_Project.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/b/b7/Georges_Seurat_-_A_Sunday_on_La_Grande_Jatte_--_1884_-_Google_Art_Project.jpg/1280px-Georges_Seurat_-_A_Sunday_on_La_Grande_Jatte_--_1884_-_Google_Art_Project.jpg
  Georges Seurat, A Sunday on La Grande Jatte,
  1884 | Georges Seurat | Public domain |
  https://commons.wikimedia.org/wiki/File:Georges_Seurat_-_A_Sunday_on_La_Grande_Jatte_--_1884_-_Google_Art_Project.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/f/fc/Pieter_Bruegel_the_Elder_-_The_Tower_of_Babel_%28Vienna%29_-_Google_Art_Project_-_edited.jpg/1280px-Pieter_Bruegel_the_Elder_-_The_Tower_of_Babel_%28Vienna%29_-_Google_Art_Project_-_edited.jpg
  Pieter Bruegel the Elder, The Tower of Babel,
  1563 | Pieter Bruegel the Elder | Public domain |
  https://commons.wikimedia.org/wiki/File:Pieter_Bruegel_the_Elder_-_The_Tower_of_Babel_(Vienna)_-_Google_Art_Project_-_edited.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a5/Tsunami_by_hokusai_19th_century.jpg/1280px-Tsunami_by_hokusai_19th_century.jpg
  Katsushika Hokusai, The Great Wave off Kanagawa, c.
  1831 | Katsushika Hokusai | Public domain | https://commons.wikimedia.org/wiki/File:Tsunami_by_hokusai_19th_century.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/5/54/Claude_Monet%2C_Impression%2C_soleil_levant.jpg/1280px-Claude_Monet%2C_Impression%2C_soleil_levant.jpg
  Claude Monet, Impression, Sunrise,
  1872 | Claude Monet | Public domain | https://commons.wikimedia.org/wiki/File:Claude_Monet,_Impression,_soleil_levant.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/6/66/VanGogh-starry_night_ballance1.jpg/1280px-VanGogh-starry_night_ballance1.jpg
  Vincent van Gogh, The Starry Night,
  1889 | Vincent van Gogh | Public domain | https://commons.wikimedia.org/wiki/File:VanGogh-starry_night_ballance1.jpg

Every image is hot-linked from Wikimedia Commons; the lines give the image URL, then a caption,
the author, the license and the source page. Use the URLs exactly as given, never download or
re-host them, and always set width, height or aspect-ratio so the layout does not jump while they
load. Show a visible credits section that names the author, the license and links to the source
page of every image (Creative Commons licenses require this). Give each image a meaningful alt text.
If an image fails to load, show a styled placeholder with its caption instead of a broken icon.
Load the images with crossOrigin = "anonymous" (the server allows it) so the canvas is
not tainted.

Pieces: cut the chosen painting into a grid of classic jigsaw pieces with tabs and blanks drawn as
smooth curves (Bezier paths), random per edge but matching between neighbors, with straight outer
edges. Render each piece with a subtle bevel or shadow so it reads as cardboard.

Play:
- Choose a painting from thumbnails and a size: 24, 48, 96, 150 or 300 pieces (keep the aspect
  ratio of the painting).
- Pieces start scattered around a board. Drag with the mouse or touch; a piece snaps when dropped
  near its correct neighbor, and connected pieces merge into a group that moves together.
  Snapping to the board in the right place locks the group.
- Options: rotation (pieces start rotated by 90-degree steps and rotate by click or the R key),
  a faint ghost image on the board, a "show edges only" filter, a "gather" button that sorts
  pieces into edge and inner piles, and zoom and pan of the table for large puzzles.
- HUD: timer, pieces placed of total, a preview thumbnail that can be enlarged.
- Satisfying feedback: a soft snap sound with the Web Audio API, a short highlight on merge, and a
  completion animation followed by a card about the painting (artist, year, a few sentences you
  write) and the credit line.
- Progress of an unfinished puzzle (piece positions and groups) is saved to localStorage and
  restored; best times per painting and size are kept.

Performance: dragging must stay smooth with 300 pieces (cache each piece on an offscreen canvas).
A credits panel lists every image's author, license and source page.

Use file name "masterpiece_jigsaw_{{MODEL_ID}}_01.html".
```

### Wildlife photo reveal quiz

`games-wildlife-reveal` - Quiz game on sixteen real animal photos from Wikimedia Commons: each photo starts hidden behind a zoom, pixelation or tile effect and is revealed over time; faster correct answers score more; modes, streaks, lives, facts, sound and a saved leaderboard.

```text
Build a wildlife photo quiz game in a single self-contained file (HTML, CSS, JavaScript and
Canvas, no external libraries).

Use these photos; the text after the URL is the correct answer:
- https://thumb.wikimedia.org/wikipedia/commons/thumb/8/8e/Alaska_Red_Fox_%28Vulpes_vulpes%29.jpg/1280px-Alaska_Red_Fox_%28Vulpes_vulpes%29.jpg
  red fox | Gregory "Slobirdr" Smith | CC BY-SA 2.0 |
  https://commons.wikimedia.org/wiki/File:Alaska_Red_Fox_(Vulpes_vulpes).jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/d/d0/Panthera_uncia_-_Zoo_Karlsruhe.jpg/1280px-Panthera_uncia_-_Zoo_Karlsruhe.jpg
  snow leopard | H.
  Zell | CC BY-SA 3.0 | https://commons.wikimedia.org/wiki/File:Panthera_uncia_-_Zoo_Karlsruhe.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/f/ff/Bison_bonasus_bonasus.jpg/1280px-Bison_bonasus_bonasus.jpg
  European bison | Michael Gäbler | CC BY-SA 3.0 | https://commons.wikimedia.org/wiki/File:Bison_bonasus_bonasus.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/2/26/02_Atlantic_puffin_on_Treshnish_Isles_by_Romaniviatores.jpg/1280px-02_Atlantic_puffin_on_Treshnish_Isles_by_Romaniviatores.jpg
  Atlantic puffin | Romaniviatores | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:02_Atlantic_puffin_on_Treshnish_Isles_by_Romaniviatores.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/5/5d/Giraffa_camelopardalis_%28Girafe%29_-_382.jpg/1280px-Giraffa_camelopardalis_%28Girafe%29_-_382.jpg
  giraffe | William Crochot (Medium69) | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Giraffa_camelopardalis_(Girafe)_-_382.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/7/77/6_maja_06_r._ZOO_204.jpg/1280px-6_maja_06_r._ZOO_204.jpg
  axolotl | Monika Korzeniec | CC BY-SA 3.0 | https://commons.wikimedia.org/wiki/File:6_maja_06_r._ZOO_204.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c0/Aix_galericulata_%28Male%29%2C_Richmond_Park%2C_UK_-_May_2013.jpg/1280px-Aix_galericulata_%28Male%29%2C_Richmond_Park%2C_UK_-_May_2013.jpg
  mandarin duck | Diliff | CC BY 3.0 |
  https://commons.wikimedia.org/wiki/File:Aix_galericulata_(Male),_Richmond_Park,_UK_-_May_2013.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/7/7c/Portrait_of_a_Carpathian_Lynx.jpg/1280px-Portrait_of_a_Carpathian_Lynx.jpg
  Eurasian lynx | Wilfredo Rodríguez
  (Wilfredor) | CC0 | https://commons.wikimedia.org/wiki/File:Portrait_of_a_Carpathian_Lynx.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a7/Ailurus_fulgens_%28Panda_roux%29_-_128.jpg/1280px-Ailurus_fulgens_%28Panda_roux%29_-_128.jpg
  red panda | William Crochot (Medium69) | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Ailurus_fulgens_(Panda_roux)_-_128.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/05/Koala_%28Phascolarctos_cinereus%29%2C_S%C3%ADdney%2C_Australia18.JPG/1280px-Koala_%28Phascolarctos_cinereus%29%2C_S%C3%ADdney%2C_Australia18.JPG
  koala | Diego Delso | CC BY 3.0 |
  https://commons.wikimedia.org/wiki/File:Koala_(Phascolarctos_cinereus),_S%C3%ADdney,_Australia18.JPG
- https://thumb.wikimedia.org/wikipedia/commons/thumb/9/97/Bengal_tiger_%28Panthera_tigris_tigris%29_female_3.jpg/1280px-Bengal_tiger_%28Panthera_tigris_tigris%29_female_3.jpg
  Bengal tiger | Charles J.
  Sharp | CC BY-SA 4.0 | https://commons.wikimedia.org/wiki/File:Bengal_tiger_(Panthera_tigris_tigris)_female_3.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/8/8c/Oophaga_pumilio_33426838.jpg/1280px-Oophaga_pumilio_33426838.jpg
  strawberry poison dart frog | Lara Maleen Beckmann | CC BY 4.0 |
  https://commons.wikimedia.org/wiki/File:Oophaga_pumilio_33426838.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/5/5f/Kerkuil_Andr%C3%A9.JPG/1280px-Kerkuil_Andr%C3%A9.JPG
  barn owl | André Eijkenaar | CC BY 3.0 nl | https://commons.wikimedia.org/wiki/File:Kerkuil_Andr%C3%A9.JPG
- https://thumb.wikimedia.org/wikipedia/commons/thumb/5/5c/Octopus_vulgaris_03.jpg/1280px-Octopus_vulgaris_03.jpg
  common octopus | H.
  Zell | CC BY-SA 3.0 | https://commons.wikimedia.org/wiki/File:Octopus_vulgaris_03.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/3/36/Oustalet%27s_chameleon_%28Furcifer_oustaleti%29_juvenile_Montagne_d%E2%80%99Ambre.jpg/1280px-Oustalet%27s_chameleon_%28Furcifer_oustaleti%29_juvenile_Montagne_d%E2%80%99Ambre.jpg
  chameleon | Charles J.
  Sharp | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Oustalet%27s_chameleon_(Furcifer_oustaleti)_juvenile_Montagne_d%E2%80%99Ambre.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/f/f3/Polar_bear_%28Ursus_maritimus%29_in_Krossfjord%2C_Svalbard.jpg/1280px-Polar_bear_%28Ursus_maritimus%29_in_Krossfjord%2C_Svalbard.jpg
  polar bear | AWeith | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Polar_bear_(Ursus_maritimus)_in_Krossfjord,_Svalbard.jpg

Every image is hot-linked from Wikimedia Commons; the lines give the image URL, then a caption,
the author, the license and the source page. Use the URLs exactly as given, never download or
re-host them, and always set width, height or aspect-ratio so the layout does not jump while they
load. Show a visible credits section that names the author, the license and links to the source
page of every image (Creative Commons licenses require this). Give each image a meaningful alt text.
If an image fails to load, show a styled placeholder with its caption instead of a broken icon.
Load the images with crossOrigin = "anonymous" (the server allows it) so they can be
drawn and processed on a canvas.

Game:
- A round shows one photo hidden by a reveal effect that slowly uncovers it over 15 seconds. Three
  effects, chosen at random or in the settings: extreme zoom on a random detail that zooms out,
  pixelation that gets finer, and tiles that flip open one by one.
- Classic mode: four answer buttons (the right one and three plausible others from the list); keys
  1-4 answer. Expert mode: type the name; accept small typos and common alternative names (for
  example "lynx", "polar bear", "ice bear").
- Score: faster correct answers give more points, a streak multiplier, three lives; a wrong answer
  costs a life and shows the full photo. A game is ten rounds without repeating an animal.
- After each round: the full photo with the animal's name, scientific name, habitat, diet and one
  surprising fact (write accurate ones), plus the photo credit.
- End screen: score, accuracy, best streak, a grid of the photos with right and wrong marks, and a
  top-10 leaderboard with names saved in localStorage.
- Feedback: sound effects with the Web Audio API (correct, wrong, tick in the last seconds), a
  confetti burst on a perfect game, and smooth transitions.
- A "Field guide" screen lists all sixteen animals with their photos and facts, and the credits of
  every image.

Quality: responsive and touch friendly, works with keyboard only, colorblind-safe right and wrong
colors (use icons as well as color).

Use file name "wildlife_reveal_{{MODEL_ID}}_01.html".
```

### Procedural platformer with level editor

`games-procedural-platformer` - Original 2D platformer: tight movement (coyote time, jump buffering, wall jumps, dash), seeded procedurally generated levels that are guaranteed completable, enemies, collectibles, parallax backgrounds, particles, a level editor and saved progress.

```text
Build an original 2D platformer in a single self-contained file (Canvas, no external libraries,
no image files: draw everything in code).
Invent your own theme, names, characters and look; do not copy an existing game.

Movement must feel tight: acceleration and friction, variable jump height, coyote time, jump
buffering, wall slide and wall jump, a dash with a short cooldown, and one-way platforms. Collision
against a tile map with swept axis-separated resolution, so fast movement never passes through
walls. A camera that follows with look-ahead and smoothing, and screen shake on impacts.

Levels: generated from a seed out of hand-designed chunks stitched together (or another method you
choose), with a check that the exit is reachable with the player's jump and dash ranges; levels
that fail the check are regenerated. Each level has collectibles, at least four enemy types with
different behavior (patrol, jump, fly, shoot), spikes, moving platforms, and checkpoints. Difficulty
grows with each level.

Look and feel: at least three parallax background layers, animated characters drawn with canvas
shapes (squash and stretch on jump and land), particles for dust, dash and collecting, and sound
effects and a simple music loop with the Web Audio API.

Editor: a level editor mode to paint tiles, place enemies and items, test-play instantly, and
export and import a level as JSON. Title screen, pause menu, level complete and game over screens.
Keyboard and gamepad (Gamepad API) controls, remappable keys. Progress, best times and settings are
saved to localStorage. Show the seed so a level can be shared.

Deliver the one file `procedural_platformer_{{MODEL_ID}}_01.html`.
```

### Pseudo-3D arcade racer

`games-pseudo3d-racer` - Original arcade racer with a segment-projected pseudo-3D road: curves, hills, tunnels, roadside sprites drawn in code, AI opponents, drifting and boost, day and weather themes, five tracks, lap timing, ghost replays and saved records.

```text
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
```

### Bullet-hell space shooter

`games-bullet-hell-shooter` - Original vertical shoot 'em up: data-driven bullet patterns (spirals, aimed bursts, waves), object pooling for thousands of bullets, tiny hitbox with focus mode and graze scoring, power-ups, three stages with multi-phase bosses, particles, sound and saved high scores.

```text
Build an original vertical bullet-hell space shooter in a single self-contained file (Canvas or
WebGL, no external libraries, no image files: draw ships, bullets and effects in code).
Invent your own theme, names, characters and look; do not copy an existing game.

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
```

### Turn-based roguelike

`games-roguelike-dungeon` - Original turn-based roguelike: seeded dungeon generation (rooms and corridors plus caves), symmetric shadowcasting field of view with memory, A* monsters with distinct AI, items, inventory, identification, levelling, ten floors with a final boss, message log and permadeath.

```text
Build an original turn-based roguelike in a single self-contained file (Canvas, no external
libraries).
Render with tiles drawn in code or with colored glyphs on a grid.
Invent your own theme, names, characters and look; do not copy an existing game.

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
vi keys) plus mouse click-to-move with auto-explore.
A final boss on floor ten, a victory and a death
screen with the cause of death and a run summary, and a hall of fame in localStorage.
Permadeath: the
game state is saved on each new floor and deleted on death.

Deliver the one file `roguelike_{{MODEL_ID}}_01.html`.
```

### Isometric city-building simulation

`games-isometric-city` - Original isometric city builder: terrain, roads, residential, commercial and industrial zones that grow by demand, power and water networks, services with coverage, traffic on the road graph, budget and taxes, pollution and land value overlays, disasters, day and night, and saved cities.

```text
Build an original isometric city-building simulation in a single self-contained file (Canvas or
WebGL, no external libraries, no image files: draw tiles, buildings and vehicles in code).
Invent your own theme, names, characters and look; do not copy an existing game.

Map: an isometric grid of at least 64x64 with generated terrain (water, beaches, forests, slopes),
smooth zoom, pan, rotation in four directions, and correct depth sorting of tiles and buildings.

Building: roads (drag to draw, with automatic intersections and curves), residential, commercial
and industrial zones painted by drag, power plants and power lines, water pumps and pipes (an
underground view), parks, police, fire stations, schools and hospitals with coverage radii.
Bulldoze. Every action costs money.

Simulation (runs on ticks, with pause and three speeds): demand for each zone type shown as bars;
zoned lots grow into buildings of increasing density when they have road access, power, water,
demand and good land value, and decline otherwise. Power and water spread through connected
networks (flood fill or graph search) with capacity limits. Citizens commute from homes to jobs:
cars move along the road graph with pathfinding and congestion slows them. Pollution spreads from
industry and traffic, land value depends on services, parks, water and pollution. Budget per month
with taxes per zone, service upkeep, income and expenses chart, and loans.

Overlays: power, water, traffic, pollution, land value, crime and service coverage as color maps.
Events: fires that spread unless a fire station covers them, and a random storm. A day and night
cycle with lit windows and street lights. Advisors give messages based on the simulation state.

Interface: toolbar with icons drawn in code, info panel on click (a building's residents, jobs,
needs), population and money graphs, milestones that unlock buildings. Save and load several cities
in localStorage, and a new-city dialog with a seed.

Deliver the one file `isometric_city_{{MODEL_ID}}_01.html`.
```

## Benchmark: Simulations

### BioForge - artificial life ecosystem

`simulation-bioforge` - Artificial-life ecosystem simulator: genome-driven organisms, food/predation, day/night, live trait charts, inspector, seeded generation + save/load. Large stress case.

```text
Create a complete single self-contained file `website_app_bioforge_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline; no
external libraries, CDNs, assets or backend). Simulate an evolving 2D ecosystem.

The world contains plants, herbivores, carnivores, food, water and obstacles. Each organism has a
genome: size, speed, vision range, metabolism, reproduction threshold, aggression, mutation rate,
lifespan. Organisms search for food, move, consume energy, avoid threats, reproduce, mutate, age
and die, and compete for limited resources. Use spatial partitioning so it stays fast.

Add environmental systems: a day/night cycle, temperature, rainfall, vegetation growth, and
occasional disease, with controls to influence them.

The interface must fill the viewport and provide: pause and speed, an organism inspector, a genome
viewer, population counts, average-trait charts over generations (drawn with canvas or SVG, no
chart libraries), an event log, a seed input, and spawn/disaster controls. Support save/load via
localStorage and JSON export/import.

The simulation should stay responsive with at least ~1000 organisms. Do not leave TODOs or empty
functions. Deliver the one file `website_app_bioforge_{{MODEL_ID}}_01.html`.
```

### Interactive fluid and smoke (stable fluids)

`simulation-fluid-smoke` - Real-time 2D fluid solver (stable fluids: advection, diffusion, pressure projection) with mouse-driven colored dye and velocity, vorticity confinement, view modes and live controls.

```text
Build an interactive 2D fluid and smoke simulation in a single self-contained file (Canvas 2D or
WebGL, no external libraries).

Goal: colorful smoke that swirls and mixes realistically under the mouse, computed by a real fluid
solver, running smoothly in the browser.

Solver ("stable fluids", Jos Stam), on a grid of at least 128x128 cells (default 192 on the short
side, matched to the window aspect ratio):
1. Velocity field (u, v) and three dye density fields (R, G, B).
2. Add sources: forces and dye from the mouse and the demo emitter.
3. Vorticity confinement: compute the curl, push velocity along the gradient of its magnitude,
   strength adjustable (default 30).
4. Diffusion of velocity (viscosity) and of dye (diffusion), solved implicitly with Gauss-Seidel
   or Jacobi iterations.
5. Pressure projection: compute divergence, solve the pressure Poisson equation iteratively
   (default 20 iterations, adjustable 1-60), subtract the pressure gradient so velocity is
   divergence free.
6. Semi-Lagrangian advection of velocity and dye with bilinear interpolation.
7. Boundary conditions: solid walls on all four edges (velocity reflected), and dye fade per frame
   (default 0.995).
On WebGL, run the steps as fragment shader passes on floating point textures; on Canvas 2D, use
typed arrays and draw through an ImageData buffer scaled to the canvas.

Interaction: dragging injects velocity proportional to the mouse movement and dye whose hue cycles
slowly over time, in a soft circular splat (radius adjustable). A click without movement makes a
radial burst. Touch works the same way. Right click or Shift-drag injects velocity only.

Demo emitter: on by default at load, two or three emitters that orbit slowly and shoot dye of
different colors toward the center, so the screen is full of swirls within two seconds without any
input. A button toggles it.

View modes: dye (default, with optional bloom or gamma boost), velocity field (color wheel by
direction, brightness by speed), pressure (diverging color map), and curl. A "show arrows" option
overlays a sparse grid of velocity arrows.

Controls panel (collapsible, top right): viscosity, diffusion, vorticity, pressure iterations, dye
fade, splat radius, splat force, grid resolution (64, 128, 192, 256; changing it restarts), and
time step. Buttons: pause (P), clear (C), demo on or off (D), screenshot to PNG (S). Show FPS, grid
size and the solver time per frame in milliseconds.

Layout: the canvas fills the whole window and resizes with it; the panel floats over it.

Acceptance checklist:
- swirls persist and curl into vortices instead of fading into a blur;
- dye never leaks through the walls;
- the pressure view shows high pressure where flows collide;
- 60 fps on a 128x128 grid on an ordinary laptop.

Deliver the one file `fluid_smoke_{{MODEL_ID}}_01.html`.
```

### 2D rigid-body physics sandbox

`simulation-physics-sandbox` - 2D rigid-body engine from scratch: boxes, circles and polygons with rotation, SAT collisions, impulse resolution with friction, stable stacking, joints and ropes, drag tool, preset scenes.

```text
Build a 2D rigid-body physics sandbox in a single self-contained file (Canvas 2D, no physics or
other libraries; write the engine yourself).

Goal: a small but real physics engine with stable stacking, friction and joints, presented as a
playful sandbox with preset scenes and debugging views.

Engine:
1. Bodies: circles, boxes and convex polygons (3-8 vertices) with mass, moment of inertia computed
   from the shape, position, angle, linear and angular velocity, restitution and friction. Static
   bodies have infinite mass.
2. Integration: semi-implicit Euler with a fixed time step of 1/120 s and an accumulator, so the
   simulation is independent of the frame rate.
3. Broad phase: axis-aligned bounding boxes with a uniform grid or sort-and-sweep.
4. Narrow phase: separating axis theorem for polygon pairs, analytic tests for circle-circle and
   circle-polygon; contact manifolds with up to two points via reference and incident edge
   clipping.
5. Solver: sequential impulses with 10 velocity iterations (adjustable), accumulated impulses with
   clamping, warm starting from the previous step, restitution, Coulomb friction, and Baumgarte or
   split-impulse positional correction with a small slop.
6. Sleeping: bodies whose velocity stays below a threshold for half a second sleep and wake on
   contact or interaction.
7. Constraints: distance joint, revolute (pin) joint with optional motor, and ropes as chains of
   small segments connected by revolute joints.

Scenes (buttons and keys 1-5):
1. Pyramid of 12 rows of boxes on the ground that must stand still (default at load).
2. Newton's cradle of five pendulums.
3. Chain bridge across a gap with crates dropped on it.
4. Ragdoll figures falling down stairs.
5. Domino run of 30 dominoes ending in a ball.

Interaction: left drag on a body grabs it with a spring joint to the cursor; right click spawns the
shape chosen in the toolbar (circle, box, triangle, random polygon) with a random color; middle drag
or Space + drag pans; wheel zooms. Space alone pauses, S single-steps, R resets the scene.

Debug toggles: contact points and normals, bounding boxes, velocity vectors, joint anchors, sleeping
bodies drawn grey, slow motion (0.25x).

HUD: body count, contact count, physics step time in ms, FPS, and a small graph of the step time.

Rendering: bodies filled with soft colors and a darker outline, a line from center to one vertex to
show rotation, a clean background grid.

Acceptance checklist:
- the 12-row pyramid stands still for a full minute;
- the cradle transfers momentum;
- a box rests on a 20-degree slope without sliding with friction 0.6 and slides with friction 0.1;
- the step stays under 4 ms with 200 bodies.

Deliver the one file `physics_sandbox_{{MODEL_ID}}_01.html`.
```

### Tearable 3D cloth (Verlet)

`simulation-cloth-3d` - 3D cloth from Verlet particles and distance constraints: shaded, double-sided curtain with wind and gravity, mouse grabbing and tearing, sphere collision, pins and presets, rendered with own projection.

```text
Build a 3D cloth simulation in a single self-contained file (Canvas 2D or WebGL, no external
libraries; write the physics and the 3D math yourself).

Goal: a convincing piece of fabric that waves, drapes, collides and tears, viewed in 3D from any
angle.

Physics:
1. A grid of particles, default 50x40 (selector 30x24 to 80x64), spacing adjusted so the cloth is
   about 2 m wide.
2. Verlet integration with damping, gravity (default 9.81, adjustable) and a fixed time step with
   sub-steps (default 4 per frame).
3. Constraints: structural (neighbors), shear (diagonals) and bending (two apart), each with its own
   stiffness, solved by iterative relaxation (default 8 iterations).
4. Wind: a direction and strength with gusts from 3D noise varying in time and space, applied per
   triangle along its normal so the cloth billows realistically.
5. Tearing: a structural constraint breaks when stretched beyond the tear factor (default 3x rest
   length); broken constraints disappear and their triangles are removed.
6. Collisions: with a sphere (movable by dragging with Alt), with the ground plane, and optional
   self-collision approximation by particle repulsion.

Rendering:
- Perspective projection with your own matrices; orbit camera on right drag, zoom with wheel,
  pan with Shift + right drag.
- The cloth drawn as filled triangles sorted back to front (Canvas) or with a depth buffer (WebGL),
  lit by a directional light with per-vertex normals averaged from adjacent triangles.
- Front and back faces in different colors, with a procedural pattern (checks or stripes) mapped by
  the grid coordinates, and a slight specular sheen.
- Ground with a soft shadow of the cloth, the collision sphere shaded, and a light sky background.

Interaction: left drag grabs the nearest particle and pulls it in the camera plane; holding C or a
"cut" tool slices constraints along the mouse path; double click releases all pins.

Presets (buttons):
1. Curtain pinned along the top edge, waving in the wind (default at load).
2. Flag on a pole, pinned along one side, strong wind.
3. Tablecloth dropped over the sphere.
4. Hammock pinned at four corners with a ball dropped into it.

Controls: wind strength and direction, gravity, iterations, sub-steps, stiffness of each constraint
type, tear factor, wireframe toggle, show particles toggle, pause, reset. HUD: particles,
constraints, broken constraints, triangles, FPS.

Acceptance checklist:
- the cloth stays stable without exploding at default settings;
- the curtain billows visibly in the wind at load;
- cutting creates clean tears;
- the tablecloth drapes around the sphere without passing through it;
- 50x40 runs at 60 fps.

Deliver the one file `cloth_3d_{{MODEL_ID}}_01.html`.
```

### N-body solar system with a probe mission

`simulation-solar-system` - N-body gravity simulation of a star system with planets, moons and an asteroid belt, orbit trails, energy conservation readout, time warp, and a probe the user launches to reach a target with a gravity assist.

```text
Build an N-body solar system simulator in a single self-contained file (Canvas 2D or WebGL, no external libraries).

Physics: Newtonian gravity between all major bodies (a star, at least six planets, and moons around
at least two planets), integrated with a symplectic method (velocity Verlet or leapfrog) with a
fixed time step and sub-stepping. An asteroid belt of at least 1000 particles feels the star and the
largest planet but not each other. Start from orbital elements so the system is stable. Show the
total energy and its relative drift live; with the default time step the drift must stay small.

View: zoomable and pannable 2D top view with an optional tilted 3D view, orbit trails that fade,
labels, the option to follow any body, and a starfield.
Time warp from 1 day per second to 1 year per
second, pause, reverse time.

Mission mode: the user aims a probe from the third planet with a direction and a speed, sees the
predicted trajectory for the next months as a dotted line, launches it, and tries to reach the
outer target planet; a gravity assist around a planet on the way must visibly change the probe's
speed. Show the probe's speed, distance to the target and mission time; announce success when it
gets close enough.

Panel: inspector for the selected body (mass, distance, speed, period), sliders for the time step
and the gravitational constant, and a "chaos" button that adds a rogue star passing through.

Deliver the one file `solar_system_{{MODEL_ID}}_01.html`.
```

### Hydraulic terrain erosion in 3D

`simulation-terrain-erosion` - Procedural heightmap eroded live by simulated raindrops that pick up and deposit sediment, carving valleys and rivers; shaded 3D view with orbit camera, water, before/after comparison and parameters.

```text
Build a live hydraulic erosion simulator in a single self-contained file (WebGL or Canvas 2D,
no external libraries).

Goal: watch rain carve a raw noise heightmap into a believable landscape with valleys, ridges and
river channels, rendered in 3D.

Terrain generation:
1. Heightmap of 256x256 by default (selector 128, 256, 512), values 0-1.
2. Seeded fractal noise (6-8 octaves) mixed with ridged noise for mountain ranges and a radial
   falloff option that makes an island.
3. Keep a copy of the original heightmap for comparison and reset.

Hydraulic erosion (particle based):
1. Each drop starts at a random position with water 1 and speed 1.
2. Every step it computes the height and gradient by bilinear interpolation, updates its direction
   with inertia (default 0.05), and moves one cell.
3. Sediment capacity = max(slope, minimum slope) x speed x water x capacity factor.
4. If it carries more than capacity or moves uphill, it deposits part of the sediment (deposition
   rate); otherwise it erodes the terrain within a radius (default 3) using weights that sum to 1,
   never digging deeper than the height difference.
5. Speed updates from the height difference and gravity; water evaporates by a rate each step; the
   drop dies after 64 steps or when it leaves the map.
6. Run thousands of drops per frame (default 2000, adjustable 100-20000) and count the total.
Optional thermal erosion: material slides from cells steeper than the talus angle to lower
neighbors.

Rendering:
- 3D mesh of the heightmap (WebGL vertex grid, or Canvas 2D with your own projection and painter's
  ordering of quads), lit by a directional sun with normals from the heightmap, and soft shadows or
  ambient occlusion if you can.
- Colors by height and slope: sand near sea level, grass on gentle slopes, rock on steep slopes,
  snow on high flat areas, darker wet sediment where deposition happened recently.
- Water plane at sea level with transparency, and a flow overlay that brightens cells many drops
  passed through, which reveals river networks.
- Orbit camera with drag, zoom with wheel, and a height exaggeration slider.

Views: 3D (default), 2D heightmap in grayscale, 2D flow map, and a before/after split slider that
shows the original terrain on one side and the eroded one on the other.

Controls: seed with random button, terrain size, island toggle, drops per frame, inertia, capacity,
erosion rate, deposition rate, evaporation, radius, thermal erosion toggle and talus angle, start
and pause (Space), reset to the original, regenerate. HUD: total drops simulated, simulation time
per frame, FPS. Export the heightmap as a 16-bit-looking grayscale PNG.

State on load: terrain generated and erosion running, so channels appear within a few seconds.

Acceptance checklist:
- after a minute valleys and branching channels are clearly visible;
- material moves downhill and builds fans at the foot of slopes;
- the before/after slider shows the difference;
- the camera works smoothly.

Deliver the one file `terrain_erosion_{{MODEL_ID}}_01.html`.
```

## Benchmark: Demoscene and graphics

### Gouraud shaded cube (Canvas 2D)

`demoscene-effect-gouraud-shaded-cube` - Realtime Gouraud-shaded rotating cube in Canvas 2D (no WebGL): 3D pipeline, triangle rasterizer with per-vertex lighting interpolation, moving light, wireframe toggle, pause, FPS.

```text
Build a realtime Gouraud-shaded rotating cube in a single self-contained file
`effect_gouraud_shaded_cube_canvas2d_{{MODEL_ID}}_01.html` using Canvas 2D only (no WebGL, no external libraries).

Implement a minimal 3D pipeline: vertices, rotation matrices, perspective projection, and backface
culling. Split faces into triangles and do per-vertex lighting (Lambert), then rasterize the
triangles with color interpolation across each face (Gouraud shading). Add a moving light source,
a wireframe toggle (W), and pause (P). Display the current FPS.

Deliver the one file `effect_gouraud_shaded_cube_canvas2d_{{MODEL_ID}}_01.html`.
```

### Progressive path tracer (Canvas 2D)

`demoscene-path-tracer` - CPU path tracer in one file: spheres and planes with diffuse, mirror and glass materials, area light, soft shadows, progressive accumulation, orbit camera, depth of field.

```text
Build a progressive path tracer in a single self-contained file using Canvas 2D and plain
JavaScript (no WebGL, no external libraries).

Goal: a physically based image that visibly converges from noise to a clean render with soft
shadows, color bleeding and a caustic, while the page stays responsive.

Scene (default): a Cornell-box style room (red left wall, green right wall, white floor, ceiling
and back wall) with an area light on the ceiling, containing at least six spheres:
1. a large glass sphere (refractive index 1.5) that throws a caustic on the floor;
2. a mirror sphere;
3. a gold rough metal sphere (roughness 0.3);
4. a white diffuse sphere;
5. a small emissive sphere in a corner;
6. a glossy plastic sphere (diffuse base with a specular coat).
A second preset is an outdoor scene: a large ground plane, a sky gradient as environment light,
and a row of spheres with different roughness values.

Renderer:
- Camera rays with sub-pixel jitter for anti-aliasing.
- Intersection with spheres and planes (or quads), nearest hit.
- Materials: Lambertian diffuse with cosine-weighted sampling, perfect mirror, rough metal
  (perturbed reflection), dielectric glass with Snell's law, total internal reflection and Schlick's
  Fresnel approximation, emissive.
- Direct light sampling of the area light (next event estimation) to reduce noise, combined with
  random bounces; maximum depth adjustable (default 6) with Russian roulette after depth 3.
- Accumulation buffer in floating point; the displayed image is the running average with gamma
  correction and simple tone mapping.

Responsiveness: render in time-sliced chunks of rows per frame (about 12 ms of work per frame) or
in Web Workers that each own a band of rows; the UI must never freeze. Show the sample count per
pixel, samples per second, rays per second, and elapsed time.

Camera: drag to orbit around the scene center, wheel to zoom, Shift-drag to pan. Any camera or
scene change clears the accumulation and starts again from one sample.

Controls panel: max bounces (1-12), depth of field toggle with aperture and focus distance (click
on the image to set focus on the clicked object), resolution scale (25%, 50%, 100%), scene preset,
material editor for the selected sphere (click a sphere to select: color, roughness, type), a
"denoise preview" toggle that blurs the image slightly during the first 8 samples, and "Save PNG".

Layout: the render canvas on the left at the largest size that fits, the panel on the right, stats
under the canvas.

Acceptance checklist:
- after 100 samples the noise is clearly reduced;
- the glass sphere refracts and focuses light on the floor;
- the walls tint the white sphere (color bleeding);
- dragging restarts accumulation;
- the page reacts to input at all times.

Deliver the one file `path_tracer_{{MODEL_ID}}_01.html`.
```

### Raymarched SDF world (WebGL shader)

`demoscene-webgl-sdf-world` - Raw WebGL fragment-shader scene: raymarched signed distance fields, procedural terrain and objects, soft shadows, ambient occlusion, fog, day cycle, free-fly camera.

```text
Build a raymarched 3D world rendered entirely in a WebGL fragment shader, in a single
self-contained file (raw WebGL or WebGL2, no three.js or other libraries).

Goal: a cinematic, explorable landscape where every object is a signed distance function, running
in real time in the browser.

Setup: one full-screen quad (two triangles); all scene logic in the fragment shader; uniforms for
time, resolution, camera position and orientation, sun direction and settings. Render at an
adjustable internal resolution (render scale) and upscale to the canvas.

Scene, all as signed distance functions:
1. Terrain: height from fractal Brownian motion of value or gradient noise (at least 6 octaves),
   evaluated with a lower octave count for distant samples.
2. Water at a fixed height with animated normal perturbation, reflection of the sky and terrain,
   and a Fresnel blend.
3. At least three sculpted landmarks built from primitives (sphere, box, torus, capsule, cylinder)
   with smooth union, subtraction and domain repetition, for example a floating crystal with
   twisted facets, a natural arch, and a ruined tower with repeated windows.

Rendering:
- Sphere tracing with a maximum step count (default 160) and a distance-dependent epsilon.
- Normals from the SDF gradient (central differences or the tetrahedron technique).
- Materials by object id: rock, grass on flat slopes, snow on high flat areas, crystal with
  emissive glow, water.
- Lighting: a sun with soft shadows (penumbra by the minimum distance ratio along the shadow ray),
  sky ambient, ambient occlusion from a few samples along the normal, and a rim light.
- Atmosphere: exponential distance fog tinted toward the sun, a sky gradient with a sun disk, and a
  day and night cycle that moves the sun, changes the sky and fog colors, and shows stars at night.
- Gamma correction and a gentle filmic tone mapping.

Camera: an auto-tour on at load that flies a smooth spline path past every landmark. Clicking the
canvas switches to free flight with pointer lock: WASD to move, mouse to look, Space and Shift for
up and down, scroll wheel for speed. Esc returns the cursor; T restarts the tour.

Overlay UI: FPS and frame time, a render scale slider (0.25 to 1, default 0.5), a time-of-day
slider, toggles for shadows, ambient occlusion, fog and a step-count heat map (blue few steps, red
many) for debugging performance.

Robustness: if WebGL is unavailable or the shader fails to compile, show a readable message with the
compiler log on the page instead of a blank canvas.

Acceptance checklist:
- the auto-tour moves at load and shows the landmarks;
- shadows are soft and ambient occlusion darkens creases;
- the heat map works;
- at render scale 0.5 the scene runs at 30 fps or more on an integrated GPU.

Deliver the one file `sdf_world_{{MODEL_ID}}_01.html`.
```

### Procedural planet generator

`demoscene-procedural-planet` - Rotating procedural planet from 3D noise: biomes by height, latitude and moisture, oceans with specular glint, cloud layer, atmosphere rim, night-side city lights, starfield, seed and parameter sliders, PNG export.

```text
Build a procedural planet generator in a single self-contained file (WebGL or Canvas 2D, no
external libraries).

Goal: a beautiful, believable rotating planet generated entirely from a seed, with controls that
let the user shape a new world in seconds.

Generation:
1. Seeded pseudo-random generator (for example mulberry32) and seeded 3D gradient or simplex noise.
2. Height: fractal Brownian motion of 3D noise sampled on the unit sphere (so there are no seams at
   the poles or the date line), 4-8 octaves, with domain warping for natural coastlines and ridged
   noise for mountain ranges.
3. Temperature from latitude and height; moisture from a separate noise field.
4. Biomes by height, temperature and moisture: deep ocean, shallow sea, beach, desert, savanna,
   grassland, forest, jungle, tundra, snow and ice caps, bare rock on high peaks. Each biome has its
   own color with small noise variation.

Rendering:
- Sphere shaded with a directional sun: diffuse lighting, a specular highlight only on water, and a
  soft terminator between day and night.
- Cloud layer: a separate noise field with its own slow rotation, semi-transparent, casting faint
  shadows on the ground below.
- Atmosphere: a rim glow (Fresnel-like) that is blue on the day side and reddish at the terminator.
- Night side: warm city lights scattered over habitable land, invisible on the day side.
- Background: starfield with a few colored stars, and a small moon on an inclined orbit that passes
  in front of and behind the planet.
In WebGL compute it in a fragment shader per pixel; in Canvas 2D precompute textures and render
the sphere by ray-sphere intersection per pixel at a reduced resolution, then scale up.

Interaction: the planet rotates slowly by default; drag rotates it freely with inertia; the wheel
zooms between whole-planet view and a close view of the surface.

Control panel (right side, collapsible): seed field with a dice button, sea level, mountain height,
noise octaves, continent size, moisture, temperature (moves the ice caps), cloud cover, cloud speed,
rotation speed, sun angle, atmosphere strength, and a quality selector. The planet updates live
while dragging a slider (lower quality while dragging is fine).

Presets: Earth-like (default at load), desert world, ice world, ocean world with islands, volcanic
world (dark rock, glowing lava cracks instead of oceans).

Extras: the current parameters are written to the URL hash and restored from it; a "Save PNG"
button; a small info box with the seed, land percentage and the dominant biome.

Acceptance checklist:
- the same seed and parameters always produce the same planet;
- there are no seams anywhere on the sphere;
- the night side shows city lights only over land;
- the page stays responsive while rotating.

Deliver the one file `procedural_planet_{{MODEL_ID}}_01.html`.
```

## Benchmark: Single-file apps

### CircuitSmith - digital logic simulator

`single-file-app-circuitsmith` - Digital logic simulator: draggable gates/flip-flops/adders, interactive wires, state propagation, single-step, truth tables + timing diagram, save/load, examples. No libraries.

```text
Create a complete single self-contained file `circuitsmith_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, CDNs, assets or backend). Build a digital logic circuit simulator.

Provide a visual editor with draggable components, input/output pins, interactive wires, wire
routing, pan/zoom, snap-to-grid, multi-selection, copy/paste, undo/redo, rotation and deletion.

Components: input switch, push button, clock, constants, NOT, AND, NAND, OR, NOR, XOR, XNOR,
tri-state buffer, LED, seven-segment display, multiplexer/demultiplexer, half and full adders,
D and JK flip-flops, register and counter.

The engine must propagate digital states, support 0/1/undefined and high-impedance, detect unstable
feedback with an iteration limit, simulate clocks, visualize wire states, and support single-cycle
stepping.

Add truth-table generation, timing diagrams, a configurable clock, probes, a component inspector
and circuit validation. Provide example circuits (half adder, 4-bit adder, binary counter). Support
save/load via localStorage and JSON import/export. Every visible control must work; no fake
simulation states. Deliver the one file `circuitsmith_{{MODEL_ID}}_01.html`.
```

### Data Observatory - analysis workbench

`single-file-app-data-observatory` - Data-analysis workbench: CSV/JSON import, typed columns, filter/pivot, self-drawn charts (line/bar/scatter/histogram/pie) + dashboard panels, stats, export. No chart libraries.

```text
Create a complete single self-contained file `website_app_data_observatory_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript
inline; no external libraries, charting packages or backend). Build an interactive data-analysis
workbench.

Let the user paste CSV data, upload CSV or JSON, or generate sample datasets; inspect and edit
inferred column types; handle missing values; sort, filter, search; create calculated columns using
a safe expression subset (do NOT use unrestricted eval); group, aggregate and build pivot summaries;
and export the transformed data.

Implement charts using canvas or SVG only: line, bar, stacked bar, scatter, histogram, heat map and
pie/donut, with tooltips, legends, zoom, selection and responsive resizing. Add a dashboard editor
where panels can be added, moved, resized and removed.

Add descriptive statistics (min, max, mean, median, standard deviation, percentiles, unique and
missing counts, correlations). Support at least 10,000 rows without freezing (use chunked
processing where needed). Persist dashboards and settings via localStorage and support JSON
import/export. Deliver the one file `website_app_data_observatory_{{MODEL_ID}}_01.html`.
```

### Invoice Pilot - invoicing SPA

`single-file-app-invoice-pilot` - Invoicing SPA: clients + invoices, live net/VAT/gross line items, statuses, print/PDF via @media print, JSON export/import, validation + toasts. Hash routing + localStorage.

```text
Create a complete single self-contained file `invoice_pilot_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no frameworks or external libraries, no build step). Build "INVOICE PILOT", a clients + invoices
app as a single-page app with hash routing and localStorage persistence. It must work by opening
the file directly in a browser.

Routes: `#/dashboard`, `#/clients`, `#/client/:id`, `#/invoices`, `#/invoice/new`,
`#/invoice/:id`, `#/settings`.

Features:
- Clients CRUD (name, email, address, tax id, notes).
- An invoice builder with a line-items table (description, qty, unit price, VAT rate, discount) and
  live net / VAT / gross totals.
- Invoice statuses Draft / Sent / Paid / Overdue (overdue computed from the due date).
- An invoice preview with a "Print / Save as PDF" button using window.print and a dedicated
  `@media print` layout that looks clean as a PDF.
- JSON export/import.
- Validation with inline errors, toasts and confirm dialogs before destructive actions.

Seed a little demo data on first load. Deliver the one file `invoice_pilot_{{MODEL_ID}}_01.html`.
```

### Project board mini (SPA)

`single-file-app-project-board` - Single-file SaaS-style SPA: hash routing, localStorage, projects/tasks CRUD, kanban board, search/filters, validation, toasts, JSON export/import, demo data.

```text
Build "PROJECT BOARD MINI" - a lightweight project and task management app - as a single
self-contained file `project_board_{{MODEL_ID}}_01.html` (HTML + CSS + vanilla JavaScript inline; no frameworks,
no external libraries, no build step). Use hash routing and persist to localStorage. It must work
by opening the file directly in a browser.

Routes: `#/dashboard`, `#/projects`, `#/project/:id`, `#/tasks`, `#/task/new`, `#/task/:id`,
`#/settings`.

Features:
- Dashboard with summary cards (total projects, open/overdue/completed tasks) and recent tasks.
- Projects CRUD (name, description, status, client, start/due dates).
- Tasks CRUD (title, description, project, assignee, priority, status, due date).
- Kanban board on the project page with columns Todo / In Progress / Review / Done, with
  controls to move tasks between columns.
- Search and filters on the tasks page (by project, status, priority; sort by due date/priority).
- Required-field validation with inline errors.
- Toast notifications and confirm dialogs; empty states.
- Settings: reset demo data, export all data as JSON, import JSON.
- Seed realistic demo data on first load (a few projects, a dozen tasks, some overdue).

Deliver the one file `project_board_{{MODEL_ID}}_01.html`. No console errors.
```

### Signal Forge - modular synth + sequencer

`single-file-app-signal-forge` - Web Audio modular synth + 16-step sequencer: oscillators/ADSR/filters/FX, 8 tracks, keyboard, oscilloscope + spectrum, presets, save/load. Audio on user gesture. Stress case.

```text
Create a complete single self-contained file `website_app_signal_forge_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, samples or assets). Build a Web Audio modular synthesizer and music
sequencer.

Using the Web Audio API implement: multiple oscillators (sine, square, triangle, sawtooth, noise),
ADSR envelopes, low/high/band-pass filters, LFO modulation, delay, distortion, a compressor, a
generated reverb impulse, master volume, and polyphonic playback with voice stealing.

Add a 16-step sequencer with at least eight tracks; each track has note or drum mode, mute/solo,
volume, pan, probability, velocity and per-step parameter locks. Add a piano keyboard, computer
keyboard input, tempo, swing, pattern length and chaining, a playback position and a metronome.

Provide oscilloscope and frequency-spectrum visualizers on canvas, a settled envelope preview and
an active-voice count. Generate drum sounds procedurally (no files). Add presets and save/load via
localStorage plus JSON import/export.

Audio must start only after a user interaction, with no clicks or unstable gain changes. The layout
fills the viewport and stays usable on smaller screens.
Deliver the one file `website_app_signal_forge_{{MODEL_ID}}_01.html`.
```

### Spreadsheet with a real formula engine

`single-file-app-spreadsheet-engine` - Single-file spreadsheet: 26x100 grid, formula engine with ranges and functions, dependency-driven recalculation, cycle and error reporting, undo/redo, CSV, localStorage.

```text
Create a complete single self-contained file `spreadsheet_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, CDNs, assets or backend).
Build a working spreadsheet with a real formula engine.

The grid has 26 columns (A to Z) and 100 rows, with a column and row header, a selected cell, a visible
formula bar and in-cell editing.
Keyboard navigation must work: arrows, Tab, Enter, Escape to cancel an
edit, Delete to clear, and a range selection with Shift plus arrows.

A cell holds a literal (number or text) or a formula starting with `=`.
The formula language supports
numbers, strings, the operators + - * / ^ and parentheses, comparisons, single cell references such as A1,
ranges such as B2:B10, and the functions SUM, AVG, MIN, MAX, COUNT and IF.

Build a dependency graph between cells: editing one cell recalculates only the cells that depend on it,
not the whole sheet.
Detect circular references and show `#CYCLE` in every cell of the cycle instead of
hanging.
A reference to an invalid cell shows `#REF`, a division by zero shows `#DIV/0`, and a formula that
cannot be parsed shows `#ERROR`, each with the underlying cause visible somewhere in the interface.

Add multi-level undo and redo for edits, clears and pastes, copy and paste of a range, import from pasted
CSV text and export of the sheet to CSV, and persistence of the whole sheet in localStorage so a reload
restores it.
Every visible control must work and every displayed value must come from the engine, never
from a hardcoded table. Deliver the one file `spreadsheet_{{MODEL_ID}}_01.html`.
```

### Own language playground with turtle graphics (self-tested)

`single-file-app-lang-playground` - A small programming language implemented from scratch (tokenizer, parser to AST, tree-walking interpreter with closures and recursion), editor with highlighting, console, turtle graphics canvas and example programs; interpreter verified in Node before delivery.

```text
Design and implement a small programming language with a playground, in a single self-contained
file (no external libraries).

Language: numbers, strings, booleans, lists and maps; variables (`let`), arithmetic and comparison
with correct precedence, `if/else`, `while`, `for x in list`, functions with closures and recursion,
`return`, and built-ins `print`, `len`, `push`, `range`, `str`, plus turtle commands `forward`,
`back`, `left`, `right`, `penup`, `pendown`, `color`. Implement a tokenizer, a recursive-descent
parser that builds an AST, and a tree-walking interpreter. Errors (syntax and runtime) must report
the line and column. Infinite loops must not hang the page: stop after a step budget with an error.

Playground UI: a code editor with line numbers and syntax highlighting, Run and Stop buttons, a
console panel for output and errors (clicking an error jumps to its line), a canvas for turtle
graphics with an animated turtle and an adjustable drawing speed, and an AST viewer tab. Provide at
least six example programs in a dropdown, among them recursive factorial and fibonacci, FizzBuzz, a
recursive fractal tree, a Koch snowflake and a colorful spiral. The fractal tree loads and runs at
start. The editor content is saved to localStorage.

Verification is part of the job. Keep the tokenizer, parser and interpreter in plain JavaScript
that does not touch the DOM, so the same code can run in Node. Before you finish, write a Node
script that runs every example program plus at least ten small test programs with known output
(precedence, closures, recursion, string and list operations, an error with its line number), and
check the output. Run it, fix the interpreter until everything passes, and report the result in
your last message.

Deliver the one file `lang_playground_{{MODEL_ID}}_01.html`.
```

### Pathfinding and maze lab

`single-file-app-pathfinding-lab` - Grid lab: animated maze generation (three algorithms), walls and weighted terrain painted with the mouse, and a side-by-side race of BFS, Dijkstra, greedy best-first and A* with step-by-step animation and statistics.

```text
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
```

### Diagram studio with routed connectors

`single-file-app-diagram-studio` - Diagramming app on an infinite canvas: shapes, text, orthogonal connectors routed around shapes, snapping, alignment guides, groups, multi-select, undo and redo, minimap, save, SVG and PNG export.

```text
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
```

### Layered photo editor

`single-file-app-photo-lab` - Image editor with layers and blend modes, own convolution filters, curves and levels with histogram, selections with feathering, brush, clone and text tools, non-destructive adjustments, history and export; works on a generated demo image.

```text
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
```

### Regex engine with automaton visualizer (self-tested)

`single-file-app-regex-machine` - Own regular expression engine: parser to AST, Thompson NFA, subset-construction DFA and minimization, drawn as animated state graphs with step-by-step matching; verified in Node against JavaScript RegExp.

```text
Build a regular expression engine with a visualizer in a single self-contained file (no external libraries;
do not use JavaScript's RegExp to do
the matching).

Engine: a parser for a regex subset (literals, `.`, character classes with ranges and negation,
escapes `\d \w \s`, groups, alternation `|`, `*`, `+`, `?`, and counted repetition `{m,n}`) that
builds an AST and reports syntax errors with a position. Compile the AST to an NFA with Thompson's
construction, convert it to a DFA with the subset construction, and minimize the DFA (Hopcroft or
Moore). Match whole strings and search for all matches in a text.

Visualizer: show the AST as a tree, and the NFA, the DFA and the minimized DFA as state graphs with
a readable automatic layout (layered or force-directed), labeled edges, start and accepting states.
Step-by-step matching animates the active state set on the NFA and the current state on the DFA as
each character is consumed, with play, pause, step and speed.
Show the state count of each automaton.

Workbench: a pattern field and a test text area where all matches are highlighted live, a list of
test strings with pass or fail marks, a library of example patterns (email, date, hex color,
identifier, binary numbers divisible by 3), and export of a graph as SVG.

Verification is part of the job. Keep the engine in plain JavaScript that does not touch the DOM, so
the same code can run in Node. Before you finish, write a Node script that compares your engine with
JavaScript's RegExp (anchored with ^ and $) on at least 100 pattern and input pairs, including
edge cases (empty string, nested quantifiers, alternation inside groups, classes with ranges), and
checks that the minimized DFA gives the same answers as the NFA. Run it, fix what fails, and report
the results in your last message.

Deliver the one file `regex_machine_{{MODEL_ID}}_01.html`.
```

### Mini operating system in the browser

`single-file-app-mini-os` - Original browser desktop OS: boot and login screens, window manager, taskbar and start menu, shared file system in localStorage, and ten cooperating apps (files, notepad, terminal, paint, calculator, image viewer, music player, settings, task manager, game).

```text
Build a small operating system that runs in the browser,
in a single self-contained file (no external libraries, no image files, no network).
Give it your
own name and visual style; do not imitate an existing operating system's branding.

Core:
- A boot screen with a short animated start sequence, then a login screen. On first start the user
  creates an account (name and password, stored hashed in localStorage).
- A desktop with icons for apps and files, selectable wallpapers (generated in code), and a context
  menu (new folder, new text file, refresh, settings).
- A window manager: windows can be dragged, resized from edges and corners, minimized, maximized,
  restored, closed, snapped to the left or right half by dragging to the screen edge, and brought to
  the front on click. Several windows of different apps can be open at once.
- A taskbar with a start menu (app list with search), buttons for open windows, a clock, and a
  notification area with toast notifications.
- A shared hierarchical file system persisted in localStorage, with folders, text files, images and
  a trash. Every app reads and writes the same file system.
- Keyboard shortcuts: switch windows, close the active window, open the start menu.

Apps, each in its own window:
- File manager: folder tree, icon and list views, create, rename, copy, move (also by drag and
  drop), delete to trash and restore, open a file in the right app by double click.
- Notepad: open, edit and save text files, save as, find, word count, unsaved-changes warning.
- Terminal: `help`, `ls`, `cd`, `pwd`, `cat`, `mkdir`, `touch`, `rm`, `mv`, `cp`, `echo` with `>`
  and `>>`, `clear`, `date`, `whoami`, `open <file>`, command history with arrow keys and Tab
  completion of paths; it works on the same file system.
- Paint: brush, line, rectangle, ellipse, fill, eraser, colors and sizes, undo, save the image into
  the file system.
- Calculator: standard and scientific modes, keyboard input.
- Image viewer: opens images saved by Paint, zoom, next and previous, slideshow.
- Music player: a few melodies generated with the Web Audio API, playlist, play, pause, next,
  volume, and a live visualizer.
- Settings: wallpaper, light and dark theme, accent color, icon size, change password; changes apply
  to the whole system at once.
- Task manager: running apps with fake CPU and memory use, end task, and a live usage chart.
- A small game of your own design.

Everything persists across a page reload: files, settings, and which windows were open with their
positions. A "log out" and a "shut down" option in the start menu.

Deliver the one file `mini_os_{{MODEL_ID}}_01.html`.
```

## Benchmark: Websites

### Website Museum Night

`website-museum-night` - MUSEUM NIGHT - cinematic event landing + .ics generator

```text
Create a production-ready single-file website in one html file.

GOAL
Build a premium event landing page for **“ARTIFACT:
Museum Night”** - a ticketed night museum event with ticket selection, but no real payment.

TECH / STRICT
- One html file only.
- HTML, CSS, and Vanilla JavaScript only.
- No frameworks.
- No libraries.
- Inline CSS and inline JS.
- Remote images are allowed.
- Must work by opening the file directly in a browser.

DESIGN DIRECTION
Create a visually striking cinematic museum-night website.

The design should feel like:
- luxury museum after dark
- velvet darkness
- golden spotlights
- quiet mystery
- art-house cinema
- premium cultural event

Visual style:
- dark velvet / near-black background
- deep burgundy and midnight navy gradients
- soft spotlight effects
- elegant serif headlines
- modern readable sans-serif body text
- thin gold dividers
- subtle grain/noise overlay using CSS only
- large editorial hero layout
- asymmetric image cards
- glass-like dark panels
- premium ticket cards
- smooth hover states
- scroll reveal animations
- strong typography hierarchy

Color palette:
- Background: `#070506`
- Velvet: `#1a0710`
- Burgundy: `#3a0f1d`
- Midnight navy: `#07111f`
- Gold: `#d6ad60`
- Soft gold: `#f3d79b`
- Ivory text: `#f8efe2`
- Muted text: `#b9a999`
- Panel: `rgba(255, 244, 220, 0.06)`
- Border: `rgba(214, 173, 96, 0.28)`

TYPOGRAPHY
Use CSS font stacks only:
- Headlines: `Georgia`, `Times New Roman`, serif
- Body: `Inter`, `system-ui`, `Segoe UI`, sans-serif

LAYOUT
Single-page landing with sticky navbar and smooth scrolling.

SECTIONS

1. Navbar
- Logo: ARTIFACT
- Links:
  - Program
  - Artists
  - Venue
  - Tickets
  - FAQ
- CTA button: “Get Tickets”
- Active nav state while scrolling
- Mobile responsive menu

2. Hero
- Full cinematic hero section
- Large serif headline:
  “Museum Night, Reimagined”
- Event name:
  “ARTIFACT: Museum Night”
- Date/time/place:
  - 18 October 2026
  - 19:00-02:00
  - The Old Gallery, Warsaw
- CTAs:
  - Get Tickets
  - Save to Calendar
- Hero image:
  `https://source.unsplash.com/featured/2400x1400?museum,night`
- Add dark overlay and spotlight gradient
- Add small event metadata badges

3. Concept / Intro
- Short editorial paragraph about the event
- 3 feature cards:
  - After-hours exhibitions
  - Live performances
  - Guided hidden-room tours

4. Program Timeline
Hour-by-hour vertical timeline:
- 19:00 - Doors Open
- 19:30 - Curator Welcome
- 20:00 - Hidden Collection Tour
- 21:00 - Live Ambient Performance
- 22:00 - Sculpture Hall Projection
- 23:00 - Artist Talk
- 00:00 - Midnight Gallery Walk
- 01:00 - Closing Sound Session

Each timeline item should have:
- time
- title
- short description
- location tag

5. Artists / Speakers
Show 8 artist/speaker cards.

Each card:
- image
- name
- role
- short teaser
- “View details” button

Use these images:
1. `https://source.unsplash.com/featured/1200x900?gallery,art`
2. `https://source.unsplash.com/featured/1200x900?exhibition,lights`
3. `https://source.unsplash.com/featured/1200x900?sculpture,museum`
4. `https://source.unsplash.com/featured/1200x900?museum,crowd`
5. `https://source.unsplash.com/featured/1200x900?art,installation`
6. `https://source.unsplash.com/featured/1200x900?theater,stage`

Reuse images if needed.

Artist modal:
- accessible modal
- name
- role
- image
- longer bio
- session time
- close button
- close on ESC
- close on backdrop click

6. Venue
Venue section should include:
- venue name
- address
- travel tips
- accessibility notes
- parking / public transport notes

Add a simple inline SVG map mock:
- gallery block
- nearby street lines
- metro/bus marker
- entrance marker
- gold route line

7. Ticket Tiers
Show 3 premium ticket cards:

Tier 1:
- Night Pass
- €29
- Entry after 19:00
- Main exhibition access
- Program access

Tier 2:
- Curator Pass
- €59
- Everything in Night Pass
- Hidden collection tour
- Reserved artist talk seating

Tier 3:
- Patron Pass
- €129
- Everything in Curator Pass
- VIP lounge access
- Signed event print
- Priority entrance

Each card:
- select tier button
- recommended badge for Curator Pass
- hover highlight

Ticket modal checkout mock:
- selected tier
- attendee name
- email
- number of tickets
- total price
- checkbox for terms
- confirm reservation button
- validation
- success message / toast
- no real payment

8. FAQ Accordion
Include at least 6 questions:
- Is payment processed on this page?
- Can I arrive late?
- Are photos allowed?
- Is the venue accessible?
- Can I change my ticket tier?
- How do I save the event to my calendar?

9. Newsletter
- Email input
- Submit button
- Inline validation
- Toast after signup

10. Footer
- ARTIFACT logo
- event credits
- social-style text links
- copyright
- small note: “Demo landing page - no real ticket purchase.”

SPECIAL FEATURE - SAVE TO CALENDAR
Add a “Save to Calendar” button.

Requirements:
- Generate a downloadable `.ics` file client-side using JavaScript.
- Event title:
  `ARTIFACT: Museum Night`
- Start:
  `20261018T190000`
- End:
  `20261019T020000`
- Location:
  `The Old Gallery, Warsaw`
- Description:
  `A cinematic after-hours museum event with exhibitions, performances, talks, and guided tours.`
- File name:
  `artifact-museum-night.ics`
- Use a Blob and temporary download link.
- The button must work without backend.

INTERACTIONS / POLISH
- Smooth scroll for nav links.
- Active nav state.
- Scroll reveal animations.
- Accessible modals.
- FAQ accordion.
- Toast notifications.
- Ticket tier selection modal.
- Form validation.
- Mobile responsive layout.
- Buttons must have visible hover/focus states.
- No console errors.

SEO / META
Include:
- title
- meta description
- Open Graph title
- Open Graph description
- Open Graph image
- simple inline SVG favicon using data URI

IMAGERY
Hero:
`https://source.unsplash.com/featured/2400x1400?museum,night`

Gallery images:
1. `https://source.unsplash.com/featured/1200x900?gallery,art`
2. `https://source.unsplash.com/featured/1200x900?exhibition,lights`
3. `https://source.unsplash.com/featured/1200x900?sculpture,museum`
4. `https://source.unsplash.com/featured/1200x900?museum,crowd`
5. `https://source.unsplash.com/featured/1200x900?art,installation`
6. `https://source.unsplash.com/featured/1200x900?theater,stage`

ACCEPTANCE CRITERIA
- One working html file.
- No external libraries.
- Remote images load correctly.
- Sticky navbar works.
- Active nav state works.
- Hero looks cinematic and premium.
- Program timeline is visible and readable.
- 8 artist/speaker cards exist.
- Artist modal works.
- Venue section includes inline SVG map mock.
- 3 ticket tiers exist.
- Ticket modal checkout mock works.
- FAQ accordion works.
- Newsletter form validates email.
- Toast notifications appear.
- `.ics` file downloads correctly.
- Page is responsive on mobile.
- No console errors.

DELIVERABLE
- Save the implementation to the file "website_museum_{{MODEL_ID}}_01.html"
- Create a production-ready single-file website in one html file.
```

### Cafe website (Pod Bukiem)

`website-site-cafe` - Polish single-file cafe landing page: sticky nav + CTA, hero + USP, offer (menu/promotions/reservations/catering/location/hours), social proof, gallery, About, FAQ, schema.org footer, accessible.

```text
Create a modern, sales-oriented website for the Polish cafe "Pod Bukiem" as a single
self-contained file `site-cafe_lipa_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline; no frameworks or external
libraries).

The visible site content and copy must be in Polish (it is a Polish cafe); keep code identifiers
in English. Present the cafe's offer and convey its unique atmosphere. Design desktop and
mobile-first versions following modern UX/UI, performance, SEO and accessibility best practices
(WCAG 2.2 AA), with persuasive Polish microcopy.

Include:
- sticky navigation with a CTA,
- a hero section with a value proposition and a USP,
- the offer: menu, promotions, reservations, catering/events, location, opening hours,
- social proof (reviews/ratings),
- a gallery,
- an "About" ("O nas") section,
- an FAQ,
- a footer with schema.org structured data (JSON-LD).

Add Open Graph meta tags, a favicon, semantic markup and aria-labels. Deliver everything in the
one file `site-cafe_lipa_{{MODEL_ID}}_01.html`.
```

### Aurora Luxe Travel (single-file)

`website-web-aurora` - Dark luxury single-file travel landing page: glass navbar+CTA, animated hero, destinations grid with accessible modal, tiers, carousel, validated form + toast, IntersectionObserver reveals, active-nav.

```text
Create a production-ready, visually striking single-file website in one `web_aurora_compact_{{MODEL_ID}}_01.html` using
only HTML + CSS + vanilla JavaScript (inline; no external JS/CSS libraries, no build tools). It
must work by opening the file in a browser.

Brand: "AURORA LUXE TRAVEL" - ultra-premium concierge trips. Futuristic luxury look: dark mode,
glassmorphism, neon accents, animated gradients, premium typography (system fonts). Respect
prefers-reduced-motion and accessibility.

Sections:
- Skip link + sticky glass navbar (logo + anchors + CTA "Request Itinerary").
- Hero: big headline, subtext, primary + secondary CTAs, animated gradient overlay.
- Destinations grid (6 cards: name, region, vibe, "from EUR X"); a card opens an accessible modal
  with details (focus trap, ESC to close).
- Signature experiences, membership tiers (3), a testimonials carousel (vanilla, keyboard
  accessible).
- Concierge form (name, email, dates, travelers, budget, notes) with client validation, inline
  errors, and a submit toast.
- Footer.

Polish: section reveal on scroll via IntersectionObserver, active-section highlight in the navbar,
a floating CTA on mobile, SEO meta + inline SVG favicon.

Deliver the one file `web_aurora_compact_{{MODEL_ID}}_01.html`.
```

### Tatra hiking guide with real photos

`website-tatra-trails` - Polish-language hiking guide to the Tatra mountains built around eleven real Wikimedia Commons photos: full-bleed hero, trail finder with filters, SVG elevation profiles, summer/winter switch, lightbox gallery, safety section and a complete credits section.

```text
Build a hiking guide website for the Polish Tatra mountains in a single self-contained file
(HTML, CSS and JavaScript, no frameworks or libraries). All visible text is in Polish.

Use these real photos:
- https://thumb.wikimedia.org/wikipedia/commons/thumb/e/e9/Tatry_-_panorama_z_Polskiego_Spiszu.jpg/1280px-Tatry_-_panorama_z_Polskiego_Spiszu.jpg
  Panorama Tatr z Polskiego Spiszu (hero,
  very wide) | Qvidemus | CC BY 3.0 | https://commons.wikimedia.org/wiki/File:Tatry_-_panorama_z_Polskiego_Spiszu.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/7/71/Morskie_Oko_o_poranku.jpg/1280px-Morskie_Oko_o_poranku.jpg
  Morskie Oko o poranku, odbicie szczytów w wodzie | Aneta Pawska | CC BY 3.0 |
  https://commons.wikimedia.org/wiki/File:Morskie_Oko_o_poranku.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/6/60/Frozen_Morskie_Oko_2019.jpg/1280px-Frozen_Morskie_Oko_2019.jpg
  Zamarznięte Morskie Oko zimą | kallerna | CC BY-SA 4.0 | https://commons.wikimedia.org/wiki/File:Frozen_Morskie_Oko_2019.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/2/28/Ko%C5%9Bcielec_view_2.jpg/1280px-Ko%C5%9Bcielec_view_2.jpg
  Kościelec zimą | kallerna | CC BY-SA 4.0 | https://commons.wikimedia.org/wiki/File:Ko%C5%9Bcielec_view_2.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/3/37/Giewont%2C_Tatry%2C_20210906_1101_2347.jpg/1280px-Giewont%2C_Tatry%2C_20210906_1101_2347.jpg
  Giewont latem, szlak w kosodrzewinie | Jakub Hałun | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Giewont,_Tatry,_20210906_1101_2347.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/9/9d/20161230_Kasprowy_Wierch_2443.jpg/1280px-20161230_Kasprowy_Wierch_2443.jpg
  Kasprowy Wierch zimą, stacja kolejki | Jakub Hałun | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:20161230_Kasprowy_Wierch_2443.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/0c/Dolina_Pi%C4%99ciu_Staw%C3%B3w_Polskich%2C_Tatry%2C_20201010_0940_1787.jpg/1280px-Dolina_Pi%C4%99ciu_Staw%C3%B3w_Polskich%2C_Tatry%2C_20201010_0940_1787.jpg
  Dolina Pięciu Stawów Polskich | Jakub Hałun | CC BY-SA 4.0 |
  https://commons.wikimedia.org/wiki/File:Dolina_Pi%C4%99ciu_Staw%C3%B3w_Polskich,_Tatry,_20201010_0940_1787.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c8/Hala_G%C4%85sienicowa_-_sierpie%C5%84.jpg/1280px-Hala_G%C4%85sienicowa_-_sierpie%C5%84.jpg
  Hala Gąsienicowa w sierpniu, szałasy i wierzbówka | Aneta Pawska | CC BY 3.0 |
  https://commons.wikimedia.org/wiki/File:Hala_G%C4%85sienicowa_-_sierpie%C5%84.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/4/4e/Winter_in_Tatry_Mountains_-_Poland.jpg/1280px-Winter_in_Tatry_Mountains_-_Poland.jpg
  Zimowe granie Tatr Zachodnich | Radek Kucharski | CC BY 4.0 |
  https://commons.wikimedia.org/wiki/File:Winter_in_Tatry_Mountains_-_Poland.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/8/89/Tatra_Chamois.jpg/1280px-Tatra_Chamois.jpg
  Kozica tatrzańska | Jakub Fryš | CC BY-SA 4.0 | https://commons.wikimedia.org/wiki/File:Tatra_Chamois.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a5/Nosal_i_widok_na_Tatry.jpg/1280px-Nosal_i_widok_na_Tatry.jpg
  Nosal i Zakopane o zmierzchu | Qvidemus | CC BY 3.0 | https://commons.wikimedia.org/wiki/File:Nosal_i_widok_na_Tatry.jpg

Every image is hot-linked from Wikimedia Commons; the lines give the image URL, then a caption,
the author, the license and the source page. Use the URLs exactly as given, never download or
re-host them, and always set width, height or aspect-ratio so the layout does not jump while they
load. Show a visible credits section that names the author, the license and links to the source
page of every image (Creative Commons licenses require this). Give each image a meaningful alt text.
If an image fails to load, show a styled placeholder with its caption instead of a broken icon.

Sections:
- Hero: the panorama as a full-bleed background with a slow parallax or Ken Burns effect, a
  headline, a short intro and a call to action that scrolls to the trail finder.
- Trail finder: at least eight real Tatra trails (for example Morskie Oko from Palenica
  Białczańska, Giewont from Kuźnice, Kasprowy Wierch, Dolina Pięciu Stawów, Kościelec, Rysy) as
  cards with a photo from the list, difficulty, distance, ascent, time and season. Filters for
  difficulty, duration and season, sorting, and a search field; the count of results updates live.
- Trail detail: clicking a card opens a panel with a description, an elevation profile drawn as
  inline SVG from a list of points (hovering shows height and distance), a list of waypoints and
  the photo.
- Summer and winter switch: a toggle that swaps the hero and the card photos to the winter ones
  where they exist, changes the color theme, and shows winter warnings (avalanche risk).
- Gallery: a responsive masonry grid of all photos with a lightbox (next, previous, Esc, arrow keys,
  swipe on touch, caption and credit under the photo).
- Wildlife and rules of the national park (with the chamois photo), and a safety section with the
  mountain rescue number 985 and 601 100 300.
- Credits section and footer.

Quality: responsive from 360 px phones to wide screens, sticky navigation that highlights the current
section, smooth scrolling, keyboard accessible, lazy loading of images below the fold, good contrast.

Use file name "tatra_trails_{{MODEL_ID}}_01.html".
```

### Virtual museum of public-domain masterpieces

`website-virtual-museum` - Immersive online exhibition of eleven public-domain paintings from Wikimedia Commons: themed rooms, deep-zoom viewer, detail hotspots, timeline, comparison slider, read-aloud audio guide, favorites and credits.

```text
Build an immersive online exhibition of public-domain masterpieces in a single self-contained file
(HTML, CSS and JavaScript, no frameworks or libraries). The text is in English.

Use these paintings:
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/0f/1665_Girl_with_a_Pearl_Earring.jpg/1280px-1665_Girl_with_a_Pearl_Earring.jpg
  Johannes Vermeer, Girl with a Pearl Earring, c.
  1665, Mauritshuis | Johannes Vermeer | Public domain |
  https://commons.wikimedia.org/wiki/File:1665_Girl_with_a_Pearl_Earring.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/b/b9/Caspar_David_Friedrich_-_Wanderer_above_the_sea_of_fog.jpg/1280px-Caspar_David_Friedrich_-_Wanderer_above_the_sea_of_fog.jpg
  Caspar David Friedrich, Wanderer above the Sea of Fog, c.
  1818, Hamburger Kunsthalle | Caspar David Friedrich | Public domain |
  https://commons.wikimedia.org/wiki/File:Caspar_David_Friedrich_-_Wanderer_above_the_sea_of_fog.jpg
- https://upload.wikimedia.org/wikipedia/commons/f/f3/Gustav_Klimt_016.jpg
  Gustav Klimt, The Kiss, 1907-1908, Belvedere,
  Vienna | Gustav Klimt | Public domain | https://commons.wikimedia.org/wiki/File:Gustav_Klimt_016.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/3/38/Jan_Matejko%2C_Bitwa_pod_Grunwaldem.jpg/1280px-Jan_Matejko%2C_Bitwa_pod_Grunwaldem.jpg
  Jan Matejko, Battle of Grunwald, 1878,
  National Museum in Warsaw | Jan Matejko | Public domain |
  https://commons.wikimedia.org/wiki/File:Jan_Matejko,_Bitwa_pod_Grunwaldem.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/2/20/Johannes_Vermeer_-_Het_melkmeisje_-_Google_Art_Project.jpg/1280px-Johannes_Vermeer_-_Het_melkmeisje_-_Google_Art_Project.jpg
  Johannes Vermeer, The Milkmaid, c.
  1658, Rijksmuseum | Johannes Vermeer | Public domain |
  https://commons.wikimedia.org/wiki/File:Johannes_Vermeer_-_Het_melkmeisje_-_Google_Art_Project.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/e/ec/Mona_Lisa%2C_by_Leonardo_da_Vinci%2C_from_C2RMF_retouched.jpg/1280px-Mona_Lisa%2C_by_Leonardo_da_Vinci%2C_from_C2RMF_retouched.jpg
  Leonardo da Vinci, Mona Lisa, c.
  1503-1519, Louvre | Leonardo da Vinci | Public domain |
  https://commons.wikimedia.org/wiki/File:Mona_Lisa,_by_Leonardo_da_Vinci,_from_C2RMF_retouched.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/0b/Sandro_Botticelli_-_La_nascita_di_Venere_-_Google_Art_Project_-_edited.jpg/1280px-Sandro_Botticelli_-_La_nascita_di_Venere_-_Google_Art_Project_-_edited.jpg
  Sandro Botticelli, The Birth of Venus, c.
  1485, Uffizi | Sandro Botticelli | Public domain |
  https://commons.wikimedia.org/wiki/File:Sandro_Botticelli_-_La_nascita_di_Venere_-_Google_Art_Project_-_edited.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/9/94/The_Nightwatch_by_Rembrandt_-_Rijksmuseum.jpg/1280px-The_Nightwatch_by_Rembrandt_-_Rijksmuseum.jpg
  Rembrandt, The Night Watch, 1642, Rijksmuseum | Rembrandt | Public domain |
  https://commons.wikimedia.org/wiki/File:The_Nightwatch_by_Rembrandt_-_Rijksmuseum.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/3/30/The_Fighting_Temeraire%2C_JMW_Turner%2C_National_Gallery.jpg/1280px-The_Fighting_Temeraire%2C_JMW_Turner%2C_National_Gallery.jpg
  J.
  M.
  W.
  Turner, The Fighting Temeraire, 1839, National Gallery, London | J.
  M.
  W.
  Turner | Public domain | https://commons.wikimedia.org/wiki/File:The_Fighting_Temeraire,_JMW_Turner,_National_Gallery.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/5/58/J%C3%B3zef_Che%C5%82mo%C5%84ski_-_Indian_summer_-_Google_Art_Project.jpg/1280px-J%C3%B3zef_Che%C5%82mo%C5%84ski_-_Indian_summer_-_Google_Art_Project.jpg
  Józef Chełmoński, Indian Summer, 1875,
  National Museum in Warsaw | Józef Chełmoński | Public domain |
  https://commons.wikimedia.org/wiki/File:J%C3%B3zef_Che%C5%82mo%C5%84ski_-_Indian_summer_-_Google_Art_Project.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/2/2d/Wyspianski%2C_Planty_o_swicie%2C_1894.jpg/1280px-Wyspianski%2C_Planty_o_swicie%2C_1894.jpg
  Stanisław Wyspiański, Planty at Dawn, 1894,
  National Museum in Kraków | Stanisław Wyspiański | Public domain |
  https://commons.wikimedia.org/wiki/File:Wyspianski,_Planty_o_swicie,_1894.jpg

Every image is hot-linked from Wikimedia Commons; the lines give the image URL, then a caption,
the author, the license and the source page. Use the URLs exactly as given, never download or
re-host them, and always set width, height or aspect-ratio so the layout does not jump while they
load. Show a visible credits section that names the author, the license and links to the source
page of every image (Creative Commons licenses require this). Give each image a meaningful alt text.
If an image fails to load, show a styled placeholder with its caption instead of a broken icon.

Experience:
- Entrance: a dark, elegant landing screen with the exhibition title, a slowly cross-fading
  selection of the paintings and an "Enter" button.
- Rooms: group the paintings into at least four themed rooms (for example Light and Silence,
  Drama and History, Gold and Myth, Romantic Landscapes). Each room is a horizontal scroller of
  framed paintings on a wall, with museum-style labels (artist, title, year, collection).
- Painting view: clicking a painting opens a full-screen viewer with smooth zoom (wheel, buttons,
  double click, pinch) and pan (drag), a minimap of the visible area, and at least three hotspots
  per painting that zoom to a detail and explain it. Write a 120 to 200 word description of each
  painting yourself, accurate to art history.
- Audio guide: a button reads the description aloud with the Web Speech API, highlighting the
  sentence being read; pause and resume.
- Timeline: all paintings on a horizontal timeline by year, with a link into the viewer.
- Compare: pick two paintings and compare them side by side or with a draggable split slider.
- Favorites: mark paintings with a heart; favorites are saved in localStorage and form a personal
  room.
- Credits section with every image's author, license and source page.

Quality: responsive, keyboard navigation in every view (arrows, Esc, +/-), focus management,
reduced motion respected, and images loaded lazily.

Use file name "virtual_museum_{{MODEL_ID}}_01.html".
```

### Space exploration scrollytelling timeline

`website-space-odyssey` - Scroll-driven story of space exploration from Sputnik to the James Webb telescope, built on thirteen public-domain NASA images from Wikimedia Commons: animated starfield, pinned scenes, distance scale, mission cards, quiz and credits.

```text
Build a scroll-driven storytelling page about the history of space exploration, in a single
self-contained file (HTML, CSS and JavaScript, no frameworks or libraries). The text is in English.

Use these images (public domain, mostly NASA):
- https://upload.wikimedia.org/wikipedia/commons/b/be/Sputnik_asm.jpg
  Sputnik 1, first artificial satellite, 1957 | NSSDC,
  NASA | Public domain | https://commons.wikimedia.org/wiki/File:Sputnik_asm.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/e/e5/Yuri_Gagarin_%281961%29_-_Restoration.jpg/1280px-Yuri_Gagarin_%281961%29_-_Restoration.jpg
  Yuri Gagarin, first human in space,
  1961 | Arto Jousi / Finnish Museum of Photography | Public domain |
  https://commons.wikimedia.org/wiki/File:Yuri_Gagarin_(1961)_-_Restoration.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/1/16/Apollo_11_Launch_-_GPN-2000-000630.jpg/1280px-Apollo_11_Launch_-_GPN-2000-000630.jpg
  Apollo 11 lifts off on a Saturn V,
  16 July 1969 | NASA | Public domain | https://commons.wikimedia.org/wiki/File:Apollo_11_Launch_-_GPN-2000-000630.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/9/98/Aldrin_Apollo_11_original.jpg/1280px-Aldrin_Apollo_11_original.jpg
  Buzz Aldrin on the Moon, Apollo 11,
  1969 | Neil Armstrong | Public domain | https://commons.wikimedia.org/wiki/File:Aldrin_Apollo_11_original.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a8/NASA-Apollo8-Dec24-Earthrise.jpg/1280px-NASA-Apollo8-Dec24-Earthrise.jpg
  Earthrise, seen from lunar orbit by Apollo 8,
  1968 | NASA/Bill Anders | Public domain | https://commons.wikimedia.org/wiki/File:NASA-Apollo8-Dec24-Earthrise.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/9/97/The_Earth_seen_from_Apollo_17.jpg/1280px-The_Earth_seen_from_Apollo_17.jpg
  The Blue Marble, Earth seen from Apollo 17,
  1972 | NASA / Apollo 17 crew | Public domain | https://commons.wikimedia.org/wiki/File:The_Earth_seen_from_Apollo_17.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/2/29/Voyager_spacecraft.jpg/1280px-Voyager_spacecraft.jpg
  Voyager spacecraft, launched 1977 | NASA/JPL | Public domain | https://commons.wikimedia.org/wiki/File:Voyager_spacecraft.jpg
- https://upload.wikimedia.org/wikipedia/commons/7/73/Pale_Blue_Dot.png
  Pale Blue Dot, Earth from 6 billion km by Voyager 1,
  1990 | Voyager 1 | Public domain | https://commons.wikimedia.org/wiki/File:Pale_Blue_Dot.png
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/04/International_Space_Station_after_undocking_of_STS-132.jpg/1280px-International_Space_Station_after_undocking_of_STS-132.jpg
  International Space Station, 2010 | NASA/Crew of STS-132 | Public domain |
  https://commons.wikimedia.org/wiki/File:International_Space_Station_after_undocking_of_STS-132.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/0/0d/Hubble_ultra_deep_field_high_rez_edit1.jpg/1280px-Hubble_ultra_deep_field_high_rez_edit1.jpg
  Hubble Ultra Deep Field, 2004 | NASA
  and ESA | Public domain | https://commons.wikimedia.org/wiki/File:Hubble_ultra_deep_field_high_rez_edit1.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c7/Saturn_during_Equinox.jpg/1280px-Saturn_during_Equinox.jpg
  Saturn at equinox, Cassini, 2009 | NASA / JPL / Space Science Institute | Public domain |
  https://commons.wikimedia.org/wiki/File:Saturn_during_Equinox.jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/f/f1/Pillars_of_Creation_%28NIRCam_Image%29.jpg/1280px-Pillars_of_Creation_%28NIRCam_Image%29.jpg
  Pillars of Creation, James Webb Space Telescope, 2022 | NASA, ESA, CSA,
  STScI | Public domain | https://commons.wikimedia.org/wiki/File:Pillars_of_Creation_(NIRCam_Image).jpg
- https://thumb.wikimedia.org/wikipedia/commons/thumb/4/44/NASA%E2%80%99s_Webb_Reveals_Cosmic_Cliffs%2C_Glittering_Landscape_of_Star_Birth.jpg/1280px-NASA%E2%80%99s_Webb_Reveals_Cosmic_Cliffs%2C_Glittering_Landscape_of_Star_Birth.jpg
  Cosmic Cliffs in the Carina Nebula, James Webb Space Telescope, 2022 | NASA, ESA, CSA,
  STScI | Public domain |
  https://commons.wikimedia.org/wiki/File:NASA%E2%80%99s_Webb_Reveals_Cosmic_Cliffs,_Glittering_Landscape_of_Star_Birth.jpg

Every image is hot-linked from Wikimedia Commons; the lines give the image URL, then a caption,
the author, the license and the source page. Use the URLs exactly as given, never download or
re-host them, and always set width, height or aspect-ratio so the layout does not jump while they
load. Show a visible credits section that names the author, the license and links to the source
page of every image (Creative Commons licenses require this). Give each image a meaningful alt text.
If an image fails to load, show a styled placeholder with its caption instead of a broken icon.

Experience:
- Opening: a full-screen animated starfield on a canvas (stars move with the scroll and react
  subtly to the mouse), the title, and a scroll hint.
- Timeline: the story runs from 1957 to 2022 as at least twelve chapters, one per image. Each
  chapter is a pinned scene: the photo fills the screen or a large frame, the year counts up as it
  scrolls in, and the text (written by you, accurate) appears in steps. A progress rail on the side
  shows all years and jumps to a chapter on click.
- Scale of distance: a section where scrolling travels from Earth to the Moon, Saturn, Voyager 1
  and the Carina Nebula on a logarithmic scale, with live distance in kilometers and light travel
  time.
- Mission cards: a filterable grid (crewed, robotic, telescope) with key facts for each mission.
- Pale Blue Dot moment: a quiet section that slowly zooms into the dot with a short quotation
  attributed to Carl Sagan.
- Quiz: eight questions about what the page told, with score and explanations.
- Credits section with every image's author, license and source page.

Quality: smooth 60 fps scrolling (use IntersectionObserver and requestAnimationFrame, avoid heavy
work in scroll handlers), responsive layout, a reduced-motion mode that turns animations off,
keyboard navigation of the timeline, and lazy loading of images.

Use file name "space_odyssey_{{MODEL_ID}}_01.html".
```

## Benchmark: Neural networks

### Perceptron visualizer

`neural-net-network-perceptron` - Interactive single-layer perceptron: 2D plane + live decision boundary next to a neuron diagram, train controls, live weights/bias/epoch/accuracy, random datasets, XOR note; fixed side-by-side layout.

```text
Write an interactive neural network visualization in a single self-contained file
`network_perceptron_compact_{{MODEL_ID}}_01.html` (HTML + CSS + vanilla JavaScript inline; no external libraries).

Build a visual demo of a single-layer perceptron that classifies 2D points on a coordinate plane.
Show input points from two classes with different colors. Display the perceptron as a neuron with
weighted inputs, bias, and output. Visualize the decision boundary line updating during training.
Add controls to start, pause, reset, and step through training one iteration at a time. Show
current weights, bias, learning rate, epoch number, and classification accuracy. Allow generating
random datasets and switching between linearly separable and non-separable data. Animate how the
weights change after each mistake. Add a small panel explaining why a single-layer perceptron
cannot solve XOR.

Layout: top toolbar (title, dataset preset, start/pause/step/reset, randomize); left config panel;
center workspace split into two permanently visible sections - left the 2D point plane with the
decision boundary, right the perceptron diagram (inputs, weights, bias, output); right diagnostics
panel; bottom analysis (accuracy history, mistakes, log). The plane and the schematic must stay
visible at the same time.

Deliver the one file `network_perceptron_compact_{{MODEL_ID}}_01.html`.
```

### Transformer attention visualizer

`neural-net-network-transformer` - Transformer attention visualizer: tokenize -> embeddings -> positional -> self-attention heatmap -> multi-head -> feed-forward/residual/norm -> output probabilities; step controls, architecture diagram + live stage side-by-side.

```text
Write an interactive educational visualization in a single self-contained file
`network_transformer_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline; no external libraries or CDNs).

Explain how a Transformer neural network works by showing the flow of data for a typed sentence,
step by step: tokenization, embeddings, positional encoding, self-attention (with a live attention
matrix/heatmap), multi-head attention, feed-forward layers, residual connections, layer
normalization, and final output token probabilities.

Controls: a text input with preset example sentences, play, pause, previous step, next step, reset,
an animation speed slider, a simplified/advanced toggle, and an encoder-only / decoder-only /
encoder-decoder selector.

Layout: keep a persistent architecture diagram (tokens -> embeddings -> positional -> attention
blocks -> feed-forward -> normalization -> output head) visible next to the live step visualization
at all times; do not hide the diagram behind tabs. Show Q/K/V in an understandable way, an attention
heatmap that updates live, and beginner-friendly explanations of the current stage.

Deliver the one file `network_transformer_{{MODEL_ID}}_01.html`.
```

## Benchmark: Other

### Todo App

`todo-app` - Create a simple Todo app in a single HTML file with add/complete/delete functionality.

```text
Build a Todo app in a single self-contained HTML file. Requirements:
- Add new todos
- Mark todos as complete (strikethrough)
- Delete todos
- Filter: All / Active / Completed
- Persist to localStorage

Deliver only the HTML file with JS, CSS, HTML. Use file name "todo_{{MODEL_ID}}_01.html"
```

### Neuron Growth Simulation

`neuron_growth_simulation` -

```text
Create a single self-contained HTML file using HTML, CSS, vanilla JavaScript, and dat.gui.

Requirements:
- Use one 800×800 <canvas> centered on a dark background.
- Allowed external library: dat.gui for parameter controls.
- No other external libraries, frameworks, modules, or assets.
- Everything must be inside a single HTML file.

Color style:
- Use this exact neon palette:
  - Background: #05070f
  - Background glow: #101a3a
  - Main branch color: #00e5ff
  - Secondary branch accent: #d6ff00
  - Synapse color: #ff2bd6
  - Pulse color: #fff36a
  - UI/accent color: #ffd400
  - Optional dark grid/scanline color: rgba(0, 229, 255, 0.08)
- The final look should be futuristic, high contrast, glowing, and slightly gritty.
- Use canvas shadowBlur for neon glow effects.
- Do not use images or textures.
- Do not mention any game, movie, brand, or copyrighted visual style in the generated code or comments.

GUI:
- Add a dat.gui control panel.
- Organize controls into folders:
  - Growth
  - Synapses
  - Pulses
  - Visuals
- Include controls for:
  - neuron count
  - branch growth speed
  - max branch depth
  - branch split chance
  - branch curvature
  - max branch length
  - synapse distance threshold
  - synapse glow strength
  - pulse speed
  - pulse frequency
  - pulse brightness
  - background color
  - branch color
  - accent branch color
  - synapse color
  - pulse color
- Add buttons:
  - regenerate network
  - clear canvas
  - pause/resume animation

Simulation:
- Generate 3-6 random seed neurons near the center.
- Each neuron recursively grows branching axon/dendrite lines.
- Growth should be animated step-by-step, not instant.
- Branches move in slightly random directions with smooth organic curves.
- Use quadratic curves or lightweight smoothing for organic shapes.
- Randomly vary branch thickness slightly.
- Occasionally generate smaller side branches.
- Limit recursion depth and total branch count to keep performance stable.
- Use simple lightweight logic suitable for small LLM-generated code.

Connections:
- When two branch tips come within a small distance threshold, create a synapse.
- Prevent duplicate synapses between the same nearby branches.
- Synapses should glow softly and pulse over time.
- Animate a short electric pulse traveling between connected neurons.
- Pulses should move smoothly using interpolation.
- Store the network using lightweight arrays/objects only.

After generation:
- Stop growing once the network reaches a stable size.
- Continuously animate random electrical pulses traveling through existing connections.
- Randomly activate different paths over time.
- Keep the scene alive even after growth ends.

Visual effects:
- Draw thin glowing neon branches.
- Synapses should glow brighter than branches.
- Pulses should appear as moving electric sparks.
- Add subtle bloom using shadowBlur only.
- Add a faint vignette effect around the canvas edges.
- Optionally add lightweight scanlines or subtle animated background noise using canvas only.
- Maintain smooth animation with requestAnimationFrame.

Performance:
- Keep rendering lightweight.
- Avoid expensive particle systems.
- Avoid heavy physics or pathfinding.
- Target stable real-time animation in browser.

Code structure:
- Keep the code simple and compact.
- Separate logic into:
  - setup
  - GUI setup
  - neuron growth
  - synapse detection
  - pulse animation
  - rendering
- Add short comments explaining major sections.

Output:
- Save the implementation to the file "neuron_growth_{{MODEL_ID}}_01.html"
```

### Voxel Frontier (stress)

`voxel-frontier` - Large single-file voxel survival prototype: chunked world, movement/collision/gravity, mining/placement, inventory, day/night, HUD; viewport-filling and stable (stress case).

```text
Create a complete single self-contained file `website_game_voxel_frontier_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline;
no external libraries, frameworks, CDNs, or assets). Use raw WebGL/WebGL2 or an efficient
Canvas-based pseudo-3D renderer; generate all geometry and textures procedurally.

Build a procedurally generated voxel world divided into chunks. The player explores, gathers
resources, and builds:
- chunk-based voxel terrain with a few biomes and underground caves,
- first-person or third-person movement with collision detection, gravity and jumping,
- block mining and placement, a hotbar and inventory,
- a day/night cycle and simple weather,
- an on-screen HUD (health/hunger/hotbar).

The page must fill the viewport (100vw x 100vh) and resize without resetting the world. Keep it
stable with several loaded chunks. Do not leave TODOs, placeholder buttons, or empty functions.
Prioritize a stable, playable loop over graphics.

Deliver the one file `website_game_voxel_frontier_{{MODEL_ID}}_01.html`.
```

### Sorting algorithms symphony

`animation-sorting-symphony` - Eight sorting algorithms animated side by side with sound: each comparison and swap plays a tone matching the bar height, with counters, speed control, input shapes and a race mode.

```text
Build an animated, audible sorting visualizer in a single self-contained file (HTML, CSS and
JavaScript, no external libraries).

Goal: a person who opens the page should see and hear how eight sorting algorithms differ, and be
able to race them against each other on the same data.

Algorithms (each implemented by you, stepping through its real operations):
1. Bubble sort (with early exit when a pass makes no swap).
2. Insertion sort.
3. Selection sort.
4. Merge sort (top-down, with an auxiliary array; show writes back into the main array).
5. Quick sort with a pivot choice: last element, random, or median of three.
6. Heap sort (build the max-heap, then extract).
7. Shell sort with the Ciura gap sequence.
8. Radix sort, LSD, base 10 (show the bucket pass number).
Record every compare, swap and write as an operation list (or use generator functions) so the
animation replays exactly what the algorithm did. Never call Array.prototype.sort.

Single view (default): one large panel with vertical bars. Colors: default bars in a calm blue,
bars being compared in yellow, bars being swapped or written in red, bars known to be in final
position in green. Above the bars: algorithm name, a one-line description, and its time complexity
(best, average, worst) and memory use.

Counters, updated live: comparisons, swaps, writes to the main array, array accesses, steps
played, and elapsed animation time.

Sound: a short oscillator tone (Web Audio API) for every compare or write, whose pitch maps the
value of the touched bar to 200-1200 Hz; a soft envelope so it does not click. Volume slider and a
mute toggle. Audio starts only after the first user gesture. At the end of a sort, a final sweep
plays a rising tone across all bars while they turn green from left to right.

Input: size slider from 16 to 512 (default 96), shapes: random, nearly sorted (5% of elements
displaced), reversed, few unique values (5 distinct values). A "shuffle" button makes new data of
the chosen shape.

Controls: start, pause, step one operation, reset, and a speed slider from 1 to 2000 operations per
second. Keyboard: Space start or pause, Right arrow step, R reset, M mute.

Race view: a toggle switches to a 4x2 grid of small panels, one per algorithm, all on a copy of the
same input and started together at the same speed. Each panel shows its counters; when an
algorithm finishes its panel shows its place (1st, 2nd, ...) and a final ranking table appears with
steps and comparisons.

State on load: single view, quick sort, 96 random bars, paused, with a visible "Press Space to
start" hint, so the page looks complete before any input.

Layout: header with title, a left control column (or top bar on narrow screens), the main bar
area filling the rest of the window, responsive down to 360 px width.

Acceptance checklist:
- all eight algorithms sort correctly at every size and shape;
- the counters show quick, merge and heap sort beating bubble, insertion and selection sort on 256
  random values;
- sound follows bar values and can be muted;
- race view finishes with a correct ranking.

Deliver the one file `sorting_symphony_{{MODEL_ID}}_01.html`.
```

## E2E: Platformer game

Self-contained prompts from the e2e scenarios (browser apps and games, Pixel Plumber). Scenarios that fix code from the `fixtures/` folder are left out, because without those files the prompt makes no sense. The names of the output files all use `{{MODEL_ID}}`.

### Pixel Plumber

`pixel-plumber` - Build a complete single-file retro C64 platformer with levels, enemies, a CPU racer, and multiple game modes in one HTML file.

```text
You are a senior HTML5/JavaScript game developer.
Build a complete, playable retro platformer `Pixel Plumber C64` as a single self-contained file
`pixel_plumber_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline; no external libraries, CDNs,
assets, or backend).
It must run by simply opening the file in a browser.

Style: 8-bit Commodore-64 look, pixel-art drawn in code on a `<canvas>`, low logical resolution,
limited palette, tile-based levels, simple animations, a retro HUD, and a menu screen.
The hero is a plumber-like adventurer named `Pip`; the second racer / CPU is `Zip`.
Enemies are your own characters (e.g. `Crabs`, `Bit Beetles`, `Spark Slimes`).
Collectibles are `gold bolts`.
The level exit is a glowing service gate.
Do not copy any protected names, art, or levels.

Implement a side-scrolling 2D platformer with gravity, jumping, tile collision, enemies, score, lives,
a countdown timer, level progression, and a game-over screen.

Game modes: `1 Player` (you control Pip), `1 Player + CPU` (Pip is you, Zip is AI racing to the gate),
`CPU + CPU` (both AI, demo).
A menu lets you choose mode, difficulty (`Easy`/`Normal`/`Hard`),
theme (`C64 Classic`, `Night Circuit`, `Jungle Chips`, `Ice Memory`, `Lava Core`), and a starting level.

Add at least 4 levels: `Boot Valley` (gentle start), `Crystal Cache` (caves, bigger gaps),
`Frozen Stack` (slippery platforms), `Lava Kernel` (lava + faster enemies).
Difficulty affects lives, time, enemy speed, hazard count, and the CPU's mistake rate.
The CPU must visibly work: it moves toward the gate, jumps before pits/obstacles, tries to avoid enemies,
and makes mistakes by difficulty.

Controls: A / Left = move left, D / Right = move right, W / Space / Up = jump, Escape = pause.

Prioritize a complete, stable, playable MVP over perfect physics.
Do not leave empty functions, TODOs, or descriptions instead of implementation.
Put everything in the one file `pixel_plumber_{{MODEL_ID}}_01.html`.
```

## E2E: Browser games

### 2048

`webgame-2048` - Single-file 2048: 4x4 grid, keyboard arrows and touch/swipe, correct merge rules (one merge per tile per move), animated tile spawn/slide/merge transitions, score with best score in localStorage, undo of the last move, win at 2048 with keep-playing.

```text
Create a complete single self-contained file `game_2048_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build the 2048 game.

Play on a 4x4 grid.
Move tiles with the arrow keys and with touch or pointer swipes on the board,
so it works on mobile as well as desktop.
A move slides every tile as far as it can go in that direction and merges tiles of equal value:
each tile may take part in at most one merge per move,
merges happen against the direction of travel in the correct order (the tile nearest the wall resolves first),
and two tiles never merge twice or merge with unequal values.

After every successful move spawn one new tile in a random empty cell,
a 2 with 90 percent probability and a 4 with 10 percent.
Detect game over when no move can slide or merge anything, and detect the win when a 2048 tile appears,
showing a win screen that lets the player keep playing or start over.

Animate the board properly: tiles are positioned elements that transition smoothly when sliding,
new tiles pop in with a scale animation, merged tiles get a brief pulse,
and colors follow the classic value palette.
Never flip the grid instantly in an un-animated redraw; the DOM must visibly show slides and merges.

Track the score, adding the value of every merge, and persist the best score in localStorage across sessions.
Provide undo that restores the board and score to the state before the last move
(at least one level deep) and a new game button.
Every visible control must work; no fake simulation states.
Deliver the one file `game_2048_{{MODEL_ID}}_01.html`.
```

### Breakout

`webgame-breakout` - Single-file Breakout/Arkanoid: mouse and keyboard paddle, multi-hit and unbreakable bricks, power-ups (multi-ball, wide paddle, laser, slow ball), particles, lives, score, 4+ levels with brick layouts, pause and level transition.

```text
Create a complete single self-contained file `breakout_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, CDNs, assets or backend).
Build a Breakout/Arkanoid game.

Render the playfield on a canvas with a paddle at the bottom and a ball.
Move the paddle with both the mouse and the arrow keys.
Bounce the ball correctly off walls, paddle and bricks:
the reflection off the paddle depends on where the ball hits it,
so hitting the edges sends the ball at a sharper angle.
Losing the ball below the paddle costs a life; the player starts with three lives.

Define bricks in data with types: one-hit bricks in several color tiers,
two- and three-hit bricks that change color as they crack,
and unbreakable steel bricks that bounce but never break.
Build at least four levels as explicit brick layouts with different shapes and mixes of brick types,
and advance to the next level when all breakable bricks are gone,
with a short transition message between levels.

Drop falling power-up capsules from some destroyed bricks and make them actually work when caught:
a multi-ball that splits the ball into several, a wider paddle for a limited time,
laser shots fired with a key while active, a slow ball, and an extra life.
Time-limited effects must expire and restore the normal paddle or speed.

Give each brick type its own score value, show score and lives on screen,
spawn small particles when bricks crack or break, and pause the game on a key with a visible overlay.
Add a start screen, a win screen after the last level and a game-over screen with restart.
Every visible control must work; no fake simulation states.
Deliver the one file `breakout_{{MODEL_ID}}_01.html`.
```

### Chess

`webgame-chess` - Single-file chess: full legal move generation with castling, en passant and promotion, check/checkmate/stalemate detection, threefold-repetition awareness, move list in algebraic notation, simple minimax AI opponent with material+position eval, board flip, localStorage save.

```text
Create a complete single self-contained file `chess_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, CDNs, assets or backend).
Build a chess game against a simple AI opponent.

Represent the board internally and generate pseudo-legal moves for every piece,
then filter out any move that would leave the own king in check so that only legal moves can be played.
Implement castling with rights tracking for both sides, legal only when the king is not in check,
does not pass through an attacked square, and the squares between king and rook are empty;
en passant capture is available only on the move immediately following the double pawn push;
promotion opens a dialog offering queen, rook, bishop and knight.
Clicking a piece highlights its legal target squares and clicking a target plays the move.

Detect check, checkmate and stalemate by testing whether any legal move exists,
and announce the result properly; when a position repeats for the third time, announce the repetition.
Keep a move list in standard algebraic notation with disambiguation such as Nbd2, capture marks,
O-O and O-O-O, the promotion equal sign, and the plus and hash suffixes,
rendered in a scrollable panel beside the board.
Undo reverts the AI reply and the player move together, and a button flips the board orientation.

The opponent plays black using a minimax or negamax search
with alpha-beta pruning at a fixed depth of two to three plies, evaluating material,
piece-square tables and mobility; run it asynchronously with a thinking indicator so the page never freezes
and it answers within a couple of seconds.
The AI must always choose among its generated legal moves, never hardcoded ones.

Persist the board, the side to move,
castling rights and the move history in localStorage so a reload resumes the game,
with a New Game button that resets everything.
Show whose turn it is at all times.

Every visible control must work; no fake simulation states.
Deliver the one file `chess_{{MODEL_ID}}_01.html`.
```

### Minesweeper

`webgame-minesweeper` - Single-file Minesweeper: three difficulties plus custom size/mine count, guaranteed-safe first click, flood-fill reveal, flags and question marks, chording, timer, mine counter, win detection, localStorage best times per difficulty.

```text
Create a complete single self-contained file `minesweeper_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a Minesweeper game.

Offer three presets: beginner 9x9 with 10 mines,
intermediate 16x16 with 40 mines and expert 30x16 with 99 mines, plus a custom dialog with width,
height and mine inputs validated against sensible limits.
Place all mines only after the first click, excluding the clicked cell and its neighbors,
so the first reveal is always safe and typically opens an area.

Left click reveals a cell: number cells show the adjacent mine count in the classic colors,
and empty cells reveal recursively with a flood fill over their zero-neighbor region.
Right click cycles each cell through unmarked, flag and question mark,
and flags can never be revealed by a normal click.
Support chording: middle click or pressing both buttons
(or double click) on a revealed number whose flag count matches opens all its unflagged neighbors at once.

Show a mine counter that counts down as flags are placed,
and a timer that starts on the first click and stops on win or loss, rendered with digit-style displays.
Include the classic reset button that changes face on loss and win.
On loss reveal every mine, mark the mine that exploded, and highlight wrongly placed flags;
on win flag all remaining mines automatically.

Detect the win as every non-mine cell revealed,
and persist the best time per difficulty and for custom sizes in localStorage, showing the record after a win.
Prevent the context menu from appearing over the board.
Every visible control must work; no fake simulation states.
Deliver the one file `minesweeper_{{MODEL_ID}}_01.html`.
```

### Platformer

`webgame-platformer` - Single-file tile-map platformer: gravity/jump with coyote time and jump buffering, run/variable jump height, 3 hand-designed tile levels, patrolling enemies, collectible coins, checkpoints, scrolling camera, HUD, win screen.

```text
Create a complete single self-contained file `platformer_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a tile-map platformer.

Define at least three hand-designed levels as arrays of strings, each character mapping to a tile,
with solid ground and platforms, gaps, higher ledges, coins, checkpoint flags,
patrolling enemy spawn points and an exit door;
the levels must be wider than the viewport so scrolling matters and should grow in difficulty.
The player runs with the arrow keys, accelerating with a top speed and slowing through friction,
and jumps with variable height: holding jump sustains the rise while releasing early cuts it short.
Add coyote time so a jump still registers briefly after walking off a ledge,
and jump buffering so a press shortly before landing fires the jump on touchdown.

Resolve collisions against solid tiles from all four sides every frame, so the player never sinks into floors,
clips through walls or teleports through corners at speed.
Include at least one enemy type that patrols a platform, turning at walls and edges,
that kills the player on side contact but is destroyed by a stomp from above with a small bounce.
Losing a life respawns the player at the last touched checkpoint, or at the level start if none was reached,
keeping the coins already collected.

A camera follows the player smoothly and clamps to the level bounds so no empty space is shown.
The HUD shows lives, coins and the current level number, coins increment a counter with a pickup effect,
and reaching the exit door transitions to the next level through a short overlay.
Clearing the final level shows a win screen with the coin total and elapsed time plus a restart option.

Every visible control must work; no fake simulation states.
Deliver the one file `platformer_{{MODEL_ID}}_01.html`.
```

### Space Shooter

`webgame-space-shooter` - Single-file vertical space shooter: scrolling starfield, 4+ enemy types with distinct movement/fire patterns, wave scripting, power-ups, boss fight with phases, health/shield, particles, screen shake, pause, high score in localStorage.

```text
Create a complete single self-contained file `space_shooter_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a vertical space shooter.

The game loop runs on requestAnimationFrame with a scrolling multilayer starfield giving parallax depth.
The ship moves with arrow keys or WASD and fires with Space, holding to autofire.
Define at least four enemy types with genuinely different behavior,
for example a drifter swaying in sine curves, a diver that swoops toward the player,
a gunship that stops and fires aimed shots, and a zigzag raider releasing short bursts;
each type has its own movement pattern, firing pattern, health and score value,
and every bullet is a real entity with hitbox collision.

Script the waves as data that escalates: enemy counts,
the mix of types and spawn timing grow harder wave by wave,
with a wave banner and a short breather between waves.
Every few waves spawn a boss with a health bar at the top of the screen and two or three phases
that change its movement and attack patterns as its health drops,
returning to the scripted waves once defeated.

Destroyed enemies drop at least three kinds of power-ups, such as a spread shot,
a piercing laser and a shield, that change the weapon or defense for a duration or until the ship is hit.
The player has health with a short invulnerability window and flicker after taking damage,
particle explosions on every impact, and screen shake scaled to the severity of the event.
Track the score, persist the high score in localStorage, pause and resume with a key, restart after death,
and show a game-over screen with the final score and the best score.

Every visible control must work; no fake simulation states.
Deliver the one file `space_shooter_{{MODEL_ID}}_01.html`.
```

### Sudoku

`webgame-sudoku` - Single-file Sudoku: puzzle generator with unique solutions and four difficulties, backtracking solver used for validation, pencil marks, mistake highlighting, hints, timer, check/complete, keyboard and mouse input, localStorage best times.

```text
Create a complete single self-contained file `sudoku_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, CDNs, assets or backend).
Build a Sudoku game with a real generator and solver.

Generate puzzles for real: fill an empty 9x9 board into a full valid solution using randomized backtracking,
then dig cells out one by one in random order,
and after each removal run a solution counting backtracking solver;
keep the removal only if the puzzle still has exactly one solution,
and stop at the target clue count for the chosen difficulty.
Offer four difficulties with distinct clue counts, for example around 40, 34, 28 and 24 clues,
and never fake uniqueness or ship a preset board.

Input works with mouse and keyboard: click a cell to select it, move the selection with the arrow keys,
and type 1 to 9 to place a digit or 0, backspace or delete to clear.
Highlight the selected cell, its row, column and box peers,
and mark conflicting duplicates and any digit that contradicts the solution
or the current grid as a mistake with a visible style.
Pencil-mark mode toggles small candidate notes inside a cell instead of placing a digit,
and notes can be edited and are cleared from peers when a real digit is placed there.

Provide a hint button that uses the solver to fill one correct digit into the selected or a random empty cell,
a check button that flags all currently wrong entries, and a new game control with the difficulty choice.
Run a timer that starts with the first move, pauses with the game, and stops on completion;
detect the completed grid and show a win overlay.
Persist the best time per difficulty in localStorage and display the records.
Every visible control must work; no fake simulation states.
Deliver the one file `sudoku_{{MODEL_ID}}_01.html`.
```

### Tetris

`webgame-tetris` - Full single-file Tetris: 7 tetrominoes with SRS rotation and wall kicks, hold slot, 5-piece next queue, ghost piece, soft/hard drop, lock delay, line-clear scoring with combos, level speed curve, pause, game over and localStorage high score.

```text
Create a complete single self-contained file `tetris_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, CDNs, assets or backend).
Build a full Tetris game.

Define the seven tetrominoes I, O, T, S, Z,
J and L with their correct cell shapes and colors in a piece table,
spawning each piece at the top center of a 10 by 20 playfield drawn on a canvas.
Draw new pieces from a shuffled 7-bag randomizer so pieces stay reasonably distributed.

Implement rotation as super rotation system:
rotate clockwise with left shift and counterclockwise with right shift (or the same key pattern with Z and X),
apply the standard JLSTZ and I wall kick tables so pieces can rotate against walls and the stack,
and let O rotate in place.
Keep the kick tables in the code as data, not approximations.

Provide a hold slot usable once per spawned piece, a next queue showing at least 5 upcoming pieces,
and a ghost piece showing the landing position.
Support soft drop, hard drop with an instant lock,
and a lock delay of roughly half a second that resets on successful moves or rotations with a sensible cap.

Score line clears the standard way: 100, 300, 500 and 800 points times the level for single, double,
triple and tetris, with combo bonuses for consecutive clears and a back-to-back bonus for chained tetris clears.
Add small points for soft and hard drop distance.
Every ten cleared lines the level increases and gravity speeds up along a level curve.
Run the game loop with requestAnimationFrame and handle input with keydown so left, right, down, up-rotate,
hold, pause and hard drop all respond.

Detect game over when a new piece cannot spawn, offer restart, pause and resume,
and persist the best score in localStorage, displaying it next to the current score and level.
Every visible control must work; no fake simulation states.
Deliver the one file `tetris_{{MODEL_ID}}_01.html`.
```

### Tower Defense

`webgame-tower-defense` - Single-file tower defense: grid map with buildable cells and a fixed enemy path, 3+ tower types with ranges/fire rates/upgrade levels, wave scripting with scaling, money economy with kill bounties, range preview, speed control, lives, game over, localStorage best wave.

```text
Create a complete single self-contained file `tower_defense_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a tower defense game.

The map is a grid, for example 16 by 10 cells,
with a fixed enemy path from entrance to exit rendered visually distinct from the buildable grass cells.
Enemies walk cell by cell along the path with visible health bars, and every kill pays a bounty.
Include at least two enemy classes, fast runners and tanky brutes, mixed by the waves.

Offer at least three tower types with clearly different stats and projectiles: a fast single-target gun,
a long-range slow-firing cannon whose shells deal splash damage in a radius,
and a frost tower that slows enemies for a duration.
Each tower can be upgraded two or three levels, every upgrade meaningfully improving damage,
range and fire rate at a rising cost, and a built tower can be sold for a partial refund.
Money comes from kill bounties plus a wave-clear bonus and is shown in the HUD together with lives and the wave number.

Script the waves as data that scales in enemy count and health, mixing the classes, and announce each wave.
Clicking a tower type in the build bar shows its cost and a range circle preview on the map before placement,
and selecting a built tower shows its range circle plus its upgrade and sell options.
Targeting must prioritize the enemy furthest along the path.
An enemy that leaks costs a life, zero lives ends the game with a game-over screen,
and clearing the final wave shows a victory screen.

Provide Start Wave, Pause and a 1x or 2x speed toggle, and persist the best wave reached in localStorage,
displayed on the start and game-over screens.

Every visible control must work; no fake simulation states.
Deliver the one file `tower_defense_{{MODEL_ID}}_01.html`.
```

### Wordle

`webgame-wordle` - Single-file Wordle clone: embedded dictionary of 5-letter answers and larger valid-guess list, 6 guesses, green/yellow/gray feedback with duplicate-letter rules, on-screen keyboard, hard mode, stats with streak in localStorage, emoji-grid share text.

```text
Create a complete single self-contained file `wordle_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, CDNs, assets or backend).
Build a Wordle clone.

Embed the word data in the file: an answer list of at least 200 common five-letter words from
which the random answer is drawn, plus a larger valid-guess dictionary of several thousand words,
or a permissive validator that accepts any plausible five-letter input;
the lists may overlap but the answer list must stay common words.
The player gets exactly six guesses,
typed on the physical keyboard or an on-screen keyboard and submitted with Enter, Backspace deletes a letter,
and guessing is only possible while the game is active.
A guess that is not five letters or is not in the dictionary is rejected with a visible message
and a row shake, and it never consumes a turn.

Coloring must follow the real rules: green for a correct letter in the correct position,
yellow for a letter present elsewhere in the answer, gray otherwise,
with duplicated letters handled correctly by matching greens first
and then consuming yellow matches left to right,
so a second occurrence only turns yellow if the answer truly contains another copy of that letter.
The on-screen and physical keyboards reflect the best known state per letter,
green over yellow over gray, and never regress.
A hard mode toggle enforces the revealed hints: green letters must stay in place,
yellow letters must be reused somewhere, and violations are rejected with an explanation.

After the sixth failed guess, reveal the answer in a banner before the game-over state; on a win,
show a congratulation banner.
Persist statistics in localStorage across reloads: games played, win rate, current streak and best streak,
shown in a small stats panel.
Add a share button that copies a spoiler-free emoji grid of the guesses
with a header line to the clipboard and confirms the copy.

Every visible control must work; no fake simulation states.
Deliver the one file `wordle_{{MODEL_ID}}_01.html`.
```

## E2E: Browser apps

### Calendar Planner

`webapp-calendar-planner` - Single-file calendar planner: month and week views with drag-to-create events, event CRUD with categories/colors and recurrence (daily/weekly/monthly), conflict detection, agenda list, navigation today/prev/next, search, localStorage persistence.

```text
Create a complete single self-contained file `calendar_planner_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a calendar planner.

Render month and week grids from real date math with correct weekday alignment,
correct month lengths and leap years, so no impossible dates can appear.
Dragging on empty grid space creates an event spanning the dragged range, and a full edit dialog offers title,
start and end times, category colors and recurrence rules for daily,
weekly and monthly patterns with an end condition such as an end date or occurrence count.

Expand recurring instances correctly across the month,
week and agenda views without duplicating the stored records,
and warn visibly when two events overlap in the same slot.
An agenda view lists upcoming events in chronological order.

Navigation includes today, previous and next controls plus a date picker,
and a search box filters events by title.
Persist all events to localStorage,
seeding demo data on first run only so that user edits survive reloads and nothing is silently lost.
Every visible control must work; no fake simulation states.
Deliver the one file `calendar_planner_{{MODEL_ID}}_01.html`.
```

### Code Playground

`webapp-code-playground` - Single-file HTML/CSS/JS playground: three editors with line numbers and tab support, sandboxed live preview iframe via srcdoc, captured console panel with log levels, runtime error overlay, debounced auto-run, example templates, localStorage persistence.

```text
Create a complete single self-contained file `code_playground_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build an HTML/CSS/JavaScript coding playground.

Provide three editor panes for HTML, CSS and JavaScript, each with a line-number gutter,
Tab key insertion of spaces, and editing that cooperates with the browser undo stack.
The preview renders in a sandboxed iframe assembled from the three panes via srcdoc.

Capture console output from the iframe for real:
a small bridge script inside the srcdoc document overrides console.log, console.info,
console.warn and console.error and forwards each call with its arguments to the parent window via postMessage,
and the parent renders a console panel with level badges, timestamps and a clear button.
Uncaught runtime errors in the iframe surface with line hints as an overlay or a console entry;
the capture must be real, not decorative.

Add a Run button, debounced auto-run while typing, a Reset button,
and at least three working example templates (for example a DOM interaction demo,
a canvas animation and an async timer demo) that load complete content into all three panes.
Persist all three panes to localStorage and restore them on load.
Every visible control must work; no fake simulation states.
Deliver the one file `code_playground_{{MODEL_ID}}_01.html`.
```

### Flowdraw

`webapp-flowdraw` - Single-file flowchart editor on SVG: draggable node palette (start/process/decision/io/end), port-to-port bezier edges with delete, drag to move, pan/zoom, undo/redo, selection, JSON save/load, export SVG, validation of dangling nodes.

```text
Create a complete single self-contained file `flowdraw_{{MODEL_ID}}_01.html` (HTML + CSS + JavaScript inline;
no external libraries, CDNs, assets or backend).
Build a flowchart editor rendered on SVG.

Provide a palette with at least five node shapes: terminal, process, decision,
input/output, database and note.
Nodes drag with grid snapping, edges connect an output port to an input port and are drawn as bezier curves
with arrowheads that stay attached while nodes move, and edges can be selected and deleted.
Nothing may render as disconnected invisible state:
every stored node and edge must appear and behave in the diagram.

Support marquee and multi-selection, delete, copy and paste,
and undo and redo covering at least node and edge add, move and delete operations.
Pan by dragging the canvas, zoom with the mouse wheel,
and keep hit-testing and snapping accurate under any pan/zoom transform.

A validation report must flag dangling nodes and require every decision node to have exactly one incoming
and two outgoing edges, listing violations so they can be clicked and fixed.
Persist diagrams as JSON via localStorage with import and export,
and export the whole diagram as a standalone SVG file.
Every visible control must work; no fake simulation states.
Deliver the one file `flowdraw_{{MODEL_ID}}_01.html`.
```

### Habit Tracker

`webapp-habit-tracker` - Single-file habit tracker: habit CRUD with color/icon/schedule, daily check-off grid for the week, GitHub-style year heatmap per habit, current/longest streak computation, weekly goals with progress, stats dashboard, demo data, localStorage persistence.

```text
Create a complete single self-contained file `habit_tracker_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a habit tracker.

Habits are managed with full CRUD: each habit has a name, a color, an icon or emoji,
and a weekly schedule of target days (which weekdays the habit is due).
Each habit may also declare a weekly goal, such as three completions per week,
shown as a progress bar for the current week.

Show a week grid of the habits as rows and the seven days of the current week as columns;
today and past days can be checked or unchecked by clicking, future days are locked,
and prev/next week navigation with a today button lets the user review and correct earlier weeks.
Missed scheduled days must be visibly distinct from non-scheduled days.

For every habit render a GitHub-style year heatmap on canvas or CSS grid:
one column per calendar week and one row per weekday,
built from real date math and the habit's actual completion records,
colored by completion state with a month label axis and a tooltip giving the date and status on hover.

Compute statistics from the schedule, never from naive day counting:
current streak and longest streak measured in scheduled completions (skipping non-target days)
that must survive month and year boundaries, per-habit and per-week completion rates,
and a stats dashboard summarizing total completions, best habit and weekly goal attainment.

Persist all data in localStorage with date-robust serialization:
completions keyed by local ISO yyyy-mm-dd strings so no timezone drift can corrupt the grid or streaks.
On first run seed realistic demo data spanning several months so the heatmap and streaks are populated immediately.
Every visible control must work; no fake simulation states.
Deliver the one file `habit_tracker_{{MODEL_ID}}_01.html`.
```

### Image Editor

`webapp-image-editor` - Single-file canvas image editor: load via file input/drag-drop, adjustments (brightness/contrast/saturation/gamma), filters (grayscale/invert/sepia/blur), crop with selection rectangle, rotate/flip, histogram, before/after compare, undo history, PNG/JPEG export.

```text
Create a complete single self-contained file `image_editor_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a canvas image editor.

Load images through a file input and by drag-and-drop onto the window,
drawing them to a canvas at their real resolution with a fit-to-view zoom control.
Keep the original image untouched so edits are non-destructive and adjustable at any time.

Implement adjustment sliders for brightness, contrast,
saturation and gamma that apply real per-pixel ImageData math or equivalent CSS-filter math,
with live numeric readouts.
Add one-click filters - grayscale, invert,
sepia and blur - that compose correctly with the adjustment sliders instead of overwriting them.
Pixel operations must be genuine ImageData math; no faked previews.

Provide a crop tool with a draggable,
resizable selection rectangle over the image that is applied for real on confirm,
plus rotate 90 degrees clockwise and counter-clockwise and horizontal/vertical flip;
geometric transforms must compose with the pixel pipeline.
Draw a luminance or RGB histogram on a separate canvas that updates after every change,
with a before/after toggle (hold or click to compare against the original).

Maintain an undo history of at least 10 operations (adjustment commits, filter applies, crop, rotate,
flip) with redo, and export the current image to PNG and JPEG
(with a quality slider for JPEG) via a download link built from toDataURL or a Blob.
Show image dimensions, cursor position and the current zoom level in a status bar,
and warn before closing with unsaved changes.
Every visible control must work; no fake simulation states.
Deliver the one file `image_editor_{{MODEL_ID}}_01.html`.
```

### Markdown Studio

`webapp-markdown-studio` - Single-file Markdown studio: from-scratch Markdown-to-HTML parser (headings, emphasis, lists, tables, fenced code, quotes, links, images), live preview, editor toolbar, scroll sync, word count, autosave and export .md/.html.

```text
Create a complete single self-contained file `markdown_studio_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a Markdown editor with live HTML preview.

Implement a from-scratch Markdown-to-HTML parser with no libraries: ATX headings, bold, italic, strikethrough,
inline code, fenced code blocks with a language label, ordered, unordered and nested lists, blockquotes,
pipe tables with column alignment, paragraphs, horizontal rules, links and images.
Escape all HTML in text nodes before applying inline formatting so raw markup in the source cannot execute,
and keep the parser tolerant of partial input while typing.

The interface is a two-pane layout with the editor on one side and the rendered preview on the other,
updated live as you type.
A toolbar with bold, italic, heading, list, code and link buttons wraps or prefixes the current selection,
synchronized scrolling keeps both panes aligned, and a status bar shows word,
character and line counts for the document.

Persist the document to localStorage with debounced autosave plus an explicit manual save button,
restore the last document on load, and provide export to .md and to a standalone styled .html file using Blob downloads.
Every visible control must work; no fake simulation states.
Deliver the one file `markdown_studio_{{MODEL_ID}}_01.html`.
```

### Regex Lab

`webapp-regex-lab` - Single-file regex laboratory: pattern+flags editor with live match highlighting over a test text, capture-group table, replace preview with $1 substitution, common-pattern cheatsheet library, regex debugger-ish step explanation, sample datasets, safe evaluation.

```text
Create a complete single self-contained file `regex_lab_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a regular-expression laboratory.

Provide a pattern input with toggle buttons for the flags g, i, m, s and u, and live validation:
when the pattern fails to compile,
report the error message and character position inline instead of crashing or throwing into the console.
As the user types, re-run matching against an editable test text
and render match highlighting over the text itself,
handling adjacent and zero-length matches correctly (with the g flag,
advance lastIndex past empty matches) and showing a match count.

Show a results table listing each match's value, index and length plus all capture groups,
supporting named groups like (?<name>...) and labeling unnamed groups by number.
Add a replace preview: an input for a replacement string where $1, $<name>,
$& and other substitution references are applied and the resulting output string is shown live next to the original.

Include a cheatsheet library of at least 8 ready-made patterns - email, URL, date, IPv4 address, hex color,
phone number, duplicate words, HTML tag - each loading its pattern,
flags and a sample text into the editor with one click.
Add a plain-English explanation panel that breaks the current pattern into tokens (literals,
character classes, quantifiers, groups, anchors, alternation) and describes each in one line,
like a step-by-step debugger readout.

Persist the last pattern, flags and test text in localStorage and restore them on load.
Evaluation must be safe and bounded:
run matching in chunks across animation frames or cap total work and time so long
or catastrophic patterns can never freeze the UI, surfacing a timeout notice instead.
Every visible control must work; no fake simulation states.
Deliver the one file `regex_lab_{{MODEL_ID}}_01.html`.
```

### Vfs File Manager

`webapp-vfs-file-manager` - Single-file virtual file manager over a localStorage filesystem: folder tree, breadcrumbs, create/rename/delete files and folders, move/copy, drag-and-drop upload from OS, text file viewer/editor with save, recursive search, storage usage meter.

```text
Create a complete single self-contained file `vfs_file_manager_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a virtual file manager.

The filesystem lives in localStorage as a hierarchy of folders and text files with correct path handling:
moving a folder carries its children, deleting a folder removes its whole subtree,
and no orphaned entries may remain after any operation.
Navigation uses a folder tree panel plus clickable breadcrumbs,
and the current folder lists items with name, size and modified time.

Provide create, rename and delete for both files and folders, move and copy including into other folders,
and drag-and-drop import of files from the operating system using dataTransfer with an upload button as fallback.
Opening a text file shows an editor pane whose save writes changes back into the filesystem,
and a download action exports any file via Blob.

Add recursive search over file names and file contents with results that open the matching item,
and a storage-usage meter comparing the serialized filesystem size against the localStorage quota.
Seed a small demo tree on first run only.
Every visible control must work; no fake simulation states.
Deliver the one file `vfs_file_manager_{{MODEL_ID}}_01.html`.
```

### Whiteboard

`webapp-whiteboard` - Single-file collaborative-style whiteboard: pen/marker/eraser with pressure-like width, shapes (line/rect/ellipse/arrow) with live preview, text tool, layers with visibility/opacity, undo/redo stack, color picker, PNG export, pan/zoom.

```text
Create a complete single self-contained file `whiteboard_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a collaborative-style drawing whiteboard.

Drawing tools: a freehand pen and a marker with pressure-like width variation along the stroke,
both smoothed with quadratic curves between sampled points
so strokes look smooth rather than raw 1px polylines; an eraser; shape tools for straight line, rectangle,
ellipse and arrow that show a live preview while dragging and commit the shape on release;
a text tool that places an editable text block where the user clicks.
Provide a color picker with a preset palette plus a recent-colors strip,
and an adjustable brush width slider that affects pen, marker and shapes.

Strokes and shapes must be stored as vector-like objects (tool, points or geometry, color, width,
layer id) and re-rendered every frame, never flattened into a bitmap you cannot undo.
Implement at least 3 layers, each holding its own objects, with a layer panel supporting reorder,
visibility toggle, per-layer opacity, and clear layer.

History: an undo/redo stack that correctly survives at least 50 operations across tools and layers,
including stroke, shape, text and layer-clear actions.
Navigation: pan the board by dragging with space or the middle mouse button,
zoom with the mouse wheel or buttons around the cursor position, and a reset-view control;
the board canvas must be larger than the viewport and resize with the window.

Add PNG export of the fully composed board (all visible layers,
honoring opacity) via canvas toDataURL or a Blob download, keyboard shortcuts for tools and undo/redo,
pointer-event support for mouse and touch, and a visible status bar with tool, layer,
zoom level and object count.
Every visible control must work; no fake simulation states.
Deliver the one file `whiteboard_{{MODEL_ID}}_01.html`.
```

### Zettel Notes

`webapp-zettel-notes` - Single-file Zettelkasten notes: create/edit notes with markdown-ish text and [[wiki-links]], automatic backlinks panel, tag management, full-text search, force-directed graph of note connections on canvas with click-to-open, localStorage persistence with seeded demo graph.

```text
Create a complete single self-contained file `zettel_notes_{{MODEL_ID}}_01.html`
(HTML + CSS + JavaScript inline; no external libraries, CDNs, assets or backend).
Build a Zettelkasten note-taking app.

Notes have a title, a markdown-ish body (headings, bold, italics, lists) and tags; the user can create,
edit and delete notes in an editor pane with a live preview of the rendered body.
Parsing of [[Wiki-Links]] must resolve to the note with exactly that title
and render it as a clickable link inside the preview.

Wiki-links automatically produce backlinks:
the open note shows a backlinks panel listing every note whose body links to it,
recomputed live as bodies are edited, so links never go stale.
Links to titles that do not exist must still be visible but visibly marked as broken,
and clicking a broken link offers to create the missing note with that title.
Deleting a note must clean up: it disappears from search, tags and the graph,
and links pointing to it become broken in their source notes.

Provide full-text search across titles, bodies and tags that filters as the user types,
ranking title matches above body matches and highlighting the hits in the result list.
A tags sidebar lists every tag with its note count and clicking a tag filters the note list;
tags combine with the search query.

Render an interactive graph on a canvas: notes are nodes and wiki-links are edges,
laid out by a real force-directed simulation (node repulsion, edge springs,
weak centering) that animates and settles, re-runs when the graph changes,
lets nodes be dragged with the mouse, highlights the currently open note,
and opens a note when its node is clicked.

Persist everything in localStorage and, on first run,
seed a demo graph of at least eight interconnected notes with tags so the graph and backlinks are populated immediately.
Every visible control must work; no fake simulation states.
Deliver the one file `zettel_notes_{{MODEL_ID}}_01.html`.
```

## New prompts with a wow effect - various topics

Every prompt tests a different area: sound, CPU emulation, quantum math, databases, git internals, compilers, cryptography, shaders, grammars, distributed systems, Fourier analysis, epidemic simulation, time synchronization, world generation, a system shell and orbital mechanics. All of them are single HTML files without libraries, with hard requirements that can be checked and a part called "the wow part", which separates an average result from a great one.

### SYNTHWAVE STUDIO - synthesizer, sequencer and sound visualization (Web Audio)

Tests: Web Audio API, event scheduling synchronized with the audio clock, DSP, drawing the spectrum in real time.

```text
Build a complete browser music studio as one self-contained file "synthwave_studio_{{MODEL_ID}}_01.html"
(HTML + CSS + JavaScript inline; no external libraries, samples, CDNs or backend).
All sound must be synthesized with the Web Audio API.

INSTRUMENTS
- A polyphonic subtractive synth: 2 oscillators (sine/saw/square/triangle) with detune,
  a resonant low-pass filter with its own ADSR envelope, an amp ADSR, an LFO routable to pitch,
  filter cutoff or amplitude, and a glide control.
- A drum machine with kick, snare, closed hat, open hat and clap,
  each synthesized from oscillators and filtered noise (no samples), each with tune, decay and level.
- An effects chain: feedback delay synced to tempo,
  a convolution reverb whose impulse response is generated in code, and a master compressor.

SEQUENCER
- A 16-step pattern grid for drums and a piano-roll for the synth (2 octaves visible, scrollable),
  with per-step velocity and accent.
- Tempo 60-200 BPM and swing 0-75%.
  Scheduling must use a look-ahead scheduler on AudioContext.currentTime, not setInterval timing,
  so playback never drifts or stutters when the tab is busy.
- 4 pattern slots with copy/paste and a song mode that chains patterns.
- The computer keyboard plays the synth live (two rows mapped like piano keys), with octave shift.

VISUALS (the wow part)
- A full-width spectrum analyzer with logarithmic frequency axis and peak-hold dots,
  a phosphor-style oscilloscope and a scrolling spectrogram, all drawn on canvas at 60 fps.
- The UI is a retro-futuristic synthwave hardware panel: neon grid horizon,
  glowing knobs that you drag vertically, LED step buttons that light up with the playhead.

PERSISTENCE AND EXPORT
- Save and load the whole project (patches, patterns, song) as JSON and to localStorage.
- Render the song offline with OfflineAudioContext and download it as a 16-bit WAV file encoded in code.

QUALITY BAR
- Ship a factory demo song that starts with one click and sounds musical.
- No clicks or pops on note start and stop (use envelopes), no memory growth over a 10-minute playback.
- Every visible control must work. No TODOs, no placeholder functions.
```

### RETRO 6502 LAB - CPU emulator, assembler and debugger

Tests: accurate CPU emulation, a parser and a two-pass assembler, debugging tools, performance of the emulation loop.

```text
Create one self-contained file "cpu6502_lab_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend): a complete MOS 6502 development lab in the browser.

CPU
- Emulate all 151 documented 6502 opcodes with every addressing mode,
  correct flag behavior (including decimal mode for ADC/SBC), the stack,
  IRQ/NMI/RESET vectors and the page-boundary extra cycle.
  Count cycles per instruction.
- 64 KB memory with a memory-mapped device page: a 32x32 pixel display at $0200-$05FF with a 16-color palette,
  a random-number byte at $FE and the last key pressed at $FF (the classic "easy6502" layout).

ASSEMBLER
- A two-pass assembler with labels, local labels, constants (NAME = value), .byte/.word/.org directives,
  expressions (+ - * / < >), hex/binary/decimal literals and comments.
- Clear error messages with line numbers, shown inline in the editor gutter.

EDITOR AND DEBUGGER
- A code editor with syntax highlighting, line numbers and breakpoints set by clicking the gutter.
- Run, pause, step into, step over, run to cursor and reset.
  Speed slider from 1 instruction per second to full speed (at least 1 MHz equivalent).
- Live panels: registers and flags (editable), a disassembly view following PC,
  a hex memory viewer with jump-to-address and highlighting of bytes changed by the last instruction,
  the stack, and a cycle counter.
- An execution trace log (last 1000 instructions) that can be exported as text.

BUNDLED PROGRAMS (the wow part)
- Include at least 4 example programs that run correctly on your emulator: a snake game controlled by WASD,
  a scrolling color plasma, a starfield, and a prime-number sieve that prints results into memory.
- A built-in self-test that runs a set of short opcode tests (flags, decimal mode, wraparound,
  stack) and shows pass/fail per test.

Style: dark retro terminal look with a CRT glow on the display panel.
Every control must work; no stubs.
```

### QUANTUM CIRCUIT PLAYGROUND - quantum circuit simulator

Tests: linear algebra on complex numbers, correct math, visualization of states (Bloch sphere), a drag-and-drop interface.

```text
Build "quantum_playground_{{MODEL_ID}}_01.html",
a single self-contained file (HTML + CSS + JavaScript inline; no external libraries or backend):
an interactive quantum circuit simulator that teaches and impresses.

SIMULATION
- A state-vector simulator for up to 8 qubits using complex numbers implemented in code.
  Apply gates by updating amplitudes directly; do not build full 2^n x 2^n matrices.
- Gates: H, X, Y, Z, S, T, their daggers, RX/RY/RZ with an angle parameter, CNOT, CZ, SWAP, Toffoli,
  and measurement on a chosen qubit with state collapse.
- Results: exact probabilities of every basis state as a bar chart,
  plus a "shots" mode that samples 1024 measurements and shows a histogram next to the exact distribution.

EDITOR
- Qubit wires drawn horizontally; drag gates from a palette onto wires, drag them to move,
  multi-qubit gates connect their wires visually.
  Delete, undo/redo, clear.
- A step slider that shows the state after each column of the circuit.

VISUALIZATION (the wow part)
- For every qubit, a 3D Bloch sphere rendered on canvas (your own 3D projection,
  drag to rotate) showing the reduced single-qubit state;
  entangled qubits show the vector shrinking inside the sphere and are flagged as entangled.
- Amplitude view: each basis state as a circle whose filled area is the probability
  and whose needle angle is the phase, animated smoothly between steps.

PRESETS
- Bell state, GHZ state on 3 qubits, quantum teleportation, Deutsch-Jozsa,
  Grover search on 3 qubits (marked state selectable) and the quantum Fourier transform on 3 qubits.
  Each preset has a short explanation panel in plain language.

Export and import circuits as JSON and as an OpenQASM 2.0 text.
Sanity check that probabilities always sum to 1 (show the sum in the status bar).
Every control must work.
```

### TINY SQL ENGINE - SQL database in the browser

Tests: tokenizer, recursive parser, query planning and execution, indexes, error handling.

```text
Create a single self-contained file "tiny_sql_engine_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries such as sql.js, no backend): a working relational database engine written from scratch,
with a polished query console.

ENGINE
- Tokenizer and recursive-descent parser for:
  CREATE TABLE (INTEGER, REAL, TEXT, BOOLEAN; PRIMARY KEY, NOT NULL, UNIQUE), DROP TABLE, INSERT (multi-row),
  UPDATE, DELETE, SELECT with WHERE, AND/OR/NOT, comparison operators, LIKE, IN, BETWEEN, IS NULL,
  ORDER BY (multi-column, ASC/DESC), LIMIT/OFFSET, DISTINCT, column aliases, INNER and LEFT JOIN,
  GROUP BY with COUNT/SUM/AVG/MIN/MAX and HAVING, and subqueries in WHERE ...
  IN (SELECT ...).
- Correct NULL semantics (three-valued logic), constraint violations reported as errors, type checks on insert.
- CREATE INDEX on one column backed by a sorted structure or B-tree;
  the planner uses it for equality and range filters.
- EXPLAIN shows the query plan as a tree (scan vs index lookup, join order, filter, aggregate, sort).
- Transactions: BEGIN, COMMIT, ROLLBACK.

CONSOLE (the wow part)
- An editor with SQL syntax highlighting, autocomplete of keywords, table and column names, run with Ctrl+Enter,
  history with arrow keys.
- Result grid with sortable columns, row count and execution time in milliseconds.
- A schema sidebar with tables, columns, types and indexes; click a table to preview it.
- An animated EXPLAIN visualizer that plays the plan step by step,
  highlighting rows flowing through each operator.

DATA
- Preload a sample "shop" database (customers, products, orders,
  order_items) generated in code with at least 2000 orders, plus 10 example queries in a menu.
- Benchmark button: the same range query with and without an index, showing the timing difference.
- Persist the database to localStorage and export/import it as a .sql dump.

Every feature must really work on the engine; no hard-coded results.
```

### GIT UNDER THE HOOD - visualization of git internals

Tests: modeling data structures (objects, refs, DAG), hashing, graph algorithms, animated graph layout.

```text
Build "git_internals_{{MODEL_ID}}_01.html" as one self-contained file (HTML + CSS + JavaScript inline;
no external libraries or backend): an interactive simulator that shows what git really does inside.

MODEL
- A content-addressed object store with blob, tree, commit and tag objects;
  object ids are SHA-1 hashes computed in code over the real git object format ("blob <size>\0<content>").
- A working directory of a few text files that the user can edit in a mini editor, an index (staging area),
  HEAD, branches and tags as refs.

COMMANDS (typed into a terminal panel, with tab completion and history)
- init, status, add, rm, commit -m, log --oneline --graph, branch, checkout / switch,
  merge (fast-forward and three-way with a merge-base search;
  conflicts shown with markers and resolved in the editor), rebase (replays commits one by one with new ids),
  cherry-pick, reset --soft/--mixed/--hard, revert, tag, stash push/pop, reflog, cat-file -p <id>,
  diff (line-level diff with an LCS algorithm).

VISUALS (the wow part)
- Left: the commit DAG laid out automatically, branches as colored lanes,
  HEAD and branch labels as movable tags.
  Every command animates: new commits slide in, rebase visibly lifts commits and replays them with new hashes,
  reset moves the branch pointer, detached HEAD is highlighted.
- Right: the object database as linked cards (commit -> tree -> blobs),
  so the user can click any commit and see the exact tree and blob it points to,
  with shared blobs between commits drawn once.

GUIDED LEVELS
- 8 short challenges (for example "make main contain feature's commits without a merge commit",
  "recover a commit lost after reset --hard using reflog") with a goal check and a hint button.

Export and import the whole repository state as JSON. Every command listed above must work.
```

### COMPILER X-RAY - from source code to a virtual machine

Tests: lexer, parser with operator precedence, scope analysis, bytecode generation, stack machine, presenting a multi-stage process.

```text
Create a single self-contained file "compiler_xray_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend) that compiles a small language and lets the user see every stage.

LANGUAGE "Lumen"
- Numbers, strings, booleans, let/const, if/else, while, for-in-range, functions with closures and recursion,
  arrays with indexing, return, print,
  and the operators + - * / % == != < <= > >= && || ! with correct precedence and short-circuit evaluation.

PIPELINE (each stage shown in its own tab, all updated live as the user types, debounced)
1. Tokens: a colored token stream with positions.
2. AST: an interactive collapsible tree drawn as a graph; hovering a node highlights its source range.
3. Scope analysis: variables resolved to local slots or upvalues;
   errors for undefined names and assignment to const, reported with line and column.
4. Bytecode: a disassembly listing per function (constants, opcodes, jump targets).
5. VM: a stack-based virtual machine that runs the bytecode, with closures via upvalues.

DEBUGGER (the wow part)
- Step through bytecode one instruction at a time while the source line,
  the AST node and the bytecode line are highlighted together; the value stack,
  call frames and globals are animated as they change.
- A constant-folding optimizer toggle that shows the before/after bytecode and the instruction count saved.
- A timeline chart of stack depth during execution.

EXAMPLES
- Fibonacci (recursive), a closure counter, bubble sort on an array,
  FizzBuzz and a Mandelbrot set printed in ASCII.
  Runtime errors (division by zero, index out of range) show a stack trace with source lines.

Every stage must be real and computed from the source; no hard-coded outputs.
```

### CIPHER MACHINE - cryptography step by step (AES and RSA)

Tests: correct implementation of cryptographic algorithms, BigInt arithmetic, comparing results with test vectors, visualization of binary data.

```text
Build "cipher_machine_{{MODEL_ID}}_01.html",
a single self-contained file (HTML + CSS + JavaScript inline; no external libraries;
do not use crypto.subtle for the algorithms themselves, only to cross-check):
an educational cryptography lab with a stunning visual style.

AES-128
- Implement key expansion, SubBytes (S-box computed from the GF(2^8) inverse plus affine transform, not pasted),
  ShiftRows, MixColumns and AddRoundKey, encryption and decryption in ECB and CBC with PKCS#7 padding.
- Round-by-round view: the 4x4 state matrix animates through each step of each of the 10 rounds;
  bytes that changed glow, and an avalanche view flips one input bit and shows how many output bits change after every round.
- Verify against the FIPS-197 test vector on load and show a green "verified" badge;
  also cross-check a random message against crypto.subtle AES-CBC.

RSA
- Key generation with BigInt: random primes from Miller-Rabin, e = 65537, d by the extended Euclidean algorithm,
  sizes 256-2048 bits with a progress indicator.
- Encrypt/decrypt and sign/verify a short message,
  showing the modular exponentiation (square-and-multiply) steps for small keys.

EXTRAS
- SHA-256 implemented from scratch with a compression-round visualizer, verified against the "abc" test vector.
- Classical corner: Caesar, Vigenere and an Enigma I machine (3 rotors, reflector B,
  plugboard) with an animated rotor display and the signal path lit through the wiring.

Design: dark "cipher room" aesthetic with monospace hex grids, glowing bits and smooth transitions.
Every control must work; all algorithms must produce correct results.
```

### BLACK HOLE - gravitational lensing in WebGL

Tests: GLSL shaders, ray marching in curved spacetime, procedural textures, GPU performance.

```text
Create one self-contained file "black_hole_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline with WebGL2
or WebGL; no external libraries, textures or backend): a real-time, cinematic black hole renderer.

PHYSICS
- Render a Schwarzschild black hole by integrating light rays in the fragment shader
  (bend each ray toward the hole with a step integrator derived from the photon geodesic equation in
  the equatorial plane of each ray), not by a simple screen-space distortion.
- An accretion disk between configurable inner and outer radii with procedural turbulent texture,
  Doppler beaming (the approaching side brighter and bluer) and gravitational redshift,
  and the secondary image of the disk visible over and under the shadow.
- A procedural star field and nebula background that is visibly lensed,
  including an Einstein ring when a bright star aligns.

CAMERA AND CONTROLS
- Orbit camera (drag to rotate, wheel to zoom) with inertia;
  an "auto cinematic" mode that flies a smooth path and slowly falls toward the horizon.
- A control panel built in plain HTML: mass, disk inner/outer radius, disk temperature, Doppler strength,
  integration steps, exposure, bloom intensity, quality preset.

POST-PROCESSING (the wow part)
- HDR rendering to a floating-point target, bloom with a multi-pass blur,
  filmic tone mapping and subtle film grain.
- Adaptive quality: measure frame time and lower resolution scale to keep at least 40 fps;
  show fps and current scale.

Include a short overlay explaining the shadow, the photon ring and Doppler beaming.
Fall back to a clear message if WebGL is unavailable.
No placeholders; everything visible must be computed.
```

### LIVING GARDEN - L-systems and 3D plants growing live

Tests: rewriting grammars, turtle graphics in 3D, a custom 3D pipeline without libraries, growth animation.

```text
Build "living_garden_{{MODEL_ID}}_01.html",
one self-contained file (HTML + CSS + JavaScript inline; no external libraries or backend):
a procedural 3D garden where plants grow from L-system grammars.

GRAMMARS
- A parametric, stochastic L-system engine: rules with probabilities, parameters (for example F(l) -> F(l*0.8)),
  and conditions; 3D turtle commands for yaw, pitch, roll, push/pop, width and leaf/flower symbols.
- An editor for the axiom, rules, angle and iterations, with syntax errors shown inline.
  At least 8 presets: fractal tree, fern, bush, willow, pine, flowering shrub, seaweed,
  and a Hilbert curve in 3D.

RENDERING
- Your own small 3D pipeline on canvas 2D or WebGL: perspective projection,
  branches as tapered cylinders or lines with width, leaves and flowers as small colored polygons,
  depth sorting or a depth buffer, directional light with simple shading and soft shadows on the ground plane.
- An orbit camera with smooth damping.

THE WOW PART
- Growth animation: each plant grows over time, segment by segment, branches extend and leaves unfold;
  plants sway in a procedural wind field whose strength is adjustable.
- Click on the ground to plant the selected species with a random seed; up to 30 plants in a garden;
  a day-night cycle with changing sky color and light direction.
- Seasons slider: leaves change color, fall in autumn as particles, and regrow in spring.

Show the expanded L-system string length and the segment count,
warn before an iteration count would freeze the page, and keep at least 30 fps for a full garden.
Save and load gardens as JSON.
Every control must work.
```

### LIVE TOGETHER - simulation of shared editing (CRDT) with network delays

Tests: distributed systems algorithms, convergence of states, network simulation, clear visualization of events.

```text
Create "crdt_collab_{{MODEL_ID}}_01.html",
a single self-contained file (HTML + CSS + JavaScript inline; no external libraries, no backend,
no real network): a simulation of three users editing one document at the same time over an
unreliable network, showing why CRDTs converge.

SYSTEM
- Three side-by-side editors (Alice, Bob, Carol),
  each with its own replica of a sequence CRDT you implement (RGA or a Logoot/LSEQ-style ordering
  with unique ids made of site id and Lamport clock).
  Inserts and deletes work at any position, including concurrent edits at the same spot.
- A simulated network between every pair of replicas: per-link latency, jitter,
  packet loss and reordering sliders, plus a "partition" toggle that cuts a link and a "heal" button.
  Lost messages are retried until delivered; duplicates are ignored idempotently.

VISUALS (the wow part)
- Messages fly as animated packets along the links between the editors, colored by sender;
  dropped packets explode, reordered ones overtake each other.
- Each editor shows remote cursors and highlights characters by author.
- A convergence indicator: green when all replicas hold the same text, amber while messages are in flight,
  with a counter of operations pending per replica.
- A "naive mode" switch that replaces the CRDT with last-writer-wins on plain index-based operations,
  so the user can watch the replicas diverge under the same scenario.

SCENARIOS
- Buttons that replay scripted scenarios: concurrent insert at the same index,
  delete versus insert in the same word, a 5-second partition with edits on both sides,
  and a randomized fuzz test of 500 operations that must end with identical replicas (show pass/fail).

Include a timeline that lists every operation with its id and vector clock.
Everything must be computed by the real algorithm.
```

### FOURIER ARTIST - epicycles drawing any shape

Tests: discrete Fourier transform, path processing, mathematical animation, interactivity.

```text
Build one self-contained file "fourier_artist_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend): draw anything and watch a chain of rotating circles redraw it.

INPUT
- The user draws a closed path with the mouse or a finger;
  also type text and convert it to a path by sampling the outline of the glyphs rendered on an offscreen canvas;
  also at least 5 built-in shapes (heart, star, treble clef, a map outline,
  a portrait silhouette) defined as point lists in code.
- Resample the path to N evenly spaced points (N adjustable 64-2048).

MATH
- Compute the complex DFT of the path yourself (and an FFT when N is a power of two),
  sort the terms by amplitude and draw the epicycles:
  each circle rotates at its frequency and the tip of the chain traces the curve.
- A slider for the number of circles used, from 1 to N, with the reconstruction updating live,
  and an error metric showing how close the trace is to the original.

VISUALS (the wow part)
- Glowing circles and radius lines, a fading neon trail, smooth 60 fps animation,
  optional 3D tilt of the whole scene.
- A side panel with the amplitude spectrum as bars, where hovering a bar highlights its circle in the chain.
- A "morph" mode that interpolates the Fourier coefficients of two shapes,
  so one drawing smoothly turns into another.
- Export the animation frames as a PNG sequence download or a WebM recording via MediaRecorder,
  and the coefficients as JSON.

Explain the idea in a short collapsible panel in plain language. Every control must work.
```

### PANDEMIC LAB - epidemic simulation: agents versus the SEIR model

Tests: multi-agent simulation, differential equations (Runge-Kutta method), data visualization, comparing models.

```text
Create "pandemic_lab_{{MODEL_ID}}_01.html",
a single self-contained file (HTML + CSS + JavaScript inline; no external libraries such as Chart.js,
no backend): an interactive epidemic laboratory that compares an agent-based world with the classic SEIR equations.

AGENT WORLD
- A city map generated in code with homes, workplaces, schools and shops;
  2000-5000 agents with daily schedules (moving between places along streets), ages and states Susceptible,
  Exposed, Infectious, Recovered, Dead.
- Transmission when agents share a place, depending on contact time, place type and masks;
  incubation and infectious periods drawn from distributions.
- Interventions as toggles and sliders: masks, school closure, lockdown percentage, testing with isolation,
  contact tracing, vaccination rate per day by age group.
- Use a spatial grid so the simulation keeps at least 30 fps at 5000 agents.

MATH MODEL
- An SEIR model with the same parameters integrated with the 4th-order Runge-Kutta method,
  plotted alongside the agent results;
  show R0 computed from the parameters and the effective R(t) estimated from the agent run.

VISUALS (the wow part)
- The city rendered on canvas with agents as colored dots moving smoothly, places glowing by infection count,
  and a heatmap overlay toggle.
- Live charts drawn by hand on canvas: stacked area of states over time, daily new cases with a 7-day average,
  and a comparison line of the SEIR prediction.
- Time controls: play, pause, speed 1x-50x, and a scrubber that replays recorded history.

Scenario presets (no intervention, early lockdown, late lockdown, mass vaccination) and CSV export of the daily statistics.
Use a seeded random generator so a scenario can be reproduced exactly.
Every control must work.
```

### NEON RHYTHM - rhythm game with generated music and a map editor

Tests: precise time synchronization with audio, hit judgment, efficient animation, a level editor.

```text
Build one self-contained file "neon_rhythm_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries, audio files or backend):
a four-lane rhythm game with music generated live by the Web Audio API.

MUSIC AND CHARTS
- At least 3 original songs composed in code (bass, drums,
  lead and chords synthesized with oscillators and noise), each 60-120 seconds, with different tempos.
- A note chart per song and per difficulty (Easy, Normal, Hard) with taps and hold notes; charts are data,
  aligned to the song's beat grid.

GAMEPLAY
- Notes scroll toward a hit line in 4 lanes (keys D F J K, or touch).
  Timing judgement from AudioContext.currentTime, not from frame time: Perfect, Great,
  Good and Miss windows in milliseconds, holds scored for the whole duration.
- Combo, multiplier, accuracy percentage, a health bar that fails the song when empty,
  and a results screen with grade (S/A/B/C/D), a hit-error histogram and best scores in localStorage.
- A calibration screen that measures the player's audio offset by tapping to a click track and applies it.

VISUALS (the wow part)
- A neon highway in perspective with bloom-like glow, lane flashes and particle bursts on hits,
  a background that pulses with the bass using an AnalyserNode, and smooth 60 fps or better.

CHART EDITOR
- Play a song at reduced speed, place and delete notes on a timeline snapped to 1/4, 1/8 or 1/16 beats,
  preview from any point, save and load charts as JSON.

Every control must work and the game must be fully playable from the first screen.
```

### PROCEDURAL WORLD MAP - fantasy world generator with a political map

Tests: procedural noise, Voronoi diagram, climate and river simulation, name generation, image export.

```text
Create a single self-contained file "world_forge_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend): a fantasy world map generator that produces a believable,
beautiful map from a seed.

GENERATION
- Place 5000-20000 points with Poisson-disk sampling,
  build a Voronoi diagram (your own Delaunay triangulation, for example Bowyer-Watson) and use the cells as the map grid.
- Elevation from layered simplex noise plus continent masks; sea level slider;
  coastlines traced from cell borders.
- Climate: temperature by latitude and altitude, prevailing winds carrying moisture,
  rain shadows behind mountains, and biomes from a Whittaker-style table (ice, tundra, taiga, temperate forest,
  grassland, desert, savanna, rainforest, swamp).
- Rivers that flow downhill from rainfall, merge, widen and end in lakes or the sea,
  computed with a flow accumulation pass.
- Civilization: cities placed by habitability,
  kingdoms grown by a weighted flood fill with natural borders along rivers and mountains,
  roads found with A* between cities,
  and generated names from syllable tables with a consistent style per kingdom.

MAP STYLES (the wow part)
- At least three renderers: a colored relief map with hillshading,
  an old parchment atlas with hand-drawn-looking coastlines, hatched mountains and a compass rose,
  and a political map with kingdom colors and labels placed without overlaps.
- Smooth zoom and pan; hover a cell to see its biome, elevation, temperature, rainfall and owner.

Controls for seed, number of points, continents, sea level, temperature, moisture and kingdom count;
regenerate in under 3 seconds for 10000 cells with a progress bar per stage.
Export the map as PNG and the world data as JSON.
Every control must work.
```

### TERMINAL OS - Unix shell with a file system in the browser

Tests: shell parser (pipes, redirections, quotes), virtual file system, implementation of many tools, state and data persistence.

```text
Build "terminal_os_{{MODEL_ID}}_01.html",
one self-contained file (HTML + CSS + JavaScript inline; no external libraries or backend):
a convincing Unix-like terminal with a real in-memory file system.

SHELL
- A parser for quoting (single, double, escapes), variables ($HOME, $PATH, $?), command substitution $(...),
  pipes, redirections (>, >>, <, 2>), && and ||, ; and globbing (*, ?, [abc]).
- Line editing with cursor movement, history (up/down, Ctrl+R reverse search),
  tab completion for commands and paths, Ctrl+C to cancel, clear with Ctrl+L.

FILE SYSTEM
- Directories, files, permissions (rwx for user/group/other), owners, timestamps, symbolic links,
  and . and .. paths; persisted to localStorage and restorable with a "reboot" command.

COMMANDS (all working, with common flags)
- ls (-l, -a, -h), cd, pwd, mkdir -p, rmdir, touch, cp -r, mv, rm -r, ln -s, cat, echo, head, tail, wc,
  sort (-n, -r), uniq (-c), grep (-i, -n, -r, regex), sed with s/// substitution, cut, tr, find (-name, -type),
  chmod, du, df, date, whoami, history, alias, export, env, which, man (a short manual page for every command),
  and a tiny text editor "nano" that opens full-screen.

THE WOW PART
- A boot sequence with kernel-style log lines, a colorful prompt with git-like status,
  ANSI color support in output, and a choice of themes (green phosphor, amber CRT with scanlines, modern dark).
- Three built-in programs: "top" with animated fake processes driven by a scheduler simulation,
  "matrix" rain screensaver, and an "adventure" text game stored as files in /usr/games that the shell can cat and run.

Every listed command and syntax feature must work as described.
```

### ORBITAL MECHANICS - mission to Mars with real orbital physics

Tests: numerical n-body integration, orbital mechanics (Hohmann transfer, launch windows), controls, 3D visualization.

```text
Create a single self-contained file "mars_mission_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries or backend): plan and fly a spacecraft from Earth to Mars with real orbital mechanics.

PHYSICS
- The Sun, Mercury to Jupiter with real orbital elements (semi-major axis, eccentricity, inclination,
  period) positioned from Kepler's equation solved with Newton's method;
  the spacecraft integrated with a symplectic or RK4 integrator under the gravity of the Sun and nearby planets,
  with adaptive time steps.
- Time warp from 1x to 10^7x that stays stable.

MISSION PLANNING (the wow part)
- A porkchop plot: compute transfer delta-v for a grid of departure
  and arrival dates by solving Lambert's problem, and render it as a colored contour map.
  Click a cell to load that trajectory.
- A maneuver node editor: place a node on the orbit,
  drag prograde/normal/radial handles and see the predicted trajectory update live,
  with closest approach to Mars and the required delta-v.
- Sphere-of-influence handling: patched conics view near planets,
  an orbit insertion burn at Mars and a final orbit readout (periapsis, apoapsis, period).

VISUALS
- A 3D solar system view with orbit lines, planets as shaded spheres with procedural textures, a starfield,
  smooth camera focus switching between bodies, and trails of the spacecraft path colored by speed.
- A HUD with date, velocity, distance to target,
  remaining fuel (rocket equation with given Isp and mass) and the mission timeline.

Include a tutorial mission that walks the player through a Hohmann-like transfer, and a free sandbox.
Every control must work and the numbers must be physically consistent.
```
