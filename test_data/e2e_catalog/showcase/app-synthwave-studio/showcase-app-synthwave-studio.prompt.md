Build a complete browser music studio as one self-contained file "synthwave_studio_{{MODEL_ID}}_01.html"
(HTML + CSS + JavaScript inline; no external libraries, samples, CDNs or backend).
All sound must be synthesized with the Web Audio API.

INSTRUMENTS
- A polyphonic subtractive synth: 2 oscillators (sine/saw/square/triangle) with detune,
  a resonant low-pass filter with its own ADSR envelope, an amp ADSR, an LFO routable to pitch,
  filter cutoff or amplitude, and a glide control.
- A drum machine with kick, snare, closed hat, open hat and clap,
  each synthesized from oscillators and filtered noise (no samples), each with tune, decay and level.
- An effects chain: feedback delay synced to tempo,
  a convolution reverb whose impulse response is generated in code, and a master compressor.

SEQUENCER
- A 16-step pattern grid for drums and a piano-roll for the synth (2 octaves visible, scrollable),
  with per-step velocity and accent.
- Tempo 60-200 BPM and swing 0-75%.
  Scheduling must use a look-ahead scheduler on AudioContext.currentTime, not setInterval timing,
  so playback never drifts or stutters when the tab is busy.
- 4 pattern slots with copy/paste and a song mode that chains patterns.
- The computer keyboard plays the synth live (two rows mapped like piano keys), with octave shift.

VISUALS (the wow part)
- A full-width spectrum analyzer with logarithmic frequency axis and peak-hold dots,
  a phosphor-style oscilloscope and a scrolling spectrogram, all drawn on canvas at 60 fps.
- The UI is a retro-futuristic synthwave hardware panel: neon grid horizon,
  glowing knobs that you drag vertically, LED step buttons that light up with the playhead.

PERSISTENCE AND EXPORT
- Save and load the whole project (patches, patterns, song) as JSON and to localStorage.
- Render the song offline with OfflineAudioContext and download it as a 16-bit WAV file encoded in code.

QUALITY BAR
- Ship a factory demo song that starts with one click and sounds musical.
- No clicks or pops on note start and stop (use envelopes), no memory growth over a 10-minute playback.
- Every visible control must work. No TODOs, no placeholder functions.
