# أمان — Aman

Aman is an Android phone app that listens to the far end of a call and warns you when the voice on the other side sounds generated rather than human. It replaces the dialer, so the warning appears during the call itself, not after the money is gone.

تطبيق أندرويد بيحلّل صوت الطرف التاني أثناء المكالمة وينبّهك لو الصوت شبه صوت متولّد بالذكاء الاصطناعي. التطبيق بديل لبرنامج الاتصال، فالتحذير بيظهر جوه المكالمة نفسها.

## What it does

* **Live synthetic-voice detection, fully on the phone.** Every 4 seconds of the call, the latest 64,600 samples (about 4.04 s) of the far-end audio go through a speech gate and then the local **Pyvo 1.7** model (ONNX Runtime). The user sees a fresh result every 4 seconds for the whole call: 0-4 s, 4-8 s, 8-12 s and so on. The last six results (24 s) are averaged so one noisy interval does not raise an alarm.
* **Voiceprint check.** You can enrol the voices you trust (family members, for example) by reading a few sentences. Those prints stay in a local Room database and are matched on the phone.
* **Calibration.** Test Lab plays a set of known real and known generated clips so you can check how the detector behaves on your phone's speaker and microphone.
* **Call warnings.** Risky calls get a banner, a vibration and a line in the call log. Recent calls keep the score and the reason next to each number.

## How the verdict is decided

Pyvo returns a score per window (`fake_prob`, a confidence score, not a calibrated probability). At or above 0.9138 the window is synthetic, at or below 0.700 it is human, and in between it is inconclusive. Windows with no speech (silence, noise, music) get no verdict and the previous one stays on screen.

* SAFE: speech windows are human or inconclusive.
* SUSPICIOUS: the latest window is synthetic, or the rolling average is high, or the voice does not match the enrolled contact.
* DANGER: two of the last three speech windows are synthetic, or the latest window is synthetic and the voice also does not match the enrolled contact.

Pyvo was built for Egyptian Arabic. Other languages are unmeasured, and engines it did not see in training produce more "inconclusive" answers. It is a signal, not forensic proof.

## How the audio gets there

Android does not hand call audio to third-party apps, so Aman tries three routes in order and tells you which one worked:

1. **Root recorder** — `su` plus an `app_process` helper that taps the far-end stream (`shizuku/RootFarEndCapture.kt`).
2. **Shizuku** — a user service (`shizuku/ShizukuAudioBridge.kt`) for phones where Shizuku is running but root is not available.
3. **Speakerphone plus microphone** — the fallback every phone can do, at the cost of quality. The Pyvo accuracy figures were measured on clean files, not on speaker-to-mic audio, so check this route in Test Lab first.

The active route is shown in the in-call screen and in Settings, so a silent recording is never reported as "protected".

## Screens

Keypad, Recents, Contacts, Active call, Voice enrolment, Mic test, Test Lab, Demo mode and Settings. The UI is Arabic by default with an English switch, and follows the system light/dark theme.

## Requirements

* Android 7.0 (API 24) or newer, target API 36.
* Root or Shizuku for far-end call audio. Without either, the app still runs with the speakerphone fallback.
* The Pyvo model file (see below). No API key and no network are needed.

## Build

**Model.** Pyvo 1.7 (https://huggingface.co/hamza-talal/pyvo-v1.7) is already in `app/src/main/assets/models/`: `pyvo17_fp16.onnx` is tried first, and `pyvo17.onnx` + `pyvo17.onnx.data` (float32) is the automatic fallback if the fp16 file fails to load.

The Pyvo licence terms and the ArA-DF data licence must be checked before any commercial use.

**CI.** Every push to `main` (or a manual run of the `Build Aman APK` workflow) builds `app-debug.apk` on GitHub Actions and publishes it as a prerelease tagged `aman-debug-build-<n>`. The workflow warns if no Pyvo model is in the assets folder.

**Locally.** Open the project in Android Studio (JDK 17, Android SDK 36) or run:

```
gradle :app:assembleDebug
```

## Checking the Kotlin port

`scripts/pyvo_reference/pyvo_parity.py` runs the reference Pyvo code (copied next to it) on a clip and prints the gate numbers, the first log-mel values and the score for the last 64,600 samples. Play the same clip in Demo mode and compare. Do this once after changing anything in `ml/PyvoDetector.kt`.

## Project layout

```text
app/src/main/java/com/example/
  audio/       capture, FFT, feature extraction
  data/        Room database, settings, contacts, test-clip storage
  ml/          Pyvo detector (gate, log-mel, ONNX), speaker verifier, denoiser
  pipeline/    per-call state machine that combines the signals
  service/     InCallService, foreground protection service, call pill
  shizuku/     root and Shizuku far-end capture
  ui/          Compose screens, components, theme, strings (ar/en)
  viewmodel/   state holder for the call UI
scripts/       Pyvo parity check (Python reference vs Kotlin port)
```

## Privacy

Voiceprints, call records and test clips stay on the phone. Call audio is analysed on the device and is not sent anywhere.

## Status

Debug builds for testing on a real phone. Not published on Google Play, and the release signing configuration is a placeholder until there is a real upload key.
