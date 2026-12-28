Write an interactive neural network visualization in javascript, css, html in one file.
Build an educational comparison app that shows different neural network training methods side by side.
Include at least the following methods: supervised learning, unsupervised learning,
and reinforcement learning.
For supervised learning, show a small classifier learning from labeled points.
For unsupervised learning, show clustering or dimensional grouping of unlabeled points.
For reinforcement learning, show a simple agent learning to reach a goal on a grid using rewards and penalties.
Present each method in a separate panel with its own animation and controls.
Add a comparison summary showing training data type, feedback type, goal,
and typical use cases for each method.
Include start, pause, reset, and step buttons for every panel.
Add concise explanations aimed at non-experts.
Make the layout clear and modern, with visible labels and legends.

Use this exact interface layout for this learning-method comparison demo:
- top toolbar with title, shared preset selector, synchronized run controls, and comparison mode label,
- left configuration panel for dataset selection, environment selection, animation speed,
  and method-specific settings,
- center workspace with three permanently visible columns: supervised learning panel,
  unsupervised learning panel, and reinforcement learning panel,
- within each column, show the method-specific architecture or control schematic above the live visualization
  so the user sees both structure and behavior together,
- right diagnostics panel showing synchronized comparison notes, current status for all methods,
  and explanation of the main differences,
- bottom analysis section showing comparative charts, summary table, and event logs.
Do not make the user switch tabs to compare methods.
All three methods must be visible in parallel in one view.
Use file name "network_learning_methods_compare_{{MODEL_ID}}_01.html"
