# WiNNER TChat

A no-phone/no-email messenger prototype with a Termux CLI client, FastAPI relay, group invite codes, and a self-hosted LiveKit voice-service template.

> **Prototype only.** This project is not production-ready or independently security-audited. Do not use it for sensitive conversations.

## Termux quick install

Run inside Termux:

```bash
curl -fsSL https://raw.githubusercontent.com/Amirngoygol0000/WiNNER-TChat/main/scripts/install-termux.sh | bash
```

Then start the client:

```bash
tchat
```

The first launch asks for the server URL and creates a device identity. A private invite code can be created and accepted from the menu. The installer uses Python, libsodium, PyNaCl, HTTPX, and websockets.

## What is included

- Device enrollment with public keys; no phone number, email, username, or account password.
- Local identity encrypted with a passphrase.
- One-use invite codes with a 10-minute expiry.
- Direct and group rooms (default maximum 16 devices).
- Per-recipient encrypted message envelopes and signed WebSocket relay.
- Server-issued, room-scoped LiveKit token endpoint.
- Docker Compose template for a single-node API + LiveKit + Caddy deployment.
- Automated backend tests and Android debug-build workflow.

## Important limitations

- The Termux client is an early prototype. It is not a full Android app.
- No public cloud VM, DNS name, TLS endpoint, or LiveKit server has been provisioned by this repository.
- Text relay only delivers to online members; offline storage and push notifications are not implemented.
- The current cryptography is not a reviewed Signal-style protocol. It has no Double Ratchet, forward secrecy, post-compromise security, robust key verification/recovery, or independent audit. Do not describe it as production-grade end-to-end encryption.
- Voice token generation exists, but no Termux voice client or media end-to-end encryption/key management is implemented.
- The Termux client does not use biometrics; the local identity is passphrase-protected. No biometric data is uploaded.
- Public-launch abuse controls, rate limits, moderation, monitoring, and incident response remain incomplete.
- The Android project is an early UI/biometric demonstration, not a connected chat app; no release APK is promised by this repository.

## Self-hosting

See `deploy/ORACLE_FREE_VM.md`. Deployment requires an operator to provision a VM, DNS, firewall, TLS, backups, and unique secrets. Free-tier capacity and terms are controlled by the hosting provider.

## Security reporting

See [SECURITY.md](SECURITY.md). Please do not report private vulnerabilities in public issues.
