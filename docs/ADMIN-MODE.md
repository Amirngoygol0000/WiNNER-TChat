# WiNNER TChat — administrator-visible mode

## Privacy model (important)

This deployment mode is **not end-to-end encrypted**. Message text is sent to the server in plaintext, stored in the server database, and delivered to room members. Administrators with an explicitly granted admin role can read private and group conversation history. The client shows a notice and requires the user to type `نظارت را می‌پذیرم` before account setup/profile completion. Do not describe this mode as E2EE or private from the service operator.

## Initial administrator setup

1. Deploy the server with a strong `JWT_SECRET` and a separate random `ADMIN_BOOTSTRAP_TOKEN` (at least 24 characters). Never put either secret in the client, repository, chat, or public logs.
2. Create the intended administrator account and accept the monitoring notice.
3. In the terminal client, open `7) پنل مدیریت`, choose `1) دریافت دسترسی مدیر`, and enter the bootstrap token. The database permits this initial claim only once.
4. Remove `ADMIN_BOOTSTRAP_TOKEN` from the server environment and restart the service. The granted admin role is stored in `admin_devices`.

The bootstrap token grants administrator privileges to whoever claims it first. Configure it only in a trusted deployment environment and do not share it. Ordinary clients cannot set their own admin role.

## Current admin capabilities

- List all registered users, display names, online state, and suspension status.
- List all rooms and inspect stored messages in any room.
- Disconnect a user, suspend/reinstate an account, and hide a message from ordinary room history.
- Review an audit trail of administrator actions.

Message hiding currently marks a message as deleted for ordinary history; it does not securely erase the original content from the database or backups. Admin message inspection can still show it.

## Deployment limitations

- Existing client versions are incompatible with the new plaintext message protocol and must be updated together with the server.
- The current online-user registry is process-local. Run a single server worker for this MVP; multi-worker deployment needs shared presence/pub-sub.
- Messages currently have no automatic retention/expiry policy. Decide and disclose a retention policy before opening the service to the public.
- This is an MVP moderation foundation, not a production security audit. Back up the database securely, restrict server/database access, use HTTPS/WSS, and test restore and account-recovery procedures before public launch.
