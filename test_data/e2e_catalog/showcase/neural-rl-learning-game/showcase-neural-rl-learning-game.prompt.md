Write an interactive educational game in javascript, css, html in one file.
Build a simple 2D game in which an AI agent learns during gameplay using reinforcement learning.
The game should clearly show that the agent starts with little or no knowledge
and gradually improves by collecting rewards and avoiding mistakes.

The app must be fully self-contained in one HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.

The game concept should be simple and visually readable. The world should contain:
- a player-controlled or AI-controlled character,
- collectible reward items,
- harmful obstacles or traps,
- a clear score system,
- repeated episodes so that learning can continue over time.

The app must support three modes:
1. human plays manually,
2. AI learns and plays,
3. split-screen or side-by-side comparison between human and AI.

The interface should include:
- a start menu,
- game area,
- score display,
- current episode display,
- current reward display,
- exploration rate display,
- action log,
- training statistics panel,
- charts for reward and score progression,
- explanation panel describing what the AI is currently learning.

The AI mode should visibly demonstrate learning.
At first the agent should move inefficiently or randomly,
but over time it should become better at collecting rewards and avoiding danger.
Show current chosen action, reward after action, and updated internal values.

Add controls for:
- start,
- pause,
- reset,
- next step,
- next episode,
- switch mode,
- change training speed,
- adjust epsilon,
- adjust learning rate,
- adjust map difficulty.

The game should visually highlight:
- states being visited,
- actions being chosen,
- rewards received,
- improvement over time.

Add an optional overlay showing the learned policy or action preference on the map.
Show a chart of reward per episode and a chart of success rate.

The explanation panel should clearly describe what is happening in plain language, for example:
“The agent tried moving right because it is still exploring”
or “The agent now prefers moving toward reward tiles because those actions produced better long-term reward.”

Make the UI polished, readable, and educational. 

Use this exact interface layout for this RL learning game:
- top toolbar with title, mode selector, start, pause, next step, next episode, and reset controls,
- left configuration panel for map difficulty, reward rules, epsilon, learning rate, discount factor,
  episode length, and if a neural policy or value model is used then editable architecture parameters,
- center workspace split into two permanently visible sections:
  left section shows the policy or value model schematic,
  right section shows the live game area where the agent moves and learns,
- right diagnostics panel showing current state, current action, reward received,
  exploration versus exploitation status, score, and explanation of the current choice,
- bottom analysis section showing reward-per-episode chart, success-rate chart, action log,
  and policy overlay summary.
Never make the user switch away from the game to inspect the control model.
Both must stay visible in the same view.
Use file name "network_rl_learning_game_{{MODEL_ID}}_01.html"
