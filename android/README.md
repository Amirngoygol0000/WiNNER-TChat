# WiNNER TChat Android app (scaffold)

This is the native Android UI direction selected for the project. It is an early scaffold, not a working messenger.

## Open in Android Studio

Open the `android/` directory as a project and let Gradle sync. The project uses Android Gradle Plugin 8.7.3, Kotlin 2.0.21, compile SDK 35, and minimum Android API 26.

## Current state

- Minimal native Android entry screen.
- Local AndroidX BiometricPrompt flow using strong biometrics or device credential.
- No fingerprint image/template or biometric secret is sent to any server.
- Internet permission is declared; cleartext HTTP is disabled.

## Not implemented yet

- Device-generated messaging identity and Android Keystore-backed private-key protection.
- Invite-code creation and resolution.
- Authenticated WebSocket connection to the cloud relay.
- End-to-end encrypted live chat and contact verification UI.
- Anti-abuse controls. Biometrics are a local device-unlock signal, not remote proof that a human is not a bot.
- Production security review, automated tests, and signed release build.

The Python/Termux code is still an early prototype. Do not treat either project as production-ready or use it for sensitive conversations.
