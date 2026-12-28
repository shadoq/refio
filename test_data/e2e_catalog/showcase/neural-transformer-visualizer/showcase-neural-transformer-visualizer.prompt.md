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
