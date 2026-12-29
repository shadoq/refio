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
