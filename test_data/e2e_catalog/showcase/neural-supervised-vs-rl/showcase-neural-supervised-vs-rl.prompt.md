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
