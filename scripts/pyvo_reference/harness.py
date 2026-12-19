"""Reference harness for Pyvo 1.7.

Change from 1.6: the clip is scored on THREE 4.0375 s windows (start / middle / end) and the highest
score is kept. 1.6 scored one centre window, which meant a long clip was judged on a slice of itself:
on the held-out XTTS v2 column that cost 44 points of recall (47.3% centre-only vs 91.3% best-of-3 at
the shipped threshold). Everything else matches training: 16 kHz mono, reflect padding, log-mel
64 x 404, per-clip standardisation inside the ONNX graph.

Thresholds come from validation only: the internal ArA-DF validation slice (96 genuine / 218 spoof
clips, carved out of the training side and never trained on), best-of-3 windows. TAU_LO is that
slice's 93rd percentile, i.e. the operating point that targets 7% false positives on genuine speech.
"""
import argparse, json, pathlib, sys
import numpy as np, onnxruntime as ort, soundfile as sf, torch, torchaudio

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from speech_gate import gate  # noqa: E402

W = 64600                      # 4.0375 s at 16 kHz
TAU_LO = 0.7000                # quantile(arabic val genuine, 0.93) -> 7% FPR target, best-of-3
TAU_HI = 0.9138                # quantile(arabic val spoof, 0.10), best-of-3
N_WINDOWS = 3
MEL = torchaudio.transforms.MelSpectrogram(sample_rate=16000, n_fft=512, hop_length=160,
                                           n_mels=64, f_min=20, f_max=7600, power=2)
_opts = ort.SessionOptions(); _opts.intra_op_num_threads = 1; _opts.enable_cpu_mem_arena = False
SESS = ort.InferenceSession(str(HERE / 'pyvo17.onnx'), sess_options=_opts,
                            providers=['CPUExecutionProvider'])


def read16k(path):
    a, sr = sf.read(str(path), dtype='float32', always_2d=True)
    a = a.mean(1)
    if sr != 16000:
        n = len(a); m = int(round(n * 16000 / sr))
        a = np.interp(np.linspace(0, n - 1, m), np.arange(n), a).astype(np.float32)
    return a, sr


def windows(a, k=N_WINDOWS):
    """Start / middle / end windows. A clip shorter than one window is reflect-padded (one window)."""
    n = len(a)
    if n <= W:
        return [np.pad(a, (0, W - n), mode='reflect')]
    return [a[st:st + W] for st in np.linspace(0, n - W, k).astype(int)]


def logmel(w):
    with torch.inference_mode():
        return torch.log(MEL(torch.from_numpy(w)[None]) + 1e-6).numpy()[0]


def analyze(path):
    a, sr = read16k(path)
    g = gate(a, sr)
    out = {'file': str(path), 'seconds': round(len(a) / sr, 3), 'status': 'ok',
           'active_s': round(g['active_s'], 3), 'flatness': round(g['flatness'], 3),
           'verdict': None, 'p_synth': None}
    if not g['pass']:
        out['status'] = 'no_speech'
        return out
    ws = windows(a)
    x = np.stack([logmel(w) for w in ws])[:, None]
    per_window = SESS.run(None, {'logmel': x})[0].ravel()
    p = float(per_window.max())
    out['p_synth'] = round(p, 6)
    out['p_per_window'] = [round(float(v), 4) for v in per_window]
    out['n_windows'] = len(ws)
    out['verdict'] = ('HUMAN_REAL' if p <= TAU_LO else
                      'AI_GENERATED' if p >= TAU_HI else 'INCONCLUSIVE')
    return out


if __name__ == '__main__':
    ap = argparse.ArgumentParser()
    ap.add_argument('path', nargs='?')
    ap.add_argument('--dir')
    ap.add_argument('--json', action='store_true')
    a = ap.parse_args()
    files = sorted(pathlib.Path(a.dir).rglob('*.wav')) + sorted(pathlib.Path(a.dir).rglob('*.flac')) if a.dir else [pathlib.Path(a.path)]
    rows = [analyze(f) for f in files]
    if a.json:
        print(json.dumps(rows, indent=1))
    else:
        for r in rows:
            print(f"{r['file']}\t{r['status']}\t{r['verdict']}\t{r['p_synth']}\t{r['active_s']}s")
