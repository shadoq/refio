Build a regular expression engine with a visualizer in a single self-contained file (no external libraries; do not use JavaScript's RegExp to do
the matching).

Engine: a parser for a regex subset (literals, `.`, character classes with ranges and negation,
escapes `\d \w \s`, groups, alternation `|`, `*`, `+`, `?`, and counted repetition `{m,n}`) that
builds an AST and reports syntax errors with a position. Compile the AST to an NFA with Thompson's
construction, convert it to a DFA with the subset construction, and minimize the DFA (Hopcroft or
Moore). Match whole strings and search for all matches in a text.

Visualizer: show the AST as a tree, and the NFA, the DFA and the minimized DFA as state graphs with
a readable automatic layout (layered or force-directed), labeled edges, start and accepting states.
Step-by-step matching animates the active state set on the NFA and the current state on the DFA as
each character is consumed, with play, pause, step and speed. Show the state count of each automaton.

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
