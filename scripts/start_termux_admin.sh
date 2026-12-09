#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."

# Always use the project virtual environment so setup and server use the same packages.
if [ ! -d .venv ]; then
  python -m venv .venv
fi
source .venv/bin/activate

# Repair incomplete environments automatically on first launch.
if ! python -c "import fastapi, uvicorn, argon2" >/dev/null 2>&1; then
  echo "Installing missing WINNER AI server dependencies..."
  python -m pip install --upgrade pip
  python -m pip install -r requirements.txt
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
