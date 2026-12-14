## AI Studio Mobile v1.1.1

- **Fix reply scroll anchoring**: the pin expired during the model's thinking phase (no text growth for 3 seconds), so by the time the reply streamed, the view chased the end again. The pin now holds while generation is in progress (Stop button present) and places the reply start below the sticky prompt bubble.

Install over v1.1.0 normally; no uninstall needed.
