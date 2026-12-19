"""Speech-presence gate for Pyvo, and the safe normalisation that goes with it.

Why it exists: the per-clip normalisation inside the ONNX graph divides by the clip's own standard
deviation. For a silent or near-silent clip that standard deviation is about zero, so the division
amplifies numerical noise into a full-scale pattern, and the model answered "synthetic" with
near-certainty (1.4 gave 0.99999 on pure silence).

The gate runs before the model. A clip with no speech is reported as "no speech / cannot judge" and
never reaches the network.

Thresholds are picked from measurement, not by eye. Across every valid clip we have (27 real, 4
Camb.ai, XTTS, gTTS, Chatterbox, 4 parity clips) the statistics were:
    active speech duration   7.53 s .. 45.83 s
    spectral flatness        0.069 .. 0.303   (over active frames only)
Across every non-speech signal (pure silence, near-silence at 1e-4 and 1e-5, white noise, a 440 Hz
tone, and the four noise-only Kemetone files):
    active speech duration   0.00 s .. 0.03 s
    spectral flatness        0.497 .. 1.000

So both criteria sit in a measured gap:
    MIN_ACTIVE_S = 1.0     whole clip  (33x above the highest non-speech value, 7.5x below the lowest valid)
    WINDOW_MIN_ACTIVE_S = 0.15  scored 4.04 s window (3x above the 0.00 s of every non-speech window,
                                3x below the 0.46 s of the sparsest valid window)
    MAX_FLATNESS = 0.45    (1.5x above the highest valid value, 1.1x below the lowest non-speech one)
A clip must pass both. Frame analysis: 25 ms frames, 10 ms hop, activity threshold
max(0.00316, 3x the 10th-percentile frame RMS), i.e. -50 dBFS absolute floor or 9.5 dB over the
clip's own noise floor.
"""
import numpy as np

SR = 16000
FRAME = 400      # 25 ms
HOP = 160        # 10 ms
MIN_ACTIVE_S = 1.0        # whole-clip: is there speech anywhere in the file
WINDOW_MIN_ACTIVE_S = 0.15  # scored 4.04 s window: is there speech in the part the model sees
MAX_FLATNESS = 0.45
ABS_FLOOR = 0.00316          # -50 dBFS


def gate(waveform, sr=SR, min_active=MIN_ACTIVE_S):
    """waveform: 1-D float array at `sr`. Returns a dict with pass/fail and the measurements."""
    a = np.asarray(waveform, dtype=np.float32)
    if sr != SR:
        n = len(a); m = int(round(n * SR / sr))
        a = np.interp(np.linspace(0, n - 1, m), np.arange(n), a).astype(np.float32)
    if len(a) < FRAME:
        a = np.pad(a, (0, FRAME - len(a)))
    n_fr = 1 + (len(a) - FRAME) // HOP
    fr = np.stack([a[i * HOP:i * HOP + FRAME] for i in range(n_fr)])
    rms = np.sqrt((fr ** 2).mean(1) + 1e-12)
    noise_floor = float(np.percentile(rms, 10))
    thr = max(ABS_FLOOR, noise_floor * 3.0)
    active = rms > thr
    active_s = float(active.sum() * HOP / SR)
    if active.any():
        win = np.hanning(FRAME)
        flats = []
        for f in fr[active][::3]:
            X = np.abs(np.fft.rfft(f * win)) + 1e-12
            flats.append(float(np.exp(np.mean(np.log(X))) / np.mean(X)))
        flatness = float(np.mean(flats))
    else:
        flatness = 1.0
    clip_rms = float(np.sqrt((a ** 2).mean()))
    if active_s < min_active:
        reason = 'no_speech'
    elif flatness > MAX_FLATNESS:
        reason = 'not_speech_like'
    else:
        reason = None
    return {'pass': reason is None, 'reason': reason, 'active_s': round(active_s, 2),
            'flatness': round(flatness, 3), 'rms': round(clip_rms, 6),
            'db': round(float(20 * np.log10(clip_rms + 1e-12)), 1)}


def gate_scored_window(waveform, sr=SR, window=64600, window_min_active=WINDOW_MIN_ACTIVE_S):
    """Gate the exact window the model will score.

    The model scores one 64,600-sample window, taken from the centre of a longer clip. A clip can
    contain speech while that window is pure silence (a long pause in the middle, or speech only at
    one end), and the model would then answer from silence. So the decision is made on the scored
    window, and the whole-clip measurement is returned alongside it for transparency.
    """
    a = np.asarray(waveform, dtype=np.float32)
    if sr != SR:
        n = len(a); m = int(round(n * SR / sr))
        a = np.interp(np.linspace(0, n - 1, m), np.arange(n), a).astype(np.float32)
    n = len(a)
    if n >= window:
        start = (n - window) // 2
        seg = a[start:start + window]
    else:
        seg = np.pad(a, (0, window - n), mode='reflect')
        start = 0
    whole = gate(a, SR)
    win = gate(seg, SR, min_active=window_min_active)
    out = dict(win)
    if not out['pass'] and out['reason'] == 'no_speech' and whole['pass']:
        out['reason'] = 'no_speech_in_window'
    out['clip'] = whole
    out['window_start_s'] = round(start / SR, 2)
    return out
