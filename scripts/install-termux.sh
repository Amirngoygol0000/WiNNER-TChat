#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

if [ -z "${PREFIX:-}" ] || [ ! -d "$PREFIX" ]; then
  echo "این نصب‌کننده فقط داخل Termux اجرا می‌شود."
  exit 1
fi

OWNER="Amirngoygol0000"
REPO="WiNNER-TChat"
BRANCH="main"
RAW="https://raw.githubusercontent.com/$OWNER/$REPO/$BRANCH"
DEST="$HOME/.local/share/winner-tchat"
BIN="$PREFIX/bin/tchat"

echo "[1/4] نصب پیش‌نیازها..."
pkg update -y
pkg install -y python libsodium clang make pkg-config curl

echo "[2/4] نصب کتابخانه‌های Python..."
python -m pip install --upgrade pip
SODIUM_INSTALL=system python -m pip install "PyNaCl>=1.5,<2" "httpx>=0.27,<1" "websockets>=13,<16"

echo "[3/4] دریافت فایل‌های کلاینت..."
mkdir -p "$DEST/client"
curl -fsSL "$RAW/client/__init__.py" -o "$DEST/client/__init__.py"
curl -fsSL "$RAW/client/crypto.py" -o "$DEST/client/crypto.py"
curl -fsSL "$RAW/client/termux.py" -o "$DEST/client/termux.py"

echo "[4/4] ساخت فرمان tchat..."
cat > "$BIN" <<'LAUNCHER'
#!/data/data/com.termux/files/usr/bin/bash
export PYTHONPATH="$HOME/.local/share/winner-tchat${PYTHONPATH:+:$PYTHONPATH}"
exec python -m client.termux "$@"
LAUNCHER
chmod 700 "$BIN"

echo
echo "نصب کلاینت WiNNER TChat انجام شد."
echo "برای اجرا بنویس: tchat"
echo "توجه: سرور عمومی باید جداگانه راه‌اندازی شده باشد."
