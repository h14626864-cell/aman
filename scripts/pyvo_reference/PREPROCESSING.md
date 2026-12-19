# Preprocessing contract (Pyvo 1.7)

1. Decode to float32 PCM, average channels to mono.
2. Resample to 16,000 Hz by linear interpolation (output length round(n * 16000 / rate), endpoints included).
3. Window: 64,600 samples = 4.0375 s. Clips longer than one window are scored on three windows
   (start, middle, end; starts at linspace(0, n - 64600, 3)). Clips shorter than one window are
   reflect-padded to 64,600 samples and scored once.
4. Log-mel: 512-point periodic Hann, hop 160, centred STFT with reflection padding, 64 HTK mel bins
   from 20 to 7,600 Hz, no mel normalisation, natural log of the mel energy plus 1e-6.
   One window gives 404 frames, input tensor float32 [batch, 1, 64, 404] (mel bins before time).
5. Per-clip mean and standard deviation normalisation is inside the ONNX graph. Do not apply it again.
6. Score each window, keep the highest. Output `fake_prob` in [0, 1].
7. Speech gate (recommended, see speech_gate.py): a clip with less than 1.0 s of active speech, or a
   spectral flatness above 0.45, gets no verdict at all. Silence and noise must not be scored.
