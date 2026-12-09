from __future__ import annotations

import getpass
import os
import secrets
import sys
from pathlib import Path

from dotenv import load_dotenv


def app_folder() -> Path:
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent.parent


def write_first_run_config(folder: Path) -> None:
    config = folder / "winner.env"
    if config.exists():
        load_dotenv(config, override=True)
        return

    print("\nWINNER AI - First time setup")
    print("Create the private administrator login. The password stays on this computer.")
    username = input("Admin username [owner]: ").strip() or "owner"
    while True:
        password = getpass.getpass("Admin password (at least 12 characters): ")
        confirm = getpass.getpass("Repeat password: ")
        if len(password) < 12:
            print("Password is too short.")
        elif password != confirm:
            print("Passwords do not match.")
        else:
            break

    from argon2 import PasswordHasher

    password_hash = PasswordHasher(time_cost=3, memory_cost=65536, parallelism=2).hash(password)
    values = {
        "JWT_SECRET": secrets.token_hex(48),
        "AI_CONFIG_ENCRYPTION_KEY": secrets.token_hex(32),
        "ADMIN_PANEL_USERNAME": username,
        "ADMIN_PANEL_PASSWORD_HASH": password_hash,
        "ADMIN_PANEL_COOKIE_SECURE": "false",
        "DATABASE_PATH": (folder / "data" / "winner.db").as_posix(),
        "MAX_ROOM_MEMBERS": "16",
        "JWT_TTL_HOURS": "720",
    }
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "data").mkdir(parents=True, exist_ok=True)
    config.write_text("\n".join(f'{key}=\"{value}\"' for key, value in values.items()) + "\n", encoding="utf-8")
    try:
        os.chmod(config, 0o600)
    except OSError:
        pass
    load_dotenv(config, override=True)
    print("\nConfiguration saved to winner.env. Keep this file private and back up the data folder.")


def main() -> None:
    folder = app_folder()
    os.chdir(folder)
    folder.mkdir(parents=True, exist_ok=True)
    write_first_run_config(folder)

    print("\nStarting WINNER AI server...")
    print("Admin panel: http://127.0.0.1:8000/admin")
    print("Health check: http://127.0.0.1:8000/health")
    print("This build listens on localhost only. Internet access requires a separately configured HTTPS tunnel.")

    import uvicorn
    from server.main import app

    uvicorn.run(
        app,
        host="127.0.0.1",
        port=8000,
        proxy_headers=True,
        forwarded_allow_ips="127.0.0.1",
        log_level="info",
    )


if __name__ == "__main__":
    main()
