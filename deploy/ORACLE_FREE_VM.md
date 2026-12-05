# Free cloud VM deployment (operator checklist)

This project can be self-hosted on an Oracle Cloud Always Free Compute VM when capacity is available. The free allocation and availability are controlled by Oracle and may change; a VM is not provisioned by this repository. Account creation, eligibility, payment-method verification, regional capacity, network egress, and terms are the provider's responsibility. An adult account owner must handle any account that requires an adult to accept terms.

## VM and network

- Use a supported Ubuntu ARM64 or AMD64 image and a VM size that stays within the provider's current Always Free allocation.
- Attach persistent block storage for the Docker volume.
- Allow inbound TCP 80, 443, 7881; UDP 7882 and UDP 50000-50100. Also allow outbound internet traffic.
- Configure the cloud network security list and the VM firewall; both layers must permit the ports.
- Point `API_DOMAIN` and `VOICE_DOMAIN` DNS A records to the VM public IPv4 address.

## Deploy

1. Install Docker Engine and the Compose plugin from their official documentation.
2. Clone this repository and copy `.env.example` to `.env`.
3. Generate a unique `JWT_SECRET` and a matching LiveKit key/secret pair. Set the same key and secret in `.env` and `deploy/livekit.yaml`; do not commit secrets.
4. Set `API_DOMAIN`, `VOICE_DOMAIN`, and `LIVEKIT_PUBLIC_URL=wss://$VOICE_DOMAIN` in `.env`.
5. Run `docker compose up -d --build` and check `docker compose logs -f`.
6. Verify `https://$API_DOMAIN/health` and test audio from two separate networks.

## Important constraints

- This is a self-hosting template, not an automatic cloud deployment. Do not add a payment method or enable paid resources just to follow this guide.
- Free-tier capacity, bandwidth, idle reclamation, public IP availability, and provider terms can change. Set a budget alert if the provider offers billing controls and keep all resources within the free allocation.
- UDP connectivity is required for good WebRTC audio. Some free application hosts do not expose UDP and cannot host LiveKit correctly.
- The bundled SQLite volume is suitable only for a small pilot on one VM. Back it up and do not run multiple API replicas against it.
- A TURN relay may be needed on restrictive networks; it requires additional public UDP/TLS ports and a valid certificate. It is not enabled by this starter compose file.
