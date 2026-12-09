# Alternative deployment: Render

This is the non-Cloudflare deployment path for the existing FastAPI backend.

## Important before creating the service

- This Blueprint uses a **paid Render web-service plan** and a **persistent disk**. It is not a free permanent host. Do not deploy unless the account owner has reviewed the current price and explicitly agrees to the charge.
- A free Render web service has an ephemeral filesystem and cannot safely host this repository's SQLite database. The persistent disk is required because the current backend and admin panel both use SQLite.
- The service is configured as one instance. Do not scale it horizontally: SQLite on a single attached disk is not a shared multi-instance database.
- This deploys the current Python backend; it does not migrate it to Cloudflare D1 or add end-to-end encryption to stored messages.
- The public admin panel must be protected by the configured owner credentials. Never commit secrets or put them in the Android APK.

## Blueprint

The repository root contains `render.yaml`. Render can read it as a Blueprint and build the existing Dockerfile. The service uses the Frankfurt region, exposes `/health` for health checks, and mounts its persistent disk at `/data`.

## Required secret values

During initial Blueprint creation, Render asks for the variables marked `sync: false`:

- `ADMIN_PANEL_USERNAME`: a private admin username.
- `ADMIN_PANEL_PASSWORD_HASH`: an Argon2id hash, not the plain password. Generate it locally with the repository helper:
  ```bash
  python -m pip install -r requirements.txt
  python scripts/hash_admin_password.py
  ```
  Enter a unique password of at least 14 characters twice. Copy only the resulting hash into Render.
- `AI_CONFIG_ENCRYPTION_KEY`: exactly 64 hexadecimal characters (32 random bytes). Generate locally:
  ```bash
  python -c "import secrets; print(secrets.token_hex(32))"
  ```
- `OPENROUTER_API_KEY`: the user's OpenRouter key, entered only into Render's secret field.
- `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET`, `LIVEKIT_PUBLIC_URL`: optional for voice-room token issuance; leave unset until a LiveKit service is separately configured.

Render generates `JWT_SECRET` and `ADMIN_BOOTSTRAP_TOKEN`. The latter grants the first administrator claim; keep it private and remove it from the service environment after the initial claim has completed, following [ADMIN-MODE.md](./ADMIN-MODE.md).

## After deployment

1. Confirm the Render deploy is healthy and `https://<service>.onrender.com/health` returns JSON with `"status":"ok"`.
2. Save the service URL privately. It is the backend base URL the Android apps must use.
3. Complete the one-time administrator claim from a trusted device using the generated bootstrap token, then remove that token from the environment and redeploy.
4. Sign in at `https://<service>.onrender.com/admin` with the configured owner username and password.
5. Configure the Android app and admin app to use the HTTPS service URL. Until that is done, builds that default to `127.0.0.1:8000` will not reach this remote backend.
6. Test registration, profile, AI chat, admin login, settings, moderation, room messaging, and WebSocket behavior before inviting anyone.

## Current limitations

- This is a deployment blueprint, not a deployed service. It cannot create a Render account, accept billing terms, or enter private credentials on the user's behalf.
- The repository's current backend stores message content in SQLite. Admins with authorized access can inspect stored room messages; this is not end-to-end encryption.
- LiveKit voice calling requires a separately provisioned LiveKit server and valid credentials.
- The existing online-user registry is process-local. Keep one instance until shared presence/pub-sub is implemented.
- Back up `/data/devices.db` regularly before public use. Render disk snapshots are not a substitute for application-consistent database backups.
