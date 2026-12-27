Write an interactive neural network visualization in javascript, css, html in one file.
Build a visual educational demo of a small neural network that learns using backpropagation.
Show a network with two input neurons, one hidden layer, and one output neuron.
Animate the full training cycle: forward pass, loss calculation, backward pass,
gradient calculation, and weight update.
Highlight the active neurons and connections during each phase.
Display the current input sample, predicted output, expected output, error value,
gradients, and updated weights.
Add controls for play, pause, single-step, next sample, next epoch, and reset.
Include sliders for learning rate and dataset size.
Provide preset datasets such as AND, OR, XOR, and simple regression.
Show the loss curve updating live during training.
Add short beginner-friendly explanations for forward propagation, loss, gradient descent, and backpropagation.

Use this exact interface layout for this backpropagation demo:
- top toolbar with title, dataset preset selector, play, pause, single-step, next sample,
  next epoch, and reset controls,
- left configuration panel for number of inputs, hidden layers, neurons per hidden layer, outputs,
  learning rate, activation function, and dataset settings,
- center workspace split into two permanently visible sections:
  left section shows the editable network architecture diagram,
  right section shows the active training phase visualization for forward pass, loss, backward pass,
  gradients, and weight updates,
- right diagnostics panel showing current sample, expected output, prediction, loss, gradients, updated weights,
  and explanation of the current training phase,
- bottom analysis section showing loss curve, accuracy curve, gradient tables, and event history.
Never use tabs to separate the architecture diagram from the training visualization;
both must stay visible simultaneously.
Use file name "network_backpropagation_visualizer_{{MODEL_ID}}_01.html"
