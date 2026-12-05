# WiNNER TChat

No-account messenger project: native Android client, Python relay, and Termux development workflow.

> Early prototype only. Not production-ready. Do not use for sensitive conversations.

## Architecture

- Android client is the intended user-facing app.
- The Python FastAPI service is a cloud relay; Termux is for development/admin, not an always-on host requirement.
- No email, phone number, username, or password is requested. First launch silently enrolls a device public key and receives a random device ID/token. This is automatic device enrollment, not anonymous access without any server-side identity.
- A one-time invite code expires after 10 minutes and creates a two-device room.
- Relay forwards signed ciphertext only. It does not store offline messages.
- Device biometrics are local unlock only; biometric templates are never uploaded.

## Current backend API (prototype)

- `GET /health`
- `POST /v1/devices` — enroll device public keys, returns device ID and bearer token.
- `POST /v1/invites` — create a one-use, 10-minute invite code.
- `POST /v1/invites/accept` — redeem invite and create a room.
- `GET /v1/rooms` — list rooms and peer public keys.
- `WS /v1/ws` — send an initial JSON frame `{"token":"..."}`, then relay signed ciphertext packets.

WebSocket message packet:
```json
{"type":"message","room_id":"ROOM_ID","ciphertext":"HEX_CIPHERTEXT","signature":"HEX_ED25519_SIGNATURE"}
```
The signature is over the ASCII string `room_id:ciphertext_lowercase`. The server verifies it against the enrolled signing public key before forwarding. The server does not encrypt or decrypt message content.

## Run locally / in Termux

```bash
pkg update -y && pkg install python git -y
git clone https://github.com/Amirngoygol0000/WiNNER-TChat.git
cd WiNNER-TChat
pip install -r requirements.txt
export JWT_SECRET="$(python -c 'import secrets; print(secrets.token_hex(32))')"
uvicorn server.main:app --host 127.0.0.1 --port 8000
``

For cloud deployment, configure `JWT_SECRET` (at least 32 random characters) and `DATABASE_PATH` on a persistent disk. Use HTTPS/WSS at the public edge. Do not expose a development server directly.

## Important limitations

- The Android UI is not yet wired to these endpoints.
- The current invite flow is one-time pairing, not public username discovery.
- This prototype has no offline delivery, push notifications, group chat, device recovery, key transparency, or abuse-report workflow.
- Static-key public-key encryption is not a reviewed secure-messaging protocol. There is no Signal Double Ratchet, forward secrecy, or post-compromise security.
- Basic API hardening, robust rate limits, automated integration tests, security review, and production operations remain outstanding.
- A fingerprint prompt is not a bot detector. Use rate limits and abuse controls; never collect biometric data.
