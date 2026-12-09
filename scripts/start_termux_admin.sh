#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -d .venv ]; then
  source .venv/bin/activate
fi
if [ ! -f .winner-admin.env ]; then
  echo "First-time secure setup..."
  python scripts/setup_termux_admin.py
fi
set -a
source .winner-admin.env
set +a
mkdir -p data
exec python -m uvicorn server.main:app --host 127.0.0.1 --port 8000
