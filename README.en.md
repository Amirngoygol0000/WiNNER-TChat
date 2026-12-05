# WiNNER TChat

**Language:** [فارسی](README.md) | English

A no-phone/no-email messenger prototype with a Termux phone-host option, FastAPI relay, device identity, group invite codes, and an Android voice/chat source project.

> **Prototype only.** This project is not production-ready or independently security-audited. Do not use it for sensitive conversations.

## 🇮🇷 Intended community

WiNNER TChat is being developed with the Iranian user community and connectivity conditions in Iran as its primary focus. The goal is a simple flow: install the app, enter an invite code, and join a room.

This describes the project's intended audience. The current version does **not** technically geofence users by country or IP address; VPNs and network routing can change apparent location.

## Included in source

- Device enrollment without a phone number, email address, or account password.
- Android Keystore protection for local private keys and device token.
- One-use invite codes with a 10-minute expiry.
- Direct and group rooms (default maximum 16 devices).
- Recipient-specific encrypted message envelopes over WebSocket.
- Quick emoji sticker strip in the Android chat screen; an image sticker pack is not included yet.
- Initial LiveKit voice connection flow in Android source; requires a reachable media server and suitable network configuration.
- Termux script for running the API host on an Android phone.

## Phone-host quick install

Run inside Termux:

~~~bash
pkg install -y curl && curl -fsSL https://raw.githubusercontent.com/Amirngoygol0000/WiNNER-TChat/main/scripts/install-phone-host.sh | bash
~~~

Check status:

~~~bash
tchat-host status
~~~

The API binds to 127.0.0.1:8000. This alone does not make the API reachable to friends over the public internet. Do not expose port 8000 directly.

## Current limitations

- Android chat/invite/voice source still needs a successful compile and real multi-device tests.
- No public HTTPS/WSS endpoint or stable internet gateway for the phone host is configured in this repository.
- No public LiveKit or TURN media server is deployed; internet voice calls are not guaranteed across networks.
- Messages are delivered only to online members. Durable history, offline queue, and push notifications are not complete.
- The current cryptography is not a reviewed Signal protocol. It lacks Double Ratchet, forward secrecy, post-compromise security, and independent audit.
- Abuse controls, rate limits, reporting, and incident response are incomplete.
- Image stickers, image sending, and file sharing are not yet verified features.

## Development roadmap

1. Stabilize the phone host and background execution.
2. Design a secure, reachable HTTPS/WSS gateway for users in Iran without requiring them to install a second tool.
3. Complete messaging, persistence, and message recovery.
4. Complete WebRTC voice and TURN fallback, then test across multiple carriers.
5. Add an image sticker pack and in-app reactions after the client is stable.
6. Build and publish an APK only after successful compilation and real-device testing.

## Documentation

- [Phone hosting with Termux](PHONE_HOST_TERMUX.md)
- [Android client guide](android/README.md)
- [Chat and voice technical status](android/VOICE_STATUS.md)
- [Security status](SECURITY.md)
- [Linux deployment template](deploy/ORACLE_FREE_VM.md)

## Security

See [SECURITY.md](SECURITY.md) for private vulnerability reporting. Do not post private vulnerability details in public issues.
