Write an interactive neural network visualization in javascript, css, html in one file.
Build an educational demo that explains how a recurrent neural network processes sequences over time.
Show a sequence of input tokens entering the network step by step.
Visualize the hidden state being passed from one time step to the next.
Animate how each new input updates the internal state and contributes to the final prediction.
Include examples such as predicting the next character, classifying a short sequence,
or processing a simple time series.
Add controls for play, pause, next step, reset, and random example generation.
Show the hidden state values, current input, output probabilities, and final prediction.
Add a comparison note explaining how sequence processing differs from a standard feedforward neural network.
Include concise beginner-friendly explanations.

Use this exact interface layout for this RNN sequence demo:
- top toolbar with title, sequence preset selector, play, pause, next step, reset, and random example controls,
- left configuration panel for sequence length, input size, hidden state size, number of recurrent layers,
  output size, activation settings, and task type,
- center workspace split into two permanently visible sections:
  left section shows the recurrent architecture diagram with inputs, recurrent hidden state flow, time steps,
  and outputs, right section shows the live sequence-processing animation over time,
- right diagnostics panel showing current time step, input token or value, hidden state, output probabilities,
  and explanation of the current update,
- bottom analysis section showing hidden-state history, output history, and step timeline.
The user must always see both the recurrent architecture and the temporal processing at the same time.
Use file name "network_rnn_sequence_demo_{{MODEL_ID}}_01.html"
