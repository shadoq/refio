Write an interactive neural network visualization in javascript, css, html in one file.
Build a visual demo of a multilayer perceptron with an input layer, one hidden layer, and an output layer.
Show neurons as circles and weighted connections as lines whose thickness and opacity depend on weight magnitude.
Animate forward propagation step by step,
showing how input values travel through the network and how activations are computed in each neuron.
Allow the user to edit the number of input neurons, hidden neurons, and output neurons.
Display values for weights, biases, weighted sums, and activation outputs.
Add controls for play, pause, next step, reset, and randomize parameters.
Let the user switch between sigmoid, tanh,
and ReLU activation functions and explain how each changes the behavior.
Show a side panel with equations for each layer and highlight currently active calculations during animation.
Include a clean start screen and an information panel for beginners.

Use this exact interface layout for this MLP forward-pass demo:
- top toolbar with title, preset selector, play, pause, next step, reset, and randomize network controls,
- left configuration panel for number of inputs, number of hidden layers, neurons per hidden layer,
  number of outputs, activation function, and example input values,
- center workspace split into two permanently visible sections:
  left section shows the editable network architecture diagram,
  right section shows the live forward-pass animation with values moving through the layers,
- right diagnostics panel showing active layer, weights, biases, weighted sums, activations,
  and explanation of the current calculation,
- bottom analysis section showing equations, value tables, and step timeline.
The network diagram must update immediately when architecture parameters change,
and both the diagram and process animation must remain visible together at all times.
Use file name "network_mlp_forward_pass_{{MODEL_ID}}_01.html"
