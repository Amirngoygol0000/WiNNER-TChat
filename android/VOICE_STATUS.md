# WiNNER TChat Android status

## Implemented in source

- Accountless device enrollment: Android generates X25519 and Ed25519 key pairs locally; only public keys are sent to the API.
- Private keys and the bearer token are stored encrypted with an AES-GCM key held by Android Keystore.
- Create a room and generate an eight-character, single-use, ten-minute invite code; the code is copied to the clipboard.
- Join a room by entering an invite code; the returned room ID is filled automatically.
- Request a short-lived LiveKit token from the backend and join the voice room; microphone mute and hang-up controls are present.
- CI is source-only and runs `compileDebugKotlin`; it does not assemble, upload, or publish an APK.

## Not yet complete / required before real users

- The Android UI does not yet implement encrypted text messaging, message history, contacts, push notifications, or background-call foreground service behavior.
- The backend must be reachable over HTTPS/WSS from every participant. The current phone-host script binds to 127.0.0.1:8000 and is local-only.
- Configure a reachable LiveKit service and backend variables `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET`, and `LIVEKIT_PUBLIC_URL`. The phone-host script does not host LiveKit media.
- Run the Android source compile check and test on two physical devices across different networks before treating this as usable.
- Add reconnect/network transition handling, room list and membership management, and abuse/rate limiting.
- Cryptographic design has not undergone independent review and is not a Signal-style ratcheting protocol. Do not market it as audited or production-grade end-to-end encryption.

No APK is built or released by this repository workflow.
