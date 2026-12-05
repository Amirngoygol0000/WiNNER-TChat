# WiNNER TChat Android source

Early native Android client source. No APK is generated or published by this repository update.

## Open and build from source

1. Open android/ in Android Studio with JDK 17 and Android SDK Platform 35.
2. Let Gradle sync resolve dependencies.
3. Run the app on Android 8.0+.

The current development screen can join a LiveKit voice room when supplied with an HTTPS backend URL, a valid device bearer token, and a room ID. It requests microphone permission, obtains a short-lived LiveKit token from the backend, and provides mute and hang-up controls.

## Not yet a complete end-user messenger

Device registration, invite-code acceptance, automatic session setup, text chat UI, and public server configuration are not yet integrated in this Android screen. The phone host is local-only until a secure public endpoint is configured. See VOICE_STATUS.md for deployment requirements and limitations.

No APK is built, signed, or released as part of this source-only update.
