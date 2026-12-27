Write an interactive neural network visualization in javascript, css, html in one file.
Build an educational demo that compares three training strategies for neural networks: batch gradient descent,
mini-batch gradient descent, and stochastic gradient descent.
Show the same small neural network and the same dataset for all three strategies.
Animate how weights are updated under each method and display how often updates happen.
Show live charts for loss, update frequency, and convergence speed.
Allow the user to adjust dataset size, batch size, learning rate, and noise level.
Add clear labels explaining the trade-offs between stability, speed, and randomness.
Include controls to start, pause, reset, and step through updates.
Add a visual indicator showing whether the model is currently processing one sample,
a mini-batch, or the full dataset.
Include a short summary panel explaining when each strategy is commonly used.

Use this exact interface layout for this gradient-descent comparison demo:
- top toolbar with title, dataset preset selector, start, pause, step, reset, and synchronized speed controls,
- left configuration panel for batch size, learning rate, dataset size, noise level, number of inputs,
  hidden layers, neurons per hidden layer, and outputs,
- center workspace with three permanently visible side-by-side sections for batch gradient descent,
  mini-batch gradient descent, and stochastic gradient descent,
- inside each section, show the same network architecture diagram above the live update visualization
  so the user sees structure and weight updates together,
- right diagnostics panel showing current batch or sample, update frequency, active weights,
  and explanation of the current optimization step,
- bottom analysis section showing loss curves, convergence speed, update counters, and comparison summary.
All three optimization modes must remain visible together for direct comparison.
Use file name "network_gradient_descent_compare_{{MODEL_ID}}_01.html"
