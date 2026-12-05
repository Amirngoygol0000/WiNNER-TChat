# Hosting the WiNNER TChat API on an Android phone (Termux)

This is an optional **local phone-host mode** for the existing FastAPI relay. It is not a complete public messenger deployment.

## One-command install

Inside Termux:

```bash
pkg install -y curl && curl -fsSL https://raw.githubusercontent.com/Amirngoygol0000/WiNNER-TChat/main/scripts/install-phone-host.sh | bash
```

Useful commands:

```bash
tchat-host status
tchat-host logs
tchat-host restart
tchat-host stop
```

The API binds to `127.0.0.1:8000` intentionally. Do not change it to `0.0.0.0` or expose port 8000 directly to the internet: this runner does not configure public TLS, firewalling, or a secure public tunnel.

## Optional startup after reboot

1. Install the official Termux:Boot add-on from the same trusted source as Termux.
2. Open Termux:Boot once so Android registers it.
3. In Termux run:

```bash
tchat-host enable-boot
```

4. In Android settings, allow Termux and Termux:Boot to run in the background and set battery use to unrestricted if the device offers that option. HyperOS may still stop background work; no phone can guarantee 24/7 uptime under all network, battery, thermal, and OS conditions.

## Important feature boundary

This runner starts only the FastAPI registration/invite/room/WebSocket relay on the phone. It does **not** make the API reachable to other people on the internet. A public HTTPS endpoint or a properly configured secure tunnel is still required. It also does **not** run the LiveKit media server: real-time voice needs a publicly reachable UDP media path (or a suitable managed voice service). A normal HTTP-only free shared host or HTTP tunnel is not enough for LiveKit UDP media.

The existing Android app is still a biometric UI scaffold, not a connected chat/voice client. The Termux client can use the existing text relay after a public server URL is available, but this phone-host script alone does not provide a ready-to-use invite-and-voice app.

Do not use this prototype for sensitive conversations: its cryptographic design has not been independently audited and does not implement a Signal-style Double Ratchet/forward secrecy.
