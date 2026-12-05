from __future__ import annotations

import os
import re
import secrets
import sqlite3
import time
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator, Optional

import jwt
from fastapi import Depends, FastAPI, Header, HTTPException, WebSocket, WebSocketDisconnect
from pydantic import BaseModel, Field
from nacl.exceptions import BadSignatureError
from nacl.signing import VerifyKey
from livekit import api as livekit_api

APP_DIR = Path(__file__).resolve().parent.parent
DB_PATH = Path(os.getenv("DATABASE_PATH", str(APP_DIR / "data" / "devices.db")))
JWT_SECRET = os.getenv("JWT_SECRET", "")
JWT_TTL_HOURS = int(os.getenv("JWT_TTL_HOURS", "720"))
INVITE_TTL_SECONDS = 600
MAX_ROOM_MEMBERS = int(os.getenv("MAX_ROOM_MEMBERS", "16"))
LIVEKIT_API_KEY = os.getenv("LIVEKIT_API_KEY", "")
LIVEKIT_API_SECRET = os.getenv("LIVEKIT_API_SECRET", "")
LIVEKIT_PUBLIC_URL = os.getenv("LIVEKIT_PUBLIC_URL", "")
CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
HEX_32 = re.compile(r"^[0-9a-fA-F]{64}$")
HEX_SIGNATURE = re.compile(r"^[0-9a-fA-F]{128}$")

if len(JWT_SECRET) < 32:
    raise RuntimeError("Set JWT_SECRET to a random value of at least 32 characters")

app = FastAPI(title="WiNNER TChat Relay", version="0.3.0")
connections: dict[str, WebSocket] = {}


@contextmanager
def db() -> Iterator[sqlite3.Connection]:
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(DB_PATH, timeout=15)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys=ON")
    try:
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


@app.on_event("startup")
def startup() -> None:
    with db() as conn:
        conn.executescript("""
        CREATE TABLE IF NOT EXISTS devices (
            device_id TEXT PRIMARY KEY,
            box_public_key TEXT NOT NULL,
            signing_public_key TEXT NOT NULL,
            created_at INTEGER NOT NULL
        );
        CREATE TABLE IF NOT EXISTS invites (
            code TEXT PRIMARY KEY,
            owner_device TEXT NOT NULL REFERENCES devices(device_id),
            room_id TEXT REFERENCES rooms(room_id),
            expires_at INTEGER NOT NULL,
            used_at INTEGER
        );
        CREATE TABLE IF NOT EXISTS rooms (
            room_id TEXT PRIMARY KEY,
            created_at INTEGER NOT NULL,
            name TEXT NOT NULL DEFAULT 'Direct chat'
        );
        CREATE TABLE IF NOT EXISTS room_members (
            room_id TEXT NOT NULL REFERENCES rooms(room_id),
            device_id TEXT NOT NULL REFERENCES devices(device_id),
            PRIMARY KEY(room_id, device_id)
        );
        CREATE INDEX IF NOT EXISTS idx_invites_expiry ON invites(expires_at);
        """)
        invite_columns = {row[1] for row in conn.execute("PRAGMA table_info(invites)")}
        if "room_id" not in invite_columns:
            conn.execute("ALTER TABLE invites ADD COLUMN room_id TEXT REFERENCES rooms(room_id)")
        room_columns = {row[1] for row in conn.execute("PRAGMA table_info(rooms)")}
        if "name" not in room_columns:
            conn.execute("ALTER TABLE rooms ADD COLUMN name TEXT NOT NULL DEFAULT 'Direct chat'")


class DeviceCreate(BaseModel):
    box_public_key: str = Field(min_length=64, max_length=64)
    signing_public_key: str = Field(min_length=64, max_length=64)


class RoomCreate(BaseModel):
    name: str = Field(default="Voice & chat room", min_length=1, max_length=48)


class InviteAccept(BaseModel):
    code: str = Field(min_length=8, max_length=8, pattern=r"^[A-HJ-NP-Z2-9]{8}$")


