# WiNNER TChat

A no-phone/no-email messenger prototype with a native Android scaffold, a Termux CLI client, FastAPI relay, group invite codes, and self-hosted LiveKit voice rooms.

> Development prototype. Not production-ready or independently security-audited. Do not use for sensitive conversations.

## Termux quick install (once the repository is public)

Run inside Termux:

```bash
curl -fsSL https://raw.githubusercontent.com/Amirngoygol0000/WiNNER-TChat/main/scripts/install-termux.sh | bash
```

Then launch:

```bash
tchat
```

The first launch asks for the server URL and creates a device identity. A private invite code can be created and accepted from the menu. The installer uses Python, libsodium, PyNaCl, HTTPX, and websockets.

**Distribution note:** this repository is currently private. The one-command public installer will not work for other people until the owner deliberately makes the repository public or publishes the installer and client files in a separate public release location. Do not put access tokens in the install command.

## Included

- Automatic device enrollment using public keys; no phone, email, username, or password.
- Local encrypted identity file protected by a passphrase.
- One-time invite codes that expire after 10 minutes.
- Direct rooms and multi-member rooms (default maximum 16 devices).
- Per-recipient encrypted envelopes for group text relay.
- Signed ciphertext relay over WebSocket to online room members.
- Server-issued, room-scoped LiveKit tokens for private audio rooms.
- Docker Compose template for self-hosting FastAPI, LiveKit, and Caddy on a VM with public UDP support.
- SQLite persistence on a mounted volume for a single-node pilot.

## API

- `GET /health`
- `POST /v1/devices` — enroll public keys and receive a device token.
- `POST /v1/invites` — create a direct one-use invite.
- `POST /v1/invites/accept` — accept a direct or group invite.
- `POST /v1/rooms` — create a private group and its first invite code.
- `POST /v1/rooms/{room_id}/invites` — create another one-use invite for a group.
- `GET /v1/rooms` and `GET /v1/rooms/{room_id}/members` — list rooms/members.
- `POST /v1/rooms/{room_id}/voice-token` — issue a short-lived LiveKit token to a room member.
- `WS /v1/ws` — authenticate with a device token and relay per-recipient encrypted envelopes.

## Important limitations

- The Termux client is an early text-chat client; it is not a full Android app.
- The repository is private, so public users cannot yet fetch the one-command installer.
- No cloud VM, public DNS name, TLS endpoint, or LiveKit server has been provisioned.
- Text relay delivers only to online members; offline storage and push notifications are not implemented.
- Current cryptography is not a reviewed Signal-style protocol. There is no Double Ratchet, forward secrecy, post-compromise security, multi-device recovery, or independent audit.
- Voice token generation exists, but there is no Termux voice client and LiveKit media E2EE is not integrated.
- Biometrics are not used by the Termux client. The local identity uses a passphrase; no biometric template is uploaded.
- Basic abuse controls and robust rate limiting are not yet sufficient for a public launch.

## Self-hosted cloud deployment

See `deploy/ORACLE_FREE_VM.md`. A VM, DNS, firewall, TLS, backups, and secrets still require operator setup. Always-free resources are subject to provider eligibility, capacity, and terms.
