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
