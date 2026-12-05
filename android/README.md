# WiNNER TChat Android app

This is the native Android client project. It is an early development scaffold, not yet a complete messaging app.

## Build locally

1. Install Android Studio with Android SDK Platform 35 and a Java 17 runtime.
2. Open the `android/` directory in Android Studio.
3. Allow Gradle sync to finish and resolve the LiveKit Android SDK dependency.
4. Select the `app` run configuration and run it on an Android 8.0+ device or emulator.

For a command-line debug build, from the repository root run:

```powershell
gradle -p android assembleDebug
```

The APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`.

## Automated build

GitHub Actions runs an Android debug build when Android files change. Open the repository's **Actions → Android debug build** workflow. A successful run publishes the debug APK as an artifact for seven days. This is a development build, not a signed production release.

## Current Android functionality

- Native entry screen.
- Local AndroidX BiometricPrompt demonstration; biometric data stays on-device.
- LiveKit Android SDK dependency and a low-level `VoiceRoomSession` wrapper are present.

## Not implemented yet

- Device key generation, secure key storage, and server enrollment.
- Backend connection, invite creation/acceptance, and room list.
- Live text messaging and message synchronization.
- User-facing voice call flow, runtime microphone permission request, LiveKit token retrieval, mute/hang-up controls, and call notifications.
- Production-grade end-to-end encryption, abuse controls, and release signing.

See [VOICE_STATUS.md](VOICE_STATUS.md) for the exact voice prerequisites and limitations. The current app must not be treated as a finished or production-ready messenger.
