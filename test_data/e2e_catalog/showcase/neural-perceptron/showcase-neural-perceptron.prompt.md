Write an interactive neural network visualization in javascript, css, html in one file.
Build a visual demo of a single-layer perceptron that classifies 2D points on a coordinate plane.
Show input points from two classes with different colors and shapes.
Display the perceptron as a neuron with weighted inputs, bias, and output.
Visualize the decision boundary line updating during training.
Add controls to start, pause, reset, and step through training one iteration at a time.
Show current weights, bias, learning rate, epoch number, and classification accuracy.
Allow the user to generate random datasets of 50 to 300 points and switch between linearly separable and non-linearly separable data.
Animate how the weights change after each mistake.
Include short explanations in the UI describing what the perceptron is doing.
Add a small panel that explains why a single-layer perceptron cannot solve XOR.

Use this exact interface layout for this perceptron demo:
- top toolbar with title, dataset preset selector, start, pause, step, reset, and randomize dataset controls,
- left configuration panel for learning rate, dataset type, point count, class noise, and perceptron parameters,
- center workspace split into two permanently visible sections:
  left section shows the 2D point plane with decision boundary,
  right section shows the perceptron architecture diagram with inputs, weights, bias, and output,
- right diagnostics panel showing current weights, bias, epoch, current sample, prediction, error,
  and short explanation of the current update,
- bottom analysis section showing accuracy history, mistake count, and event log.
Do not hide the architecture diagram behind tabs or modals.
The point plane and the perceptron schematic must stay visible at the same time.
Use file name "network_perceptron_{{MODEL_ID}}_01.html"