def issue_token(device_id: str) -> str:
    now = int(time.time())
    return jwt.encode(
        {"sub": device_id, "iat": now, "exp": now + JWT_TTL_HOURS * 3600},
        JWT_SECRET,
        algorithm="HS256",
    )


def token_device(token: str) -> str:
    try:
        payload = jwt.decode(token, JWT_SECRET, algorithms=["HS256"])
        device_id = payload.get("sub")
        if not isinstance(device_id, str):
            raise ValueError("missing subject")
        return device_id
    except (jwt.PyJWTError, ValueError):
        raise HTTPException(status_code=401, detail="Invalid or expired device token")


def current_device(authorization: Optional[str] = Header(default=None)) -> str:
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Device token required")
    device_id = token_device(authorization[7:])
    with db() as conn:
        exists = conn.execute("SELECT 1 FROM devices WHERE device_id=?", (device_id,)).fetchone()
    if exists is None:
        raise HTTPException(status_code=401, detail="Unknown device")
    return device_id


def device_public_keys(conn: sqlite3.Connection, device_id: str) -> dict:
    row = conn.execute(
        "SELECT box_public_key, signing_public_key FROM devices WHERE device_id=?",
        (device_id,),
    ).fetchone()
    if row is None:
        raise HTTPException(status_code=404, detail="Device not found")
    return dict(row)


@app.get("/health")
def health() -> dict:
    return {"status": "ok", "service": "winner-tchat-relay", "version": "0.3.0"}


@app.post("/v1/devices", status_code=201)
def create_device(body: DeviceCreate) -> dict:
    if not HEX_32.fullmatch(body.box_public_key) or not HEX_32.fullmatch(body.signing_public_key):
        raise HTTPException(status_code=400, detail="Public keys must be 32-byte hexadecimal values")
    device_id = secrets.token_hex(16)
    with db() as conn:
        conn.execute(
            "INSERT INTO devices(device_id, box_public_key, signing_public_key, created_at) VALUES(?,?,?,?)",
            (device_id, body.box_public_key.lower(), body.signing_public_key.lower(), int(time.time())),
        )
    return {
        "device_id": device_id,
        "access_token": issue_token(device_id),
        "token_type": "bearer",
        "expires_in": JWT_TTL_HOURS * 3600,
    }


@app.post("/v1/invites", status_code=201)
def create_invite(device_id: str = Depends(current_device)) -> dict:
    now = int(time.time())
    with db() as conn:
        conn.execute("DELETE FROM invites WHERE expires_at < ? OR used_at IS NOT NULL", (now,))
        for _ in range(5):
            code = "".join(secrets.choice(CODE_ALPHABET) for _ in range(8))
            try:
                conn.execute(
                    "INSERT INTO invites(code, owner_device, room_id, expires_at) VALUES(?,?,NULL,?)",
                    (code, device_id, now + INVITE_TTL_SECONDS),
                )
                return {"code": code, "expires_in": INVITE_TTL_SECONDS}
            except sqlite3.IntegrityError:
                continue
    raise HTTPException(status_code=503, detail="Could not allocate an invite code")


