# Security notes

## Current prototype boundaries

This is an experimental learning project, not a reviewed secure messenger. Do not send sensitive, financial, medical, or safety-critical information through it.

- Private identity keys are encrypted locally with a passphrase-derived key (scrypt + XSalsa20-Poly1305 via PyNaCl SecretBox).
- Message payloads use authenticated public-key encryption (Curve25519 Box) and Ed25519 signatures.
- Fingerprints combine both public identity keys. Users must compare fingerprints over an independent trusted channel; a first-contact key fetched only from this server is not authenticated.
- The relay authenticates accounts, verifies sender signatures, and forwards ciphertext only.
- The relay currently has no offline queue; messages to offline recipients are not delivered.

## Important missing protections

No Signal Double Ratchet or equivalent ratchet is implemented. Consequently this version does not provide per-message forward secrecy or post-compromise security. There is no audited key transparency, group encryption, multi-device support, attachment protocol, secure deletion guarantee, or independent audit. Static-key compromise can expose messages encrypted to the compromised key. Account recovery and key rotation are not implemented.

## Deployment requirements before real use

1. Use HTTPS/WSS only and a managed persistent database with encrypted backups.
2. Keep `JWT_SECRET` out of source control and rotate it if exposed.
3. Add rate limiting, abuse controls, monitoring, and dependency updates.
4. Verify contact fingerprints out-of-band and reject unexpected key changes.
5. Commission an independent security review and use a mature audited protocol (preferably Signal Protocol) before describing this as high-security or using it for confidential conversations.

Report security issues privately to the repository owner; do not publish exploit details for an unpatched live deployment.
