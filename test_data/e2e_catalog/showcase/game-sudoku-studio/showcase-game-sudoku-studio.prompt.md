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