@app.post("/v1/invites/accept")
def accept_invite(body: InviteAccept, device_id: str = Depends(current_device)) -> dict:
    now = int(time.time())
    with db() as conn:
        conn.execute("BEGIN IMMEDIATE")
        invite = conn.execute(
            "SELECT owner_device, room_id, expires_at, used_at FROM invites WHERE code=?",
            (body.code,),
        ).fetchone()
        if invite is None or invite["expires_at"] < now or invite["used_at"] is not None:
            raise HTTPException(status_code=404, detail="Invite code is invalid, expired, or already used")
        owner = invite["owner_device"]
        room_id = invite["room_id"]
        if owner == device_id:
            raise HTTPException(status_code=400, detail="You cannot accept your own invite")
        if room_id is None:
            room_id = secrets.token_hex(16)
            conn.execute("INSERT INTO rooms(room_id, created_at) VALUES(?,?)", (room_id, now))
            conn.execute("INSERT INTO room_members(room_id, device_id) VALUES(?,?)", (room_id, owner))
        else:
            exists = conn.execute("SELECT 1 FROM rooms WHERE room_id=?", (room_id,)).fetchone()
            if exists is None:
                raise HTTPException(status_code=404, detail="Room no longer exists")
            already_member = conn.execute(
                "SELECT 1 FROM room_members WHERE room_id=? AND device_id=?", (room_id, device_id)
            ).fetchone()
            if already_member:
                raise HTTPException(status_code=409, detail="This device is already in the room")
            count = conn.execute("SELECT COUNT(*) FROM room_members WHERE room_id=?", (room_id,)).fetchone()[0]
            if count >= MAX_ROOM_MEMBERS:
                raise HTTPException(status_code=409, detail="Room is full")
        conn.execute("INSERT INTO room_members(room_id, device_id) VALUES(?,?)", (room_id, device_id))
        changed = conn.execute(
            "UPDATE invites SET used_at=? WHERE code=? AND used_at IS NULL AND expires_at>=?",
            (now, body.code, now),
        ).rowcount
        if changed != 1:
            raise HTTPException(status_code=409, detail="Invite code was already claimed")
        peer = device_public_keys(conn, owner)
    return {"room_id": room_id, "peer_device_id": owner, "peer_keys": peer, "room_type": "group" if invite["room_id"] else "direct"}


@app.get("/v1/rooms")
def list_rooms(device_id: str = Depends(current_device)) -> dict:
    with db() as conn:
        rows = conn.execute("""
            SELECT r.room_id, r.created_at, r.name, d.device_id AS peer_device_id,
                   d.box_public_key, d.signing_public_key
            FROM room_members mine
            JOIN rooms r ON r.room_id=mine.room_id
            JOIN room_members other ON other.room_id=r.room_id AND other.device_id<>mine.device_id
            JOIN devices d ON d.device_id=other.device_id
            WHERE mine.device_id=?
            ORDER BY r.created_at DESC
        """, (device_id,)).fetchall()
    return {"rooms": [dict(row) for row in rows]}


@app.post("/v1/rooms", status_code=201)
def create_group_room(body: RoomCreate, device_id: str = Depends(current_device)) -> dict:
    now = int(time.time())
    room_id = secrets.token_hex(16)
    with db() as conn:
        conn.execute("INSERT INTO rooms(room_id, created_at, name) VALUES(?,?,?)", (room_id, now, body.name))
        conn.execute("INSERT INTO room_members(room_id, device_id) VALUES(?,?)", (room_id, device_id))
        conn.execute("DELETE FROM invites WHERE expires_at < ? OR used_at IS NOT NULL", (now,))
        code = "".join(secrets.choice(CODE_ALPHABET) for _ in range(8))
        conn.execute(
            "INSERT INTO invites(code, owner_device, room_id, expires_at) VALUES(?,?,?,?)",
            (code, device_id, room_id, now + INVITE_TTL_SECONDS),
        )
    return {"room_id": room_id, "name": body.name, "invite_code": code, "invite_expires_in": INVITE_TTL_SECONDS, "max_members": MAX_ROOM_MEMBERS}


@app.post("/v1/rooms/{room_id}/invites", status_code=201)
def create_room_invite(room_id: str, device_id: str = Depends(current_device)) -> dict:
    now = int(time.time())
    with db() as conn:
        member = conn.execute(
            "SELECT 1 FROM room_members WHERE room_id=? AND device_id=?", (room_id, device_id)
        ).fetchone()
        if member is None:
            raise HTTPException(status_code=404, detail="Room not found")
        conn.execute("DELETE FROM invites WHERE expires_at < ? OR used_at IS NOT NULL", (now,))
        count = conn.execute("SELECT COUNT(*) FROM room_members WHERE room_id=?", (room_id,)).fetchone()[0]
        if count >= MAX_ROOM_MEMBERS:
            raise HTTPException(status_code=409, detail="Room is full")
        for _ in range(5):
            code = "".join(secrets.choice(CODE_ALPHABET) for _ in range(8))
            try:
                conn.execute(
                    "INSERT INTO invites(code, owner_device, room_id, expires_at) VALUES(?,?,?,?)",
                    (code, device_id, room_id, now + INVITE_TTL_SECONDS),
                )
                return {"code": code, "expires_in": INVITE_TTL_SECONDS}
            except sqlite3.IntegrityError:
                continue
    raise HTTPException(status_code=503, detail="Could not allocate a group invite code")


