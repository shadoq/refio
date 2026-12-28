Write an interactive educational game in javascript, css, html in one file.
Build a simple arcade-style game where an AI agent learns during play to catch falling rewards and avoid falling penalties.
The app should clearly visualize reinforcement learning while the game is running.

The app must be fully self-contained in a single HTML file with embedded CSS and JavaScript.
Use only vanilla JavaScript, HTML, and CSS.

The gameplay should be simple:
- objects fall from the top of the screen,
- some objects are worth positive reward,
- some objects are worth negative reward,
- the agent can move left, right, or stay still,
- episodes run repeatedly so the AI can improve.

The app should include these modes:
- manual human control,
- AI training mode,
- AI evaluation mode after training.

The interface should include:
- start menu,
- game screen,
- live score,
- reward counter,
- episode counter,
- current action display,
- exploration indicator,
- training charts,
- explanation panel.

The AI training should visibly improve behavior over time.
The agent should initially behave poorly, then gradually learn to catch good objects and avoid bad ones.
Show decision-making in real time by highlighting the chosen action and optionally displaying action values.

Add controls for:
- start,
- pause,
- reset,
- train for one episode,
- train continuously,
- switch mode,
- speed control,
- learning rate,
- epsilon,
- difficulty.

Add a chart for reward per episode and another chart for average score over time.
Add an optional debug overlay showing state information and action preferences.

The explanation panel should narrate the learning in simple language.
For example, explain that the agent is discovering patterns between positions of falling objects and future reward outcomes.

Use a clean and modern UI with readable text and smooth animation. 

Use this exact interface layout for this reward-catching RL game:
- top toolbar with title, game mode selector, start, pause, train one episode,
  train continuously, and reset controls,
- left configuration panel for falling speed, difficulty, reward rules, epsilon, learning rate, discount factor,
  and if a neural model is used then architecture parameters,
- center workspace split into two permanently visible sections:
  left section shows the policy or value-model schematic,
  right section shows the live arcade game where the agent catches rewards and avoids penalties,
- right diagnostics panel showing current state, chosen action, reward outcome, exploration level, score,
  and explanation of the current policy update,
- bottom analysis section showing reward history, average score curve, action distribution,
  and debug state summary.
Keep the game and the controller diagram visible at the same time; do not put either one behind tabs.
Use file name "network_reward_catcher_rl_{{MODEL_ID}}_01.html"
