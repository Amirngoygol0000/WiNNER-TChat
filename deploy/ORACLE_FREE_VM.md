# Self-hosted WiNNER TChat + LiveKit deployment

This is a deployment template, not an already-provisioned server. It runs the FastAPI relay, LiveKit media server, and Caddy TLS reverse proxy on one Linux VM. The Android app receives a `wss://` LiveKit URL from the authenticated backend token endpoint.

## Requirements

- A Linux VM with a public IPv4 address and Docker Engine + Compose plugin.
- Two DNS A records pointing to that VM: `API_DOMAIN` and `VOICE_DOMAIN`.
- Inbound TCP 80, 443, and 7881; inbound UDP 7882. Outbound internet access is needed for TLS certificate issuance and public-IP discovery.
- A domain and DNS control. The VM and domain are not created by this repository.
- If the service is operated through an account requiring an adult account holder, an adult must own and manage that account and accept its terms.

LiveKit's signaling endpoint is proxied by Caddy over TLS. WebRTC audio media uses UDP 7882 directly; it does not travel through an HTTP tunnel or ordinary HTTP reverse proxy. TCP 7881 is the LiveKit ICE/TCP fallback. If UDP is blocked by a participant's network, calls may fail unless a TURN service is configured separately.

## Configure

1. Clone the repository on the VM and enter its directory.
2. Create a root `.env` file (never commit it) with these values:

   ```dotenv
   API_DOMAIN=api.example.com
   VOICE_DOMAIN=voice.example.com
   JWT_SECRET=REPLACE_WITH_AT_LEAST_32_RANDOM_CHARACTERS
   LIVEKIT_API_KEY=REPLACE_WITH_RANDOM_KEY
   LIVEKIT_API_SECRET=REPLACE_WITH_RANDOM_SECRET
   ```

3. Generate unique random secrets locally, for example with `openssl rand -hex 32`. Do not send the secret values in chat or put them in GitHub. Use the same LiveKit key and secret in `deploy/livekit.yaml` under `keys:` and in the root `.env` as `LIVEKIT_API_KEY` and `LIVEKIT_API_SECRET`.
4. Replace the example domains with the two DNS names that point to the VM. The app's backend URL is `https://API_DOMAIN`; the backend returns `wss://VOICE_DOMAIN` to Android.
5. Open the firewall ports listed above in both the VM firewall and the provider's network firewall.
6. Start the stack:

   ```bash
   docker compose --env-file .env -f deploy/compose.yaml up -d --build
   ```

7. Check logs and the API health endpoint:

   ```bash
   docker compose --env-file .env -f deploy/compose.yaml logs -f
   curl -fsS https://API_DOMAIN/health
   ```

8. In the Android app, set the server URL to `https://API_DOMAIN`, enroll a device, create a room, and invite another device. Both devices must join the same room before starting voice.

## Important

- The existing Android app source has not yet passed a confirmed successful CI compile or two-device voice test. This deployment does not prove the Android client is ready.
- Do not expose LiveKit API secrets to Android clients. The backend signs short-lived participant tokens after checking room membership.
- Keep `.env`, database backups, and generated secrets private. Rotate credentials if they are exposed.
- The single-node SQLite/API setup is suitable only for a small pilot, not a scalable public service. Back up the `tchat_data` volume.
- The current phone-host mode listens on `127.0.0.1:8000` and is not a public HTTPS service. It cannot replace this public API endpoint by itself.
- This repository does not configure TURN. Some restrictive networks will need a separately deployed TURN/TLS relay and matching client/network configuration.
- The app's current voice implementation is foreground-only and has not been verified against real devices. Background calling, reconnect behavior, and call lifecycle notifications still need implementation and testing.