@app.get("/v1/rooms/{room_id}/members")
def list_room_members(room_id: str, device_id: str = Depends(current_device)) -> dict:
    with db() as conn:
        allowed = conn.execute(
            "SELECT 1 FROM room_members WHERE room_id=? AND device_id=?", (room_id, device_id)
        ).fetchone()
        if allowed is None:
            raise HTTPException(status_code=404, detail="Room not found")
        rows = conn.execute(
            "SELECT d.device_id, d.box_public_key, d.signing_public_key FROM room_members m "
            "JOIN devices d ON d.device_id=m.device_id WHERE m.room_id=? ORDER BY m.rowid",
            (room_id,),
        ).fetchall()
    return {"room_id": room_id, "members": [dict(row) for row in rows]}


@app.post("/v1/rooms/{room_id}/voice-token")
def create_voice_token(room_id: str, device_id: str = Depends(current_device)) -> dict:
    if not (LIVEKIT_API_KEY and LIVEKIT_API_SECRET and LIVEKIT_PUBLIC_URL):
        raise HTTPException(status_code=503, detail="Voice service is not configured")
    with db() as conn:
        member = conn.execute(
            "SELECT 1 FROM room_members WHERE room_id=? AND device_id=?", (room_id, device_id)
        ).fetchone()
        if member is None:
            raise HTTPException(status_code=404, detail="Room not found")
    room_name = f"tchat-{room_id}"
    token = (
        livekit_api.AccessToken(LIVEKIT_API_KEY, LIVEKIT_API_SECRET)
        .with_identity(device_id)
        .with_name("TChat member")
        .with_grants(livekit_api.VideoGrants(
            room_join=True, room=room_name, can_publish=True, can_subscribe=True,
            can_publish_data=True,
        ))
        .to_jwt()
    )
    return {"server_url": LIVEKIT_PUBLIC_URL, "participant_token": token, "room_name": room_name, "expires_in": 3600}


