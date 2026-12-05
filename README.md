# WiNNER TChat

**A no-account internet messenger project with a native Android client and a Python/Termux development core.**

> Status: early development scaffold. This repository is not a production-ready secure messenger. Do not use it for sensitive conversations.

## Product direction

- No email, phone number, or password-based sign-up.
- Create a random cryptographic identity locally on first launch.
- Let users connect using short-lived invite codes.
- Use Android's system biometric/device-credential prompt locally to unlock private identity material. Biometric data must never leave the device.
- Use a cloud-hosted relay for internet connectivity; Termux is a development/admin environment, not a required always-on server on the owner's phone.
- Encrypt messages end-to-end on clients; the relay should only route ciphertext.

## Repository layout

- `android/` — native Android app scaffold and local biometric prompt.
- `server/` — early FastAPI WebSocket relay prototype; not yet compatible with the new no-account invite flow.
- `client/` — early Python cryptographic identity prototype and Termux CLI.
- `SECURITY.md` — threat model and current limitations.

## Android app

Open the `android/` directory in Android Studio and sync Gradle. See [android/README.md](android/README.md).

The Android app currently demonstrates only the native entry screen and biometric prompt. It does not yet create messaging identities, resolve invite codes, or send messages.

## Termux development setup

```bash
pkg update -y && pkg install python git -y
git clone https://github.com/Amirngoygol0000/WiNNER-TChat.git
cd WiNNER-TChat
pip install -r requirements.txt
```

The Python CLI and relay remain prototypes; the old account/password API has not yet been replaced by the no-account invite-code protocol.

## Security limitations

The current Python crypto uses static long-term identity keys and does not implement the Signal Double Ratchet, per-message forward secrecy, post-compromise security, multi-device sessions, key transparency, or an audited protocol. The new Android scaffold does not yet protect messaging keys with Android Keystore. The relay deployment, persistent storage, rate limiting, abuse controls, and security review are also incomplete.

A fingerprint prompt is not a bot detector. Use server-side rate limits, invite abuse controls, proof-of-work or privacy-preserving challenges where appropriate, and anomaly detection without collecting biometric data.
