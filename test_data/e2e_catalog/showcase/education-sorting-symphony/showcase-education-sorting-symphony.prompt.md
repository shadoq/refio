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
