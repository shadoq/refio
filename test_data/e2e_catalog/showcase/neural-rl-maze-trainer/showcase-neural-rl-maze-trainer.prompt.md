Write an interactive educational game in javascript, css, html in one file.
Build a maze game in which an AI agent learns to reach the exit using reinforcement learning.
The app should make the learning process visible and understandable during gameplay.

The app must be self-contained in a single HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.
No external frameworks.

The maze should include:
- start point,
- goal point,
- walls,
- optional trap cells,
- optional reward cells,
- multiple maze layouts.

The interface must include:
- top title and short intro,
- left settings panel,
- center maze visualization,
- right panel with learning information,
- bottom performance charts.

The settings panel should include:
- start training,
- pause,
- single step,
- next episode,
- reset,
- maze preset selector,
- random maze generator,
- algorithm selector,
- learning rate,
- discount factor,
- epsilon,
- speed slider.

Support at least:
- Q-learning,
- SARSA,
- random movement baseline.

The maze view should animate each move of the agent.
Highlight the current cell, available actions, selected action, received reward, and visited path.
Add an optional heatmap showing which areas have been explored most often.
Add an optional overlay showing the currently learned best action for each cell.

The right panel should show:
- current episode,
- current step,
- cumulative reward,
- success or failure,
- exploration percentage,
- current update formula,
- simplified explanation of the current decision.

The bottom charts should show:
- success rate over time,
- reward per episode,
- average episode length.

Include a human mode where the user can play the maze manually and compare that path with the learned AI path.
Add a side-by-side comparison mode showing untrained vs trained agent behavior.

The design should be clean and easy to read.
This is an educational visualization first and a game second.

Use this exact interface layout for this RL maze trainer:
- top toolbar with title, maze preset selector, algorithm selector, start training, pause, single step,
  next episode, and reset controls,
- left configuration panel for maze generation, epsilon, learning rate, discount factor, reward settings,
  maximum steps, and if a neural controller is used then architecture parameters,
- center workspace split into two permanently visible sections:
  left section shows the agent controller schematic or Q-table structure,
  right section shows the live maze with current path, visited cells, goal, traps, and chosen action,
- right diagnostics panel showing current position, action options, chosen action, reward,
  current update formula, and explanation of the decision,
- bottom analysis section showing success-rate chart, reward curve, episode length chart,
  and exploration heatmap.
The maze and the controller schematic must remain visible together so the learning logic is never hidden.
Use file name "network_rl_maze_trainer_{{MODEL_ID}}_01.html"
