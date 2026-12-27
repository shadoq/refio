Write an interactive educational visualization in javascript, css, html in one file.
Build a complete visual demo of reinforcement learning in a 2D grid world.
The app should show an agent learning through trial and error while moving on a grid to reach a goal and avoid penalties.

The app must be fully self-contained in a single HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.
Do not use external libraries.

The interface must be clearly divided into:
1. top header with title and explanation,
2. left panel with controls and training settings,
3. center panel with the animated game board,
4. right panel with live learning statistics and explanation,
5. bottom charts panel for reward and performance over time.

The grid world should include:
- a starting position,
- a goal tile with positive reward,
- penalty tiles,
- optional walls or obstacles,
- optional bonus items,
- episode reset when the goal is reached or max steps are exceeded.

The app must visualize the learning process in real time. Show:
- the current agent position,
- the action chosen at each step,
- the reward received,
- the current episode number,
- total reward in the episode,
- exploration vs exploitation behavior,
- the learned values or Q-values for each state or state-action pair.

Add controls for:
- start training,
- pause training,
- single step,
- single episode,
- reset training,
- randomize map,
- choose map preset,
- speed slider,
- epsilon slider,
- learning rate slider,
- discount factor slider,
- maximum steps per episode.

Add mode selection for:
- Q-learning,
- SARSA,
- random agent baseline.

The visualization must show Q-values directly on the grid using arrows, numbers,
or small directional indicators inside each cell.
The currently selected action should be highlighted.
The interface should make it easy to see how the policy improves over time.

Add charts showing:
- reward per episode,
- average reward,
- success rate,
- episode length,
- exploration rate over time.

The explanation panel should describe what reinforcement learning is, what state, action, reward, policy,
and value mean, and how the chosen algorithm updates knowledge after each step.

Include a beginner mode with very simple explanations and an advanced mode with update formulas.
The advanced mode should display the current update equation with actual values substituted during training.

Use this exact interface layout for this reinforcement-learning grid world demo:
- top toolbar with title, map preset selector, algorithm selector, start training, pause, single step,
  single episode, and reset controls,
- left configuration panel for grid size, obstacle density, reward settings, epsilon, learning rate,
  discount factor, maximum steps, and if a neural approximator is used then also number of inputs,
  hidden layers, neurons per hidden layer, and outputs,
- center workspace split into two permanently visible sections:
  left section shows the agent architecture or Q-table or policy-network schematic,
  right section shows the live grid world with agent, goal, penalties, and chosen actions,
- right diagnostics panel showing current state, selected action, reward, Q-values or policy values,
  episode statistics, and explanation of the update,
- bottom analysis section showing reward curve, success rate, episode length, exploration history,
  and optional policy map.
The control model schematic and the environment simulation must remain visible together at all times.
Use file name "network_reinforcement_gridworld_{{MODEL_ID}}_01.html"
