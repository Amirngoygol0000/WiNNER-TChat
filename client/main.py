from __future__ import annotations

import argparse
import getpass

from client.crypto import IDENTITY_FILE, fingerprint, load_identity, public_identity, save_identity


def main() -> None:
    parser = argparse.ArgumentParser(prog="winner-tchat", description="WiNNER TChat identity manager")
    parser.add_argument("command", choices=["init", "fingerprint"])
    args = parser.parse_args()

    if args.command == "init":
        if IDENTITY_FILE.exists():
            raise SystemExit(f"Identity already exists at {IDENTITY_FILE}. Back it up before replacing it.")
        first = getpass.getpass("Create a strong identity passphrase (12+ characters): ")
        second = getpass.getpass("Repeat passphrase: ")
        if first != second:
            raise SystemExit("Passphrases do not match")
        save_identity(first)
        print(f"Identity created and encrypted at: {IDENTITY_FILE}")
        print("Back up this file securely. Losing it means losing access to this identity.")
    else:
        password = getpass.getpass("Identity passphrase: ")
        box_private, signing_private = load_identity(password)
        box_public, signing_public = public_identity(box_private, signing_private)
        print("Your public identity fingerprint (share and verify out-of-band):")
        print(fingerprint(box_public, signing_public))


if __name__ == "__main__":
    main()
