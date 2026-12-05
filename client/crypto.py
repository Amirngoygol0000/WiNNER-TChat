from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path

from nacl.exceptions import CryptoError
from nacl.public import Box, PrivateKey, PublicKey
from nacl.secret import SecretBox
from nacl.signing import SigningKey, VerifyKey

IDENTITY_FILE = Path.home() / ".winner-tchat" / "identity.json"


def _derive_key(passphrase: str, salt: bytes) -> bytes:
    if len(passphrase) < 12:
        raise ValueError("Use a passphrase with at least 12 characters")
    return hashlib.scrypt(passphrase.encode("utf-8"), salt=salt, n=2**15, r=8, p=1, dklen=SecretBox.KEY_SIZE)


def save_identity(passphrase: str) -> None:
    if IDENTITY_FILE.exists():
        raise FileExistsError(f"Identity already exists: {IDENTITY_FILE}")
    box_private = PrivateKey.generate()
    signing_private = SigningKey.generate()
    payload = json.dumps({"box_private": bytes(box_private).hex(), "signing_private": bytes(signing_private).hex()}).encode()
    salt = os.urandom(16)
    key = _derive_key(passphrase, salt)
    encrypted = SecretBox(key).encrypt(payload)
    IDENTITY_FILE.parent.mkdir(parents=True, exist_ok=True)
    IDENTITY_FILE.write_text(json.dumps({"version": 1, "salt": salt.hex(), "encrypted": bytes(encrypted).hex()}), encoding="utf-8")
    try:
        IDENTITY_FILE.chmod(0o600)
    except OSError:
        pass


def load_identity(passphrase: str) -> tuple[PrivateKey, SigningKey]:
    data = json.loads(IDENTITY_FILE.read_text(encoding="utf-8"))
    key = _derive_key(passphrase, bytes.fromhex(data["salt"]))
    try:
        raw = SecretBox(key).decrypt(bytes.fromhex(data["encrypted"]))
    except CryptoError as exc:
        raise ValueError("Incorrect passphrase or damaged identity file") from exc
    payload = json.loads(raw)
    return PrivateKey(bytes.fromhex(payload["box_private"])), SigningKey(bytes.fromhex(payload["signing_private"]))


def public_identity(box_private: PrivateKey, signing_private: SigningKey) -> tuple[str, str]:
    return bytes(box_private.public_key).hex(), bytes(signing_private.verify_key).hex()


def fingerprint(box_public_hex: str, signing_public_hex: str) -> str:
    digest = hashlib.sha256(bytes.fromhex(box_public_hex) + bytes.fromhex(signing_public_hex)).hexdigest().upper()
    return " ".join(digest[i:i + 4] for i in range(0, len(digest), 4))


def encrypt_for_contact(plaintext: str, sender_box_private: PrivateKey, recipient_box_public_hex: str, sender_signing_private: SigningKey) -> dict[str, str]:
    recipient = PublicKey(bytes.fromhex(recipient_box_public_hex))
    encrypted = bytes(Box(sender_box_private, recipient).encrypt(plaintext.encode("utf-8"))).hex()
    signature = sender_signing_private.sign(bytes.fromhex(encrypted)).signature.hex()
    return {"encrypted": encrypted, "signature": signature}


def decrypt_from_contact(encrypted_hex: str, signature_hex: str, sender_signing_public_hex: str, recipient_box_private: PrivateKey, sender_box_public_hex: str, expected_fingerprint: str) -> str:
    actual = fingerprint(sender_box_public_hex, sender_signing_public_hex)
    if actual != expected_fingerprint:
        raise ValueError("Contact identity fingerprint changed; do not decrypt until verified")
    VerifyKey(bytes.fromhex(sender_signing_public_hex)).verify(bytes.fromhex(encrypted_hex), bytes.fromhex(signature_hex))
    plaintext = Box(recipient_box_private, PublicKey(bytes.fromhex(sender_box_public_hex))).decrypt(bytes.fromhex(encrypted_hex))
    return plaintext.decode("utf-8")
