# KidGuard Voice

**KidGuard Voice** is a voice-first screen-time guardian prototype for shared family phones in India (children aged 6–13), supporting English (`en-IN`), हिन्दी (`hi-IN`), తెలుగు (`te-IN`), and code-switched Hinglish/Tenglish speech.

No backend, no LLM, no API keys, and no external network calls except the optional embedded YouTube player (`youtube-nocookie.com`). Everything runs locally on device.

---

## Core Design & Terminology

- **Session timer**: how long the child may use the phone before blur begins (`10–90` min, default `30`).
- **Break length**: how long the locked break lasts (`5 / 10 / 15 / 20` min).
- **Extension**: extra time added when the parent approves **Continue** (default `20` min, capped at `2`).
- **Gradual blur**: at session end, the screen blurs smoothly from `0px` to `20px` over `60` seconds while speaking gently to Aarav and asking the parent aloud in the parent's last-used language.

---

## Quick Start (Web Demo in Docker)

```bash
docker compose up --build
```

Open **http://localhost:3000** in Chrome or Edge. No `.env` file or secret keys are required (`.env.example` contains only `PORT=3000`). The web demo is also installable as a PWA on Android.

---

## Judge Demo Walkthrough (6 Steps)

1. **Create Parent PIN**: Enter any 4-digit PIN (e.g. `1234`, stored locally as a SHA-256 hash) and save.
2. **Switch Demo Speed to 60x**: Open **Settings** (or the desktop Demo panel) and tap `60x` (`60s` blur completes in ~`4s`).
3. **Start Child Session**: On **Parent**, set the **Session timer** (e.g. `30m`), choose **Break length**, and tap **Start session and hand phone to Aarav**. Tap **Fast-forward 10 min** on the **Child** tab to reach `00:00`.
4. **Watch Gradual Blur & Voice-Only Child Lock**: The screen blurs smoothly `0 -> 20px` while KidGuard speaks gently and asks *"Continue or break?"* Notice the Child screen and Android overlay ignore touch and do not show **Continue**, **Break**, or **Stop & Unlock** buttons — only the parent can respond via voice (or via the Parent tab / PIN fallback if microphone is unavailable).
5. **Test Second Approval, Break & PIN Unlock**:
   - Say or approve on Parent **Continue** (then specify minutes, default `20m`), watch blur reverse smoothly, and expire again to trigger **Continue / Break / Stop** (max 2 extensions).
   - Choosing **Break** starts the full-blur countdown ring (which clears slowly when Break finishes); choosing **Stop & Unlock** requires the 4-digit PIN pad (3 wrong tries lock for 30s; PIN is required to unlock, restart, or change settings after stopping).
6. **Test Noisy Input Fallback**: Enable **Simulate noisy input** (forces `0.4` confidence) and send any command twice to trigger the retry guidance and 4 tappable example commands.

---

## Native Android APK Build

The native Kotlin + Jetpack Compose project lives in `/android` (`minSdk 26`, `targetSdk 34`, AGP `8.5.2`, Kotlin `2.0.20`, Gradle `8.7` wrapper included):

```bash
cd android
./gradlew assembleDebug
```
On Windows PowerShell use `.\gradlew.bat assembleDebug`. Building from the command line requires **JDK 17** and the **Android SDK** (`ANDROID_HOME` set, or create `android/local.properties` with `sdk.dir=C:\\Users\\<you>\\AppData\\Local\\Android\\Sdk`). Opening `/android` in Android Studio configures `local.properties` automatically.

Verify and copy the APK to `downloads/`:
```bash
cd ..
./scripts/check-apk.sh android/app/build/outputs/apk/debug/app-debug.apk
cp android/app/build/outputs/apk/debug/app-debug.apk downloads/kidguard-voice.apk
```

Or open `/android` directly in Android Studio and select **Build -> Build APK(s)**.
Note: Docker serves the **Download Android APK** link only when a real `downloads/kidguard-voice.apk` binary exists; otherwise it displays `Build the APK with ./gradlew assembleDebug`.

---

## Limitations (Honest Scope)

- **Web PWA Sandbox**: In browser mode, PWA sandboxing cannot blur other Android apps (like the native YouTube app), so the Child tab simulates the shared-phone viewing screen inside the browser window. Use the native Android app for system-wide `SYSTEM_ALERT_WINDOW` overlay blur, voice-only approval over other apps, and `FLAG_BLUR_BEHIND` (API 31+; older Android versions use a dark scrim).
- **Speech & Voices**: Web `SpeechRecognition` works best in Chrome/Edge; unsupported browsers (Firefox, iOS browsers) and denied-mic states seamlessly fall back to the text command box on the Parent tab (or PIN verification on the Android overlay). Devices without an installed `te-IN` or `hi-IN` TTS voice show a clear notice while keeping large readable text on screen.
- **Voiceprint Check**: The local pitch / spectral-centroid check is **Experimental: not a security guarantee** and cannot defeat voice recordings or similar voices; the SHA-256 PIN is the real security lock.
- **Screen-Time Stats Scope**: Today's Activity tracks local screen-time usage (`3h` default demo seed) and breaks (`2` default demo seed) on-device.
