"""Parity check between the reference Pyvo harness and the Kotlin implementation in Aman.

Usage (from this folder, with torch, torchaudio, onnxruntime, soundfile installed):
    python pyvo_parity.py clip.wav

Prints, for the LAST 64,600 samples of the clip (what Aman scores on each 4 s step):
  - the speech-gate numbers (active seconds, flatness)
  - the Pyvo score and verdict
  - the first 5 values of the first 3 log-mel frames
Play the same clip through Aman (Demo mode) and compare the on-screen detector percent with
p_synth. A gap above ~0.02 means the Kotlin log-mel or gate differs from the reference.
"""
import sys
import numpy as np
from harness import read16k, logmel, SESS, W, TAU_LO, TAU_HI
from speech_gate import gate_scored_window

a, sr = read16k(sys.argv[1])
w = a[-W:] if len(a) >= W else np.pad(a, (0, W - len(a)), mode="reflect")
g = gate_scored_window(w, 16000, window=W)
print("gate:", g["pass"], g["reason"], "active_s=", g["active_s"], "flatness=", g["flatness"])
mel = logmel(w)
print("logmel shape:", mel.shape)
print("logmel[0:5, 0:3]:\n", np.round(mel[:5, :3], 4))
p = float(SESS.run(None, {"logmel": mel[None, None]})[0].ravel()[0])
verdict = "HUMAN_REAL" if p <= TAU_LO else "AI_GENERATED" if p >= TAU_HI else "INCONCLUSIVE"
print("p_synth =", round(p, 6), verdict)
