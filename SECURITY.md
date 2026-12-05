# Security notes

This repository is an early prototype, not an audited or production-ready messenger.

## No-account model
A client automatically enrolls a random device identity. The relay stores the device ID and public keys, not a human name, phone number, email, password, or biometric data. This is not equivalent to having no server-side identity.

## Invite codes
Codes are random, one-use, and expire after 10 minutes. They should be shared privately. Anyone who obtains an unused code may claim it first. Confirm the peer's cryptographic fingerprint through a separate trusted channel before sending private information.

## Message relay
The relay accepts ciphertext and verifies an Ed25519 signature from the enrolled device key. It routes messages only to online room members and does not persist messages. This does not itself provide end-to-end confidentiality: client-side encryption and a reviewed ratcheting protocol are still required.

## Biometrics
Android's biometric system should unlock a locally protected key through Android Keystore. Do not transmit fingerprints, biometric templates, or biometric authentication data to the relay. The current Android scaffold only demonstrates the prompt and does not yet gate a cryptographic key.

## Before public use
Add TLS/WSS, persistent managed storage, strict request and connection limits, abuse reporting/blocking, key rotation/revocation, multi-device recovery design, automated tests, dependency review, and an independent security audit. Never put JWT_SECRET in source control.
