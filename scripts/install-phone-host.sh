#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
if [ -z "${PREFIX:-}" ] || [ ! -d "$PREFIX" ]; then
  echo "این نصب‌کننده فقط داخل Termux اجرا می‌شود."
  exit 1
fi
OWNER=Amirngoygol0000
REPO=WiNNER-TChat
DEST="$HOME/.local/share/winner-tchat/server-src"
echo "[1/4] Installing Termux packages..."
pkg update -y
pkg install -y git python libsodium clang make pkg-config curl
mkdir -p "$(dirname "$DEST")"
if [ -d "$DEST/.git" ]; then
  git -C "$DEST" pull --ff-only
else
  git clone --depth 1 "https://github.com/$OWNER/$REPO.git" "$DEST"
fi
echo "[2/4] Installing phone-host Python dependencies..."
SODIUM_INSTALL=system python -m pip install -r "$DEST/requirements-phone-host.txt"
echo "[3/4] Creating tchat-host command..."
cat > "$PREFIX/bin/tchat-host" <<'LAUNCHER'
#!/data/data/com.termux/files/usr/bin/bash
exec bash "$HOME/.local/share/winner-tchat/server-src/scripts/phone-host.sh" "$@"
LAUNCHER
chmod 700 "$PREFIX/bin/tchat-host"
echo "[4/4] Starting local API..."
tchat-host start
echo
echo "Installed. Commands: tchat-host status | logs | restart | stop | enable-boot"
echo "Important: this starts a local-only text/API relay. It is not public yet and does not provide voice calling."
