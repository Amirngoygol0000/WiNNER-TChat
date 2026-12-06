#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

APP_DIR="$HOME/.local/share/winner-tchat/server-src"
DATA_DIR="$HOME/.local/share/winner-tchat/data"
RUN_DIR="$HOME/.local/share/winner-tchat/run"
ENV_FILE="$HOME/.config/winner-tchat/server.env"
PID_FILE="$RUN_DIR/api.pid"
LOG_FILE="$RUN_DIR/api.log"
PYTHON="$(command -v python)"

mkdir -p "$DATA_DIR" "$RUN_DIR" "$(dirname "$ENV_FILE")"
if [ ! -f "$ENV_FILE" ]; then
  umask 077
  printf 'JWT_SECRET=%s\nDATABASE_PATH=%s\nJWT_TTL_HOURS=720\nMAX_ROOM_MEMBERS=16\nLIVEKIT_API_KEY=\nLIVEKIT_API_SECRET=\nLIVEKIT_PUBLIC_URL=\nOPENROUTER_API_KEY=\nOPENROUTER_MODEL=openrouter/free\n' "$(python -c 'import secrets; print(secrets.token_hex(48))')" "$DATA_DIR/devices.db" > "$ENV_FILE"
  chmod 600 "$ENV_FILE"
fi
# Add new settings to existing installations without overwriting user configuration.
grep -q '^OPENROUTER_API_KEY=' "$ENV_FILE" || printf '\nOPENROUTER_API_KEY=\n' >> "$ENV_FILE"
grep -q '^OPENROUTER_MODEL=' "$ENV_FILE" || printf 'OPENROUTER_MODEL=openrouter/free\n' >> "$ENV_FILE"
chmod 600 "$ENV_FILE"
set -a
# shellcheck disable=SC1090
. "$ENV_FILE"
set +a
export DATABASE_PATH="${DATABASE_PATH:-$DATA_DIR/devices.db}"

start_server() {
  if [ -f "$PID_FILE" ] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
    echo "WiNNER TChat API is already running (PID $(cat "$PID_FILE"))."
    return 0
  fi
  if ! "$PYTHON" -c 'import fastapi, uvicorn, nacl, jwt, livekit' >/dev/null 2>&1; then
    echo "Dependencies are missing. Run: tchat-host install"
    return 1
  fi
  cd "$APP_DIR"
  nohup "$PYTHON" -m uvicorn server.main:app --host 127.0.0.1 --port 8000 > "$LOG_FILE" 2>&1 &
  echo $! > "$PID_FILE"
  sleep 2
  if kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
    echo "WiNNER TChat API started on 127.0.0.1:8000 (local only)."
    echo "Logs: tchat-host logs"
  else
    rm -f "$PID_FILE"
    echo "Server failed to start. Recent log:"
    tail -40 "$LOG_FILE" 2>/dev/null || true
    return 1
  fi
}

case "${1:-status}" in
  start)
    if command -v termux-wake-lock >/dev/null 2>&1; then termux-wake-lock || true; fi
    start_server
    ;;
  stop)
    if [ -f "$PID_FILE" ] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
      kill "$(cat "$PID_FILE")" || true
      rm -f "$PID_FILE"
      echo "WiNNER TChat API stopped."
    else
      rm -f "$PID_FILE"
      echo "WiNNER TChat API is not running."
    fi
    ;;
  restart)
    "$0" stop
    start_server
    ;;
  status)
    if [ -f "$PID_FILE" ] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
      echo "Process is running (PID $(cat "$PID_FILE"))."
      curl -fsS http://127.0.0.1:8000/health || true
      echo
    else
      echo "WiNNER TChat API is stopped."
    fi
    ;;
  logs)
    touch "$LOG_FILE"
    tail -n 80 -f "$LOG_FILE"
    ;;
  install)
    pkg install -y python libsodium clang make pkg-config curl
    SODIUM_INSTALL=system "$PYTHON" -m pip install -r "$APP_DIR/requirements-phone-host.txt"
    echo "Phone-host dependencies installed."
    ;;
  enable-boot)
    mkdir -p "$HOME/.termux/boot"
    cat > "$HOME/.termux/boot/start-winner-tchat" <<'BOOT'
#!/data/data/com.termux/files/usr/bin/bash
sleep 8
command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock || true
"$PREFIX/bin/tchat-host" start
BOOT
    chmod 700 "$HOME/.termux/boot/start-winner-tchat"
    echo "Boot startup script installed. Termux:Boot must also be installed and opened once."
    ;;
  *)
    echo "Usage: tchat-host {start|stop|restart|status|logs|install|enable-boot}"
    exit 2
    ;;
esac
