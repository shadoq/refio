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
