# WiNNER TChat

A no-phone/no-email messenger prototype with a native Android client, FastAPI relay, group invite codes, and self-hosted LiveKit voice rooms.

> Development build. Not production-ready or independently security-audited. Do not use for sensitive conversations yet.

## Included in this iteration

- Automatic device enrollment using public keys; no phone, email, username, or password.
- One-time invite codes that expire after 10 minutes.
- Direct rooms and multi-member rooms (default maximum 16 devices).
- Signed ciphertext relay over WebSocket to online room members.
- Server-issued, room-scoped LiveKit tokens for private audio rooms.
- Docker Compose template for self-hosting FastAPI, LiveKit, and Caddy on a VM with public UDP support.
- SQLite persistence on a mounted volume for a single-node pilot.

## API

- `GET /health`
- `POST /v1/devices` — enroll public keys and receive a device token.
- `POST /v1/invites` — create a direct one-use invite.
- `POST /v1/invites/accept` — accept a direct or group invite.
- `POST /v1/rooms` — create a private group and its first invite code. JSON: `{"name":"Room name"}`.
- `POST /v1/rooms/{room_id}/invites` — create another one-use invite for a group.
- `GET /v1/rooms` and `GET /v1/rooms/{room_id}/members` — list rooms/members.
- `POST /v1/rooms/{room_id}/voice-token` — issue a short-lived LiveKit token to a room member.
- `WS /v1/ws` — authenticate with `{"token":"..."}` and relay signed ciphertext.

## Run backend locally

```bash
python -m venv .venv
# activate the environment, then:
pip install -r requirements.txt
cp .env.example .env
# Set a random JWT_SECRET (at least 32 chars) and LiveKit values.
uvicorn server.main:app --host 127.0.0.1 --port 8000
```

## Self-hosted cloud deployment

See [`deploy/ORACLE_FREE_VM.md`](deploy/ORACLE_FREE_VM.md) and `docker-compose.yml`. Oracle Cloud Always Free is one possible VM target, subject to current eligibility, capacity, and terms. This repository does not create a cloud account or VM. Public UDP ports are needed for reliable WebRTC; a sleeping HTTP-only free host is not sufficient for LiveKit.

## Important limitations — read before use

- The Android screen is still a prototype and is not yet wired to the complete API or LiveKit. No installable APK is included yet.
- Text relay only delivers to currently connected members; offline message storage, push notifications, search, attachments, and read receipts are not implemented.
- The current client-side cryptography is not a reviewed Signal-style protocol. There is no Double Ratchet, forward secrecy, post-compromise security, multi-device recovery, or independent audit. A signature proves origin/integrity; it does not encrypt plaintext by itself.
- Voice tokens are room-scoped, but LiveKit media E2EE and its key distribution are not yet integrated. Do not describe voice as end-to-end encrypted.
- The compose file is a self-hosting template. DNS, provider VM, cloud firewall, secrets, TLS, backups, and real-device tests still need operator setup.
- Basic abuse controls and robust rate limiting are not yet sufficient for a public launch.
- Biometric verification is local-only. Biometric templates are never sent to the server and biometrics are not an anti-bot fingerprint.

## License

See repository license information before redistribution.
