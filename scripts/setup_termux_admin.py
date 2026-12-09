from getpass import getpass
from pathlib import Path
import secrets
import re
from argon2 import PasswordHasher

root = Path(__file__).resolve().parent.parent
username = input("Admin username [winner-admin]: ").strip() or "winner-admin"
if not re.fullmatch(r"[A-Za-z0-9_.-]{1,80}", username):
    raise SystemExit("Use only letters, numbers, dot, underscore and hyphen in the username")
password = getpass("Choose admin password (at least 14 characters): ")
confirm = getpass("Confirm password: ")
if password != confirm or len(password) < 14:
    raise SystemExit("Passwords must match and contain at least 14 characters")
password_hash = PasswordHasher(time_cost=3, memory_cost=65536, parallelism=2).hash(password)
values = {
    "DATABASE_PATH": str(root / "data" / "devices.db"),
    "JWT_SECRET": secrets.token_urlsafe(48),
    "AI_CONFIG_ENCRYPTION_KEY": secrets.token_hex(32),
    "ADMIN_PANEL_USERNAME": username,
    "ADMIN_PANEL_PASSWORD_HASH": password_hash,
    "ADMIN_PANEL_COOKIE_SECURE": "false",
}
path = root / ".winner-admin.env"
path.write_text("".join(f"{k}='{v}'\\n" for k, v in values.items()), encoding="utf-8")
try:
    path.chmod(0o600)
except OSError:
    pass
print(f"Saved private configuration to {path}")
print("Keep this file private. Back up AI_CONFIG_ENCRYPTION_KEY together with the database.")
