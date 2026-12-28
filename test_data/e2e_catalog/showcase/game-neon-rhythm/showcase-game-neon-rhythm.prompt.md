Build one self-contained file "neon_rhythm_{{MODEL_ID}}_01.html" (HTML + CSS + JavaScript inline;
no external libraries, audio files or backend):
a four-lane rhythm game with music generated live by the Web Audio API.

MUSIC AND CHARTS
- At least 3 original songs composed in code (bass, drums,
  lead and chords synthesized with oscillators and noise), each 60-120 seconds, with different tempos.
- A note chart per song and per difficulty (Easy, Normal, Hard) with taps and hold notes; charts are data,
  aligned to the song's beat grid.

GAMEPLAY
- Notes scroll toward a hit line in 4 lanes (keys D F J K, or touch).
  Timing judgement from AudioContext.currentTime, not from frame time: Perfect, Great,
  Good and Miss windows in milliseconds, holds scored for the whole duration.
- Combo, multiplier, accuracy percentage, a health bar that fails the song when empty,
  and a results screen with grade (S/A/B/C/D), a hit-error histogram and best scores in localStorage.
- A calibration screen that measures the player's audio offset by tapping to a click track and applies it.

VISUALS (the wow part)
- A neon highway in perspective with bloom-like glow, lane flashes and particle bursts on hits,
  a background that pulses with the bass using an AnalyserNode, and smooth 60 fps or better.

CHART EDITOR
- Play a song at reduced speed, place and delete notes on a timeline snapped to 1/4, 1/8 or 1/16 beats,
  preview from any point, save and load charts as JSON.

Every control must work and the game must be fully playable from the first screen.
