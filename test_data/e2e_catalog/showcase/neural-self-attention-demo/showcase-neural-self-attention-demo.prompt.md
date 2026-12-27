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
