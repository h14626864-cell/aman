# أمان — Aman

Aman is an Android phone app that listens to the far end of a call and warns you when the voice on the other side sounds generated rather than human. It replaces the dialer, so the warning appears during the call itself, not after the money is gone.

تطبيق أندرويد بيحلّل صوت الطرف التاني أثناء المكالمة وينبّهك لو الصوت شبه صوت متولّد بالذكاء الاصطناعي. التطبيق بديل لبرنامج الاتصال، فالتحذير بيظهر جوه المكالمة نفسها.

## What it does

- **Live anti-spoofing.** The far-end audio is fed to a bundled AASIST-L model (ONNX Runtime, on device) in 64,600-sample windows, and the last six windows are averaged into a rolling score so a single noisy second does not raise an alarm.
- **Voiceprint check.** You can enrol the voices you trust (family members, for example) by reading a few sentences. Those prints stay in a local Room database and are matched on the phone.
- **Server-side analysis.** While the call runs, the same audio can be streamed over a WebSocket to Modulate's models, which return a synthetic-speech score for the live stream. This is opt-in in Settings, because call audio leaves the device.
- **Calibration.** Test Lab plays a set of known real and known generated clips and tunes the detection threshold to your phone's speaker and microphone.
- **Call warnings.** Risky calls get a banner, a vibration and a line in the call log. Recent calls keep the score and the reason next to each number.

## How the audio gets there

Android does not hand call audio to third-party apps, so Aman tries three routes in order and tells you which one worked:

1. **Root recorder** — `su` plus an `app_process` helper that taps the far-end stream (`shizuku/RootFarEndCapture.kt`).
2. **Shizuku** — a user service (`shizuku/ShizukuAudioBridge.kt`) for phones where Shizuku is running but root is not available.
3. **Speakerphone plus microphone** — the fallback every phone can do, at the cost of quality.

The active route is shown in the in-call screen and in Settings, so a silent recording is never reported as "protected".

## Screens

Keypad, Recents, Contacts, Active call, Voice enrolment, Mic test, Test Lab, Demo mode and Settings. The UI is Arabic by default with an English switch, and follows the system light/dark theme.

## Requirements

- Android 7.0 (API 24) or newer, target API 36.
- Root or Shizuku for far-end call audio. Without either, the app still runs with the speakerphone fallback.
- A Modulate API key for the live server-side analysis (see below). Everything on-device works without it.

## Build

**CI.** Every push to `main` (or a manual run of the `Build Aman APK` workflow) builds `app-debug.apk` on GitHub Actions and publishes it as a prerelease tagged `aman-debug-build-<n>`. The APK is attached to the release and also uploaded as a workflow artifact.

**Locally.** Open the project in Android Studio (JDK 17, Android SDK 36) or run:

```bash
gradle :app:assembleDebug
```

The anti-spoof model ships as four base64 parts under `app/src/main/assets/models/`. Both Gradle and the CI workflow decode them into `antispoof.onnx` before the build, so the model is inside the APK.

## Configuration

`MODULATE_API_KEY` is read from `.env` at build time and written into `BuildConfig` (`app/build.gradle.kts`). `.env.example` lists the three keys:

```text
MODULATE_API_KEY=      # key from platform.modulate.ai
MODULATE_PROXY_URL=    # optional wss:// endpoint of server/modulate-proxy.js
MODULATE_PROXY_TOKEN=  # token that proxy expects
```

`server/modulate-proxy.js` is a small WebSocket relay that keeps the real key on a server instead of inside the APK. Anything shipped to other people should use it: a key compiled into an APK can be extracted from the APK. See `MODULATE_SETUP.md` for the full setup in Arabic.

## Project layout

```text
app/src/main/java/com/example/
  ai/          Modulate WebSocket client and its result types
  audio/       capture, FFT, feature extraction
  data/        Room database, settings, contacts, test-clip storage
  ml/          AASIST-L ONNX detector, speaker verifier, denoiser
  pipeline/    per-call state machine that combines the signals
  service/     InCallService, foreground protection service, call pill
  shizuku/     root and Shizuku far-end capture
  ui/          Compose screens, components, theme, strings (ar/en)
  viewmodel/   state holder for the call UI
server/        optional Modulate proxy
scripts/       model export and detector evaluation helpers
```

## Privacy

Voiceprints, call records and test clips stay on the phone. Audio is only sent to Modulate when the consent switch in Settings is on, and the in-call screen shows when streaming is active. Nothing is uploaded anywhere else.

## Status

Debug builds for testing on a real phone. Not published on Google Play, and the release signing configuration is a placeholder until there is a real upload key.
