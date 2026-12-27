Write an interactive neural network visualization in javascript, css, html in one file.
Build a visual demo that explains underfitting, good fit, and overfitting in neural network training.
Show a training dataset and a validation dataset on a chart.
Animate the training process of models with different complexity levels and display their predictions over the data.
Include at least three model modes: too simple, balanced, and too complex.
Show training loss and validation loss curves over time.
Clearly mark the point where overfitting begins.
Add controls to start, pause, reset, and step by epoch.
Let the user adjust model complexity, training duration, and noise in the data.
Include short explanations of why a model can memorize instead of generalize.
Make the UI friendly for beginners and visually clear.

Use this exact interface layout for this fitting and generalization demo:
- top toolbar with title, preset selector, start, pause, step by epoch, and reset controls,
- left configuration panel for model complexity, number of inputs, hidden layers, neurons per hidden layer,
  outputs, learning rate, training duration, and data noise,
- center workspace split into two permanently visible sections:
  left section shows the editable network architecture diagram for the selected model,
  right section shows the data plot with training and validation predictions,
- right diagnostics panel showing current epoch, training loss, validation loss, complexity level,
  overfitting indicator, and explanation of what is happening,
- bottom analysis section showing training and validation curves, generalization summary, and event log.
The architecture diagram and the prediction plot must stay visible together
so the user can connect model complexity with behavior.
Use file name "network_overfitting_demo_{{MODEL_ID}}_01.html"
