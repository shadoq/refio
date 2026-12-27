Write an interactive neural network visualization in javascript, css, html in one file.
Build an educational demo that explains how a convolutional neural network processes an image.
Show a small input image as a grid of pixels.
Animate a convolution filter sliding across the image and producing a feature map.
Include multiple filters and show how each detects different patterns such as edges or simple shapes.
Then visualize a pooling layer and a final dense classification layer.
Add controls to play, pause, reset, and step through each operation.
Let the user switch between different kernels and see how the output changes.
Display intermediate feature maps and highlight the currently active receptive field.
Include short explanations for convolution, kernel, feature map, pooling, and classification.
Keep the math simple but visible.

Use this exact interface layout for this CNN demo:
- top toolbar with title, image preset selector, play, pause, next step, reset, and kernel selector controls,
- left configuration panel for input size, number of convolution layers, filters per layer, kernel sizes,
  pooling settings, dense layer sizes, and output classes,
- center workspace split into two permanently visible sections:
  left section shows the CNN architecture diagram with input, convolution, pooling, flatten, and dense blocks,
  right section shows the live image-processing visualization with receptive field,
  feature maps, and current operation,
- right diagnostics panel showing active layer, active kernel, current feature-map values, output probabilities,
  and explanation of the current transformation,
- bottom analysis section showing intermediate feature maps, tensor-size table, and operation timeline.
The CNN block diagram must always stay visible next to the live feature-map animation.
Use file name "network_cnn_visualizer_{{MODEL_ID}}_01.html"
