# WiNNER TChat

**A terminal-first internet messenger prototype for Termux.**

> Status: early development. This repository is a scaffold, not a production-ready secure messenger. Do not use it for sensitive or safety-critical conversations yet.

## Design

- Python + FastAPI WebSocket relay.
- Client-side encryption primitives using PyNaCl (Curve25519 `Box` + Ed25519 signatures).
- The relay is intended to forward ciphertext only; it must never receive plaintext or private keys.
- Users must compare identity fingerprints through a separate trusted channel before trusting a contact.
- No offline message queue in the first prototype.

## Security limitations

The initial crypto module uses long-term static identity keys. It does **not** implement the Signal Double Ratchet, forward secrecy per message, post-compromise security, multi-device sessions, or audited key transparency. A server-side database in a free hosting container may be ephemeral. This prototype is not suitable for real confidential communications until the protocol, storage, deployment, and implementation have undergone independent security review.

## Project layout

- `server/main.py` — authenticated API and online-only WebSocket relay.
- `client/crypto.py` — local identity encryption, fingerprints, signed encrypted envelopes.
- `client/main.py` — Termux-friendly identity management CLI.
- `SECURITY.md` — threat model and security notes.

## Local development

Use Python 3.11 or newer.

```bash
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env
```

Set a random `JWT_SECRET` in `.env`, then load it into your shell (or export it manually):

```bash
export JWT_SECRET="$(python -c 'import secrets; print(secrets.token_urlsafe(48))')"
uvicorn server.main:app --host 127.0.0.1 --port 8000
```

In another terminal:

```bash
python -m client.main init
python -m client.main fingerprint
```

The current client CLI manages local identity only. Network registration, login, contact verification UI, and interactive chat are planned next.

## Termux

```bash
pkg update && pkg upgrade
pkg install python git
 git clone https://github.com/Amirngoygol0000/WiNNER-TChat.git
cd WiNNER-TChat
pip install -r requirements.txt
python -m client.main init
```

## Deployment

The relay can run on a Python ASGI host. Before public deployment, configure a persistent database, HTTPS/WSS, a strong secret, backups, rate limits, monitoring, and abuse controls. Do not deploy the SQLite development configuration to an ephemeral free instance and assume accounts will persist.
