# WINNER AI Admin Panel

The private dashboard is served at `/admin`. Configure `ADMIN_PANEL_USERNAME`, an Argon2id `ADMIN_PANEL_PASSWORD_HASH`, `JWT_SECRET`, and `AI_CONFIG_ENCRYPTION_KEY` as server-only secrets. Generate the password hash with `python scripts/hash_admin_password.py`. Use HTTPS and set `ADMIN_PANEL_COOKIE_SECURE=true`.

The panel manages provider endpoints, encrypted API keys, default models, system prompt, output limits, public registration, maintenance mode, notices, per-user AI quotas, user suspension, and audit history. Provider API keys are encrypted with SecretBox and are never returned by the admin API. Keep the encryption key backed up securely with the database. Model discovery currently supports OpenAI-compatible `/models`; Anthropic model IDs are entered manually.

Before public launch, configure HTTPS, database backups, data retention and privacy notices, and load/security testing. The existing TChat server stores messages and should not be described as end-to-end encrypted.
