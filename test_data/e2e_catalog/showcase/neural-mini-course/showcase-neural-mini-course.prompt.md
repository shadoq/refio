Write an interactive educational web app in javascript, css, html in one file.
Build a beginner-friendly visual guide to neural networks.
Include multiple chapters or tabs: 1) what a neuron is, 2) how layers are built, 3) forward propagation,
4) loss calculation, 5) backpropagation, 6) gradient descent, 7) supervised learning,
8) unsupervised learning, 9) reinforcement learning, and 10) overfitting vs generalization.
Each tab should contain animated visualizations, short explanations, and interactive controls.
Show neural networks as diagrams with neurons and weighted connections.
Allow the user to interact with small datasets and watch parameters update during training.
Include charts for loss and accuracy where relevant.
Add navigation, start and reset controls, and a clean modern UI.
Make everything work without external dependencies.

Use this exact interface layout for this neural-network mini-course:
- top toolbar with title, chapter selector, next chapter, previous chapter, play, pause, and reset controls,
- left configuration panel for chapter-specific parameters and architecture settings relevant to the current lesson,
- center workspace split into two permanently visible sections:
  left section shows the current network or model architecture diagram,
  right section shows the live chapter visualization,
- right diagnostics panel showing chapter explanation, current lesson step, active values, and glossary notes,
- bottom analysis section showing chapter-specific charts, timelines, comparisons, or logs.
Each chapter may adapt the internal controls,
but the overall layout must remain consistent so the user always knows where to find architecture,
visualization, explanation, and metrics.
Use file name "network_neural_network_course_{{MODEL_ID}}_01.html"