@app.websocket("/v1/ws")
async def websocket_relay(ws: WebSocket) -> None:
    await ws.accept()
    device_id: Optional[str] = None
    try:
        auth = await ws.receive_json()
        token = auth.get("token") if isinstance(auth, dict) else None
        if not isinstance(token, str):
            await ws.close(code=4401)
            return
        try:
            device_id = token_device(token)
        except HTTPException:
            await ws.close(code=4401)
            return
        with db() as conn:
            exists = conn.execute("SELECT 1 FROM devices WHERE device_id=?", (device_id,)).fetchone()
        if exists is None:
            await ws.close(code=4401)
            return
        previous = connections.get(device_id)
        if previous is not None:
            try:
                await previous.close(code=4001)
            except Exception:
                pass
        connections[device_id] = ws
        await ws.send_json({"type": "connected", "device_id": device_id})

        while True:
            packet = await ws.receive_json()
            if not isinstance(packet, dict) or packet.get("type") != "message":
                await ws.send_json({"type": "error", "detail": "Unsupported packet"})
                continue
            room_id = packet.get("room_id")
            if not isinstance(room_id, str):
                await ws.send_json({"type": "error", "detail": "Malformed room id"})
                continue
            with db() as conn:
                member = conn.execute(
                    "SELECT 1 FROM room_members WHERE room_id=? AND device_id=?",
                    (room_id, device_id),
                ).fetchone()
                if member is None:
                    await ws.send_json({"type": "error", "detail": "Not a member of this room"})
                    continue
                peers = conn.execute(
                    "SELECT d.device_id, d.signing_public_key FROM room_members m "
                    "JOIN devices d ON d.device_id=m.device_id "
                    "WHERE m.room_id=? AND m.device_id<>?",
                    (room_id, device_id),
                ).fetchall()
                sender = device_public_keys(conn, device_id)

            # New format: a separate Box ciphertext for each room member.
            envelopes = packet.get("ciphertexts")
            if isinstance(envelopes, dict):
                valid_peer_ids = {row["device_id"] for row in peers}
                if not envelopes or len(envelopes) > MAX_ROOM_MEMBERS or not set(envelopes).issubset(valid_peer_ids):
                    await ws.send_json({"type": "error", "detail": "Invalid recipient set"})
                    continue
                verified = {}
                invalid = False
                for peer_id, envelope in envelopes.items():
                    if not isinstance(envelope, dict):
                        invalid = True
                        break
                    ciphertext = envelope.get("ciphertext")
                    signature = envelope.get("signature")
                    if (
                        not isinstance(ciphertext, str) or len(ciphertext) > 131072
                        or len(ciphertext) % 2 or not re.fullmatch(r"[0-9a-fA-F]+", ciphertext)
                        or not isinstance(signature, str) or not HEX_SIGNATURE.fullmatch(signature)
                    ):
                        invalid = True
                        break
                    try:
                        VerifyKey(bytes.fromhex(sender["signing_public_key"])).verify(
                            f"{room_id}:{ciphertext.lower()}".encode("ascii"),
                            bytes.fromhex(signature),
                        )
                    except (BadSignatureError, ValueError):
                        invalid = True
                        break
                    verified[peer_id] = (ciphertext.lower(), signature.lower())
                if invalid:
                    await ws.send_json({"type": "error", "detail": "Invalid ciphertext or signature"})
                    continue
                delivered = 0
                for peer_id, (ciphertext, signature) in verified.items():
                    target = connections.get(peer_id)
                    if target is not None:
                        try:
                            await target.send_json({
                                "type": "message", "room_id": room_id,
                                "from_device_id": device_id, "ciphertext": ciphertext,
                                "signature": signature,
                                "sender_signing_public_key": sender["signing_public_key"],
                            })
                            delivered += 1
                        except Exception:
                            connections.pop(peer_id, None)
                await ws.send_json({"type": "sent", "delivered": delivered})
                continue

            # Backward-compatible legacy relay packet.
            ciphertext = packet.get("ciphertext")
            signature = packet.get("signature")
            if not all(isinstance(v, str) for v in (ciphertext, signature)):
                await ws.send_json({"type": "error", "detail": "Malformed packet"})
                continue
            if len(ciphertext) > 131072 or not re.fullmatch(r"[0-9a-fA-F]+", ciphertext) or len(ciphertext) % 2:
                await ws.send_json({"type": "error", "detail": "Invalid ciphertext"})
                continue
            if not HEX_SIGNATURE.fullmatch(signature):
                await ws.send_json({"type": "error", "detail": "Invalid signature"})
                continue
            try:
                VerifyKey(bytes.fromhex(sender["signing_public_key"])).verify(
                    f"{room_id}:{ciphertext.lower()}".encode("ascii"), bytes.fromhex(signature)
                )
            except (BadSignatureError, ValueError):
                await ws.send_json({"type": "error", "detail": "Signature verification failed"})
                continue
            delivered = 0
            for peer_row in peers:
                peer_id = peer_row["device_id"]
                target = connections.get(peer_id)
                if target is not None:
                    try:
                        await target.send_json({
                            "type": "message", "room_id": room_id,
                            "from_device_id": device_id, "ciphertext": ciphertext.lower(),
                            "signature": signature.lower(),
                            "sender_signing_public_key": sender["signing_public_key"],
                        })
                        delivered += 1
                    except Exception:
                        connections.pop(peer_id, None)
            await ws.send_json({"type": "sent", "delivered": delivered})
    except WebSocketDisconnect:
        pass
    except Exception:
        try:
            await ws.close(code=1011)
        except Exception:
            pass
    finally:
        if device_id and connections.get(device_id) is ws:
            connections.pop(device_id, None)
