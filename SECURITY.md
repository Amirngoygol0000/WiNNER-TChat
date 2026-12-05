# Security status

This repository is a development prototype, not an audited secure messenger. Do not use it for sensitive conversations or treat it as production-ready.

## Identity and privacy
- A device enrolls a random device ID and public keys; no phone/email/password is required.
- The server stores device identifiers and public keys. This is pseudonymous device identity, not zero server-side identity.
- Android biometrics must remain local and may only unlock a local key. Never upload biometric templates or authentication results.

## Text and voice
- WebSocket messages are signed and relayed to room members. Signatures provide authenticity/integrity, not confidentiality.
- Do not claim end-to-end encryption until a reviewed ratcheting protocol, authenticated key verification, key rotation/revocation, and recovery design are implemented and independently audited.
- LiveKit access tokens are short-lived and room-scoped. The current integration does not configure media E2EE or distribute media keys; voice must not be marketed as end-to-end encrypted.

## Deployment
- Keep `JWT_SECRET`, LiveKit API key, and LiveKit API secret out of source control.
- Use HTTPS/WSS with valid TLS certificates.
- Use a persistent disk for SQLite and back it up. Run one API instance only with SQLite.
- Expose only required ports. WebRTC requires UDP media ports; configure cloud and host firewalls consistently.
- Add rate limiting, invite abuse controls, revocation, monitoring, and an incident-response process before public launch.
