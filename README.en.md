# WiNNER TChat

**A terminal-first group and private messaging prototype with an administrator console.**

> **Prototype only.** This project is not independently security-audited or ready for public production use.

## Privacy model — read before joining

In administrator-visible mode, message text is sent to the server and stored in its database. Authorized administrators can inspect private and group conversation contents. This mode is **not end-to-end encrypted (E2EE)** and must not be described as confidential from the service operator. Users must explicitly accept this notice before completing enrollment.

## Terminal client

- Run from Termux or a desktop Python terminal.
- Unique display names for users.
- Private and group rooms with one-use invite codes.
- Live messaging with stored history.
- Admin console for users, rooms, messages, kick/ban controls, and an audit log.

### Termux install

~~~bash
pkg install -y curl && curl -fsSL https://raw.githubusercontent.com/Amirngoygol0000/WiNNER-TChat/main/scripts/install-termux.sh | bash
tchat
~~~

### Windows / Linux with Python

~~~bash
python -m pip install -r requirements-termux.txt
python -m client.termux
~~~

A reachable HTTPS server URL is required. Installing the client does not deploy a public server; the server must run separately on an always-on host.

## Administrator setup

Choose option `7` in the terminal client. The initial administrator claims access once using `ADMIN_BOOTSTRAP_TOKEN`, configured only in the trusted server environment. See [ADMIN-MODE.md](docs/ADMIN-MODE.md). Never publish or share the bootstrap token.

## Current limitations

- The terminal client now uses a plaintext message protocol so the server can moderate message contents. Previous encrypted clients, including the Android source client, are incompatible with this server version.
- Online presence is process-local; run a single server worker for this MVP. Multi-worker deployment needs shared presence/pub-sub.
- There is no automatic message-retention policy. Messages hidden from ordinary history may remain in the database and backups.
- Rate limits, user reporting, offline queues, push notifications, and complete voice calling are not finished.
- Review data retention, backup security, administrator access, and incident response before public launch.

## Documentation

- [Administrator-visible mode](docs/ADMIN-MODE.md)
- [Security status](SECURITY.md)
- [Linux deployment template](deploy/ORACLE_FREE_VM.md)
