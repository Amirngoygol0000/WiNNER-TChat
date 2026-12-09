#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if [[ -e .env ]]; then
  echo "STOP: .env already exists. Back it up and review it; this script will not overwrite secrets."
  exit 1
fi
if ! command -v docker >/dev/null 2>&1 || ! docker compose version >/dev/null 2>&1; then
  echo "Docker Engine and the Docker Compose plugin are required. See deploy/ORACLE_FREE_VM.md."
  exit 1
fi
for cmd in curl openssl python3; do
  command -v "$cmd" >/dev/null 2>&1 || { echo "Missing required command: $cmd"; exit 1; }
done

DNS_SUFFIX="${DNS_SUFFIX:-nip.io}"
case "$DNS_SUFFIX" in nip.io|sslip.io) ;; *) echo "DNS_SUFFIX must be nip.io or sslip.io"; exit 1 ;; esac

PUBLIC_IPV4="$(curl -4fsS --max-time 12 https://api.ipify.org 2>/dev/null || true)"
if [[ -z "$PUBLIC_IPV4" ]]; then
  read -r -p "Enter this VM's public IPv4 address: " PUBLIC_IPV4
fi
python3 - "$PUBLIC_IPV4" <<'PY'
import ipaddress,sys
try:
    ip=ipaddress.ip_address(sys.argv[1])
    assert ip.version == 4 and not ip.is_private and not ip.is_loopback
except Exception:
    raise SystemExit("A valid public IPv4 address is required.")
PY

API_DOMAIN="${PUBLIC_IPV4}.${DNS_SUFFIX}"
VOICE_DOMAIN="voice.${PUBLIC_IPV4}.${DNS_SUFFIX}"

read -r -p "Private admin username (3-48 letters/numbers/._-): " ADMIN_USER
if [[ ! "$ADMIN_USER" =~ ^[A-Za-z0-9._-]{3,48}$ ]]; then
  echo "Invalid admin username."
  exit 1
fi

echo "Create a unique admin password (at least 14 characters). It will not be printed."
BOOTSTRAP_VENV="$ROOT/.bootstrap-venv"
python3 -m venv "$BOOTSTRAP_VENV"
"$BOOTSTRAP_VENV/bin/python" -m pip install --quiet --disable-pip-version-check argon2-cffi
ADMIN_HASH="$("$BOOTSTRAP_VENV/bin/python" scripts/hash_admin_password.py)"
rm -rf "$BOOTSTRAP_VENV"

JWT_SECRET="$(openssl rand -hex 32)"
ADMIN_BOOTSTRAP_TOKEN="$(openssl rand -hex 32)"
AI_CONFIG_ENCRYPTION_KEY="$(openssl rand -hex 32)"
LIVEKIT_API_KEY="LK$(openssl rand -hex 8)"
LIVEKIT_API_SECRET="$(openssl rand -hex 32)"

umask 077
cat > .env <<EOF
JWT_SECRET=$JWT_SECRET
JWT_TTL_HOURS=720
DATABASE_PATH=/data/devices.db
MAX_ROOM_MEMBERS=16
LIVEKIT_API_KEY=$LIVEKIT_API_KEY
LIVEKIT_API_SECRET=$LIVEKIT_API_SECRET
LIVEKIT_PUBLIC_URL=wss://$VOICE_DOMAIN
API_DOMAIN=$API_DOMAIN
VOICE_DOMAIN=$VOICE_DOMAIN
ADMIN_BOOTSTRAP_TOKEN=$ADMIN_BOOTSTRAP_TOKEN
ADMIN_PANEL_USERNAME=$ADMIN_USER
ADMIN_PANEL_PASSWORD_HASH='$ADMIN_HASH'
ADMIN_PANEL_COOKIE_SECURE=true
AI_CONFIG_ENCRYPTION_KEY=$AI_CONFIG_ENCRYPTION_KEY
OPENROUTER_API_KEY=
OPENROUTER_MODEL=
EOF

cat > deploy/livekit.yaml <<EOF
port: 7880
log_level: info
rtc:
  tcp_port: 7881
  udp_port: 7882
  use_external_ip: true
keys:
  $LIVEKIT_API_KEY: $LIVEKIT_API_SECRET
EOF

chmod 600 .env
docker compose --env-file .env -f deploy/compose.yaml config -q
docker compose --env-file .env -f deploy/compose.yaml up -d --build

echo
echo "Deployment containers have been started."
echo "API:   https://$API_DOMAIN/health"
echo "Admin: https://$API_DOMAIN/admin"
echo "Voice: wss://$VOICE_DOMAIN"
echo "Set the Android app's Backend URL to: https://$API_DOMAIN"
echo "Keep .env private. Add the firewall rules described in deploy/ORACLE_FREE_VM.md."
