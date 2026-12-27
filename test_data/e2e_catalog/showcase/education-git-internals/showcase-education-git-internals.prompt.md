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
