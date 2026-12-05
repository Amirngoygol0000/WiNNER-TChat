from __future__ import annotations

import os
import re
import sqlite3
from datetime import datetime, timedelta, timezone
from pathlib import Path

import jwt
from argon2 import PasswordHasher
from argon2.exceptions import VerifyMismatchError
from fastapi import Depends, FastAPI, HTTPException, WebSocket, WebSocketDisconnect
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from nacl.exceptions import BadSignatureError
from nacl.signing import VerifyKey
from pydantic import BaseModel, Field

APP_DIR = Path(__file__).resolve().parent.parent
DB_PATH = Path(os.getenv("DATABASE_PATH", str(APP_DIR / "data" / "users.db")))
JWT_SECRET = os.getenv("JWT_SECRET", "")
JWT_TTL_HOURS = int(os.getenv("JWT_TTL_HOURS", "12"))
if len(JWT_SECRET) < 32:
    raise RuntimeError("Set JWT_SECRET to a random value of at least 32 characters")

app = FastAPI(title="WiNNER TChat Relay", version="0.1.0")
password_hasher = PasswordHasher()
bearer = HTTPBearer(auto_error=False)
connections: dict[str, WebSocket] = {}
USERNAME_RE = re.compile(r"^[A-Za-z0-9_]{3,24}$")


def db() -> sqlite3.Connection:
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    return conn


@app.on_event("startup")
def startup() -> None:
    with db() as conn:
        conn.execute("""CREATE TABLE IF NOT EXISTS users (
            username TEXT PRIMARY KEY,
            password_hash TEXT NOT NULL,
            box_public_key TEXT NOT NULL,
            signing_public_key TEXT NOT NULL,
            created_at TEXT NOT NULL
        )""")


class RegisterRequest(BaseModel):
    username: str = Field(min_length=3, max_length=24)
    password: str = Field(min_length=12, max_length=128)
    box_public_key: str = Field(min_length=64, max_length=64)
    signing_public_key: str = Field(min_length=64, max_length=64)


class LoginRequest(BaseModel):
    username: str
    password: str


def valid_key(value: str) -> bool:
    try:
        return len(bytes.fromhex(value)) == 32
    except ValueError:
        return False


def issue_token(username: str) -> str:
    now = datetime.now(timezone.utc)
    return jwt.encode({"sub": username, "iat": now, "exp": now + timedelta(hours=JWT_TTL_HOURS)}, JWT_SECRET, algorithm="HS256")


def decode_token(token: str) -> str:
    try:
        payload = jwt.decode(token, JWT_SECRET, algorithms=["HS256"])
        username = payload.get("sub")
        if not isinstance(username, str):
            raise ValueError("Missing subject")
        return username
    except (jwt.PyJWTError, ValueError):
        raise HTTPException(status_code=401, detail="Invalid or expired token")


def current_user(credentials: HTTPAuthorizationCredentials | None = Depends(bearer)) -> str:
    if credentials is None:
        raise HTTPException(status_code=401, detail="Bearer token required")
    return decode_token(credentials.credentials)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok", "service": "winner-tchat-relay", "version": "0.1.0"}


@app.post("/register", status_code=201)
def register(body: RegisterRequest) -> dict[str, str]:
    if not USERNAME_RE.fullmatch(body.username):
        raise HTTPException(400, "Username must contain 3-24 letters, numbers, or underscores")
    if not valid_key(body.box_public_key) or not valid_key(body.signing_public_key):
        raise HTTPException(400, "Public keys must be 32-byte hexadecimal values")
    try:
        password_hash = password_hasher.hash(body.password)
        with db() as conn:
            conn.execute(
                "INSERT INTO users VALUES (?, ?, ?, ?, ?)",
                (body.username, password_hash, body.box_public_key.lower(), body.signing_public_key.lower(), datetime.now(timezone.utc).isoformat()),
            )
    except sqlite3.IntegrityError:
        raise HTTPException(409, "Username is already registered")
    return {"access_token": issue_token(body.username), "token_type": "bearer"}


@app.post("/login")
def login(body: LoginRequest) -> dict[str, str]:
    with db() as conn:
        row = conn.execute("SELECT password_hash FROM users WHERE username = ?", (body.username,)).fetchone()
    if row is None:
        raise HTTPException(401, "Invalid username or password")
    try:
        password_hasher.verify(row["password_hash"], body.password)
    except VerifyMismatchError:
        raise HTTPException(401, "Invalid username or password")
    return {"access_token": issue_token(body.username), "token_type": "bearer"}


@app.get("/keys/{username}")
def get_public_keys(username: str, _: str = Depends(current_user)) -> dict[str, str]:
    with db() as conn:
        row = conn.execute("SELECT box_public_key, signing_public_key FROM users WHERE username = ?", (username,)).fetchone()
    if row is None:
        raise HTTPException(404, "User not found")
    return {"username": username, "box_public_key": row["box_public_key"], "signing_public_key": row["signing_public_key"]}


@app.websocket("/ws")
async def websocket_relay(ws: WebSocket) -> None:
    await ws.accept()
    username: str | None = None
    try:
        auth = await ws.receive_json()
        token = auth.get("token") if isinstance(auth, dict) else None
        if not isinstance(token, str):
            await ws.close(code=4401)
            return
        try:
            username = decode_token(token)
        except HTTPException:
            await ws.close(code=4401)
            return
        with db() as conn:
            row = conn.execute("SELECT signing_public_key FROM users WHERE username = ?", (username,)).fetchone()
        if row is None:
            await ws.close(code=4401)
            return
        signing_key = bytes.fromhex(row["signing_public_key"])
        connections[username] = ws
        await ws.send_json({"type": "connected", "username": username})

        while True:
            packet = await ws.receive_json()
            if not isinstance(packet, dict) or packet.get("type") != "message":
                await ws.send_json({"type": "error", "detail": "Unsupported packet"})
                continue
            recipient = packet.get("to")
            encrypted = packet.get("encrypted")
            signature = packet.get("signature")
            if not isinstance(recipient, str) or not USERNAME_RE.fullmatch(recipient):
                await ws.send_json({"type": "error", "detail": "Invalid recipient"})
                continue
            if not isinstance(encrypted, str) or not isinstance(signature, str) or len(encrypted) > 180_000 or len(signature) != 128:
                await ws.send_json({"type": "error", "detail": "Invalid or oversized encrypted payload"})
                continue
            try:
                VerifyKey(signing_key).verify(bytes.fromhex(encrypted), bytes.fromhex(signature))
            except (BadSignatureError, ValueError):
                await ws.send_json({"type": "error", "detail": "Invalid sender signature"})
                continue
            target = connections.get(recipient)
            if target is None:
                await ws.send_json({"type": "not_delivered", "to": recipient, "reason": "recipient_offline"})
                continue
            await target.send_json({"type": "message", "from": username, "encrypted": encrypted, "signature": signature, "sender_signing_public_key": signing_key.hex()})
            await ws.send_json({"type": "sent", "to": recipient})
    except WebSocketDisconnect:
        pass
    except Exception:
        try:
            await ws.close(code=1011)
        except Exception:
            pass
    finally:
        if username and connections.get(username) is ws:
            connections.pop(username, None)
