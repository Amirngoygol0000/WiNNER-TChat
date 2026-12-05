# WiNNER TChat voice client status

## Source implementation in this revision

- Android screen accepts the HTTPS API base URL, a device bearer token, and a room ID.
- It requests microphone permission at call time.
- It requests a short-lived LiveKit participant token from POST /v1/rooms/{room_id}/voice-token.
- It joins the returned LiveKit room, supports microphone mute/unmute, and disconnects.
- LiveKit API credentials remain on the backend; they are never embedded in the Android source.
- Android CI is source-only: it runs Kotlin compilation and does not assemble, upload, or publish an APK.

## Current limitations

This is a source-code integration step, not a finished consumer app and not a generated APK. The app still does not create/register device identities or accept invite codes in its UI. Until those accountless enrollment and invite flows are integrated, a user needs an already-enrolled device bearer token and room ID. The phone-host server is currently bound to 127.0.0.1:8000, so remote users cannot reach it until a secure public HTTPS/WSS endpoint is configured.

The backend must be configured with LIVEKIT_API_KEY, LIVEKIT_API_SECRET, and LIVEKIT_PUBLIC_URL. Use a reachable LiveKit Cloud project or a UDP-capable self-hosted media server. The phone-host script does not install or run the LiveKit media server.

Before distributing:
1. Run the source-only Kotlin compile check and resolve any errors.
2. Test a call between two physical devices on different networks.
3. Add local device-key generation, device enrollment, and invite-code acceptance to the Android UI.
4. Add foreground service/ongoing notification behavior for background calls.
5. Add reconnect handling, network transitions, and permission-denied UX.
6. Review authentication, rate limiting, and cryptographic design; current relay encryption is not a reviewed Signal-style protocol.

Do not publish this development client as production-ready. No APK is built or released by this repository workflow.
