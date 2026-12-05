# Android voice and chat status

This directory contains source code only. No APK is built or published by the source-check workflow.

## Current source flow

- Device identity is generated locally with X25519 and Ed25519 keys.
- Private keys and the device bearer token are encrypted at rest with an Android Keystore AES-GCM key.
- The app can enroll a device against an HTTPS API endpoint.
- A user can create a room and share its short-lived invite code, or join with a code.
- The chat screen connects to the backend WebSocket and sends recipient-specific NaCl Box ciphertexts.
- Ed25519 signatures are checked against the room-membership key list before received messages are decrypted.
- The voice screen requests a short-lived LiveKit participant token from the backend; API key/secret remain server-side.
- Voice networking offers an automatic ICE mode (UDP and TCP candidates enabled) and an optional relay-only diagnostic mode.

## Voice network behavior

- Automatic mode is the recommended default. WebRTC gathers the ICE candidates provided by the network and media server; UDP is generally preferred, while TCP candidates remain enabled. Actual path selection is negotiated at runtime and cannot be guaranteed by the app.
- If automatic connection fails, the client makes one additional attempt using relay-only ICE. This retry succeeds only when the media service supplies reachable TURN candidates; it does not create or provide a TURN service.
- Relay-only mode restricts ICE to relay candidates. It requires a TURN service to be configured and reachable on the media server. It does not force TURN/TLS specifically; the TURN URLs and transports supplied by the server determine whether UDP or TLS relaying is available.
- An automatic-to-relay retry is attempted once after an automatic connection error. Authentication errors and unreachable signaling endpoints may also trigger this extra attempt; the retry is bounded and does not loop.
- The Android SDK does not expose a simple TCP-only switch through `ConnectOptions`. Therefore this source does not claim to force TCP or guarantee that a given Iranian mobile/VPN route will work.
- For restrictive networks, a production deployment needs a reachable media service with correctly configured TURN/TLS on TCP 443 and a real two-device test on Rightel, both with and without VPN.

## Important limits

- The Android source has not yet passed a successful CI compile or a real-device test.
- The phone-host API currently binds to localhost only. It is not a public HTTPS/WSS endpoint.
- A separate reachable LiveKit media service and its credentials are required for real voice calls. The repository's deployment template is not deployed.
- Text delivery is live-only: there is no durable message history, offline queue, or push notification support yet.
- The current static-key Box design is not a Signal protocol and has no Double Ratchet, forward secrecy, or post-compromise security. It has not had an independent security audit.
- Background voice service, reconnect UX, account/device recovery, and robust key verification are not implemented.

Do not use this prototype for sensitive communications until the protocol and implementation receive independent security review.
