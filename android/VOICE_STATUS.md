# WiNNER TChat voice integration status

## Added in this commit

- Pinned the native LiveKit Android SDK dependency (`io.livekit:livekit-android:2.31.0`).
- Added the JitPack Maven repository required by the LiveKit Android SDK.
- Declared Android's `RECORD_AUDIO` permission.
- Added `VoiceRoomSession`, a small coroutine-based wrapper to join a LiveKit room, publish the microphone, mute/unmute, and disconnect.

## Still required before voice calls work for users

1. A reachable LiveKit Cloud project or a public UDP-capable self-hosted LiveKit server. The phone-host API currently listens on `127.0.0.1:8000` and is not public.
2. Configure `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET`, and `LIVEKIT_PUBLIC_URL` only on the backend host. Never embed the API secret in the Android app or public repository.
3. Expose the backend safely over HTTPS/WSS so the app can request `/v1/rooms/{room_id}/voice-token` using its device bearer token.
4. Add the Android UI flow for microphone permission, room selection/invite acceptance, token retrieval, call status, mute, and hang-up.
5. Build and test on at least two physical Android devices and different networks, including microphone permission denial, reconnect, and call teardown.
6. Configure background-call foreground-service behavior and notification controls before supporting calls while the app is backgrounded.

## Important limitations

This commit is an integration foundation, not a finished voice-chat feature. The current Android app does not yet enroll devices, accept invite codes, request LiveKit tokens, or expose call controls. The local phone-host mode does not start a LiveKit media server and cannot accept public callers. Do not distribute this build as a working messenger yet.

LiveKit's Android SDK requires runtime microphone permission. The Android app must request it immediately before a user starts a voice session. The backend must mint short-lived participant tokens after verifying room membership.
