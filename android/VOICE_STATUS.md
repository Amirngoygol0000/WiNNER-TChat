# Android voice and chat status

This directory contains source code only. No APK is built or published by this project workflow.

## Current source flow

- Device identity is generated locally with X25519 and Ed25519 keys.
- Private keys and the device bearer token are encrypted at rest with an Android Keystore AES-GCM key.
- The app can enroll a device against an HTTPS API endpoint.
- A user can create a room and share its short-lived invite code, or join with a code.
- The chat screen connects to the backend WebSocket and sends recipient-specific NaCl Box ciphertexts.
- Ed25519 signatures are checked against the room membership key list before decrypting received messages.
- The voice screen requests a short-lived LiveKit participant token from the backend and connects with the LiveKit Android SDK.

## Important limits

- The Android source has not yet passed a successful CI compile or a real-device test.
- The phone-host API currently binds to localhost only. It is not a public HTTPS/WSS endpoint.
- A separate reachable LiveKit media service and its credentials are required for real voice calls.
- Text delivery is live-only: there is no durable message history, offline queue, or push notification support yet.
- The current static-key Box design is not a Signal protocol and has no Double Ratchet, forward secrecy, or post-compromise security. The implementation has not had an independent security audit.
- The chat screen refreshes room membership when sending or receiving. A member must be online to receive a message in this prototype.
- Background voice service, reconnect UX, account/device recovery, and robust key verification are not implemented.

Do not use this prototype for sensitive communications until the protocol and implementation receive independent security review.
