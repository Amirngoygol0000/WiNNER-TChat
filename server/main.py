from __future__ import annotations

import os
import re
import secrets
import sqlite3
import time
from urllib.parse import urlparse
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator, Literal, Optional

import jwt
import httpx
from fastapi import Depends, FastAPI, Header, HTTPException, WebSocket, WebSocketDisconnect
from pydantic import BaseModel, Field
from nacl.exceptions import BadSignatureError
from nacl.signing import VerifyKey
from livekit import api as livekit_api
from server.admin_panel import router as admin_panel_router, active_ai_provider, db as admin_db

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

app = FastAPI(title="WiNNER TChat Relay", version="0.4.0")
app.include_router(admin_panel_router)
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
            created_at INTEGER NOT NULL,
            display_name TEXT,
            monitoring_consent INTEGER NOT NULL DEFAULT 0,
            banned_at INTEGER,
            ban_reason TEXT
        );
        CREATE TABLE IF NOT EXISTS admin_devices (
            device_id TEXT PRIMARY KEY REFERENCES devices(device_id),
            granted_at INTEGER NOT NULL
        );
        CREATE TABLE IF NOT EXISTS messages (
            message_id INTEGER PRIMARY KEY AUTOINCREMENT,
            room_id TEXT NOT NULL REFERENCES rooms(room_id),
            sender_device TEXT NOT NULL REFERENCES devices(device_id),
            content TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            deleted_at INTEGER,
            deleted_by TEXT
        );
        CREATE INDEX IF NOT EXISTS idx_messages_room_time ON messages(room_id, created_at);
        CREATE TABLE IF NOT EXISTS ai_requests (
            request_id INTEGER PRIMARY KEY AUTOINCREMENT,
            device_id TEXT NOT NULL REFERENCES devices(device_id),
            created_at INTEGER NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_ai_requests_device_time ON ai_requests(device_id, created_at);
        CREATE TABLE IF NOT EXISTS admin_audit (
            audit_id INTEGER PRIMARY KEY AUTOINCREMENT,
            admin_device TEXT NOT NULL REFERENCES devices(device_id),
            action TEXT NOT NULL,
            target TEXT,
            details TEXT NOT NULL DEFAULT '',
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
        device_columns = {row[1] for row in conn.execute("PRAGMA table_info(devices)")}
        for column, definition in {
            "display_name": "TEXT",
            "monitoring_consent": "INTEGER NOT NULL DEFAULT 0",
            "banned_at": "INTEGER",
            "ban_reason": "TEXT",
        }.items():
            if column not in device_columns:
                conn.execute(f"ALTER TABLE devices ADD COLUMN {column} {definition}")
        conn.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_devices_display_name_unique ON devices(lower(display_name)) WHERE display_name IS NOT NULL")
        invite_columns = {row[1] for row in conn.execute("PRAGMA table_info(invites)")}
        if "room_id" not in invite_columns:
            conn.execute("ALTER TABLE invites ADD COLUMN room_id TEXT REFERENCES rooms(room_id)")
        room_columns = {row[1] for row in conn.execute("PRAGMA table_info(rooms)")}
        if "name" not in room_columns:
            conn.execute("ALTER TABLE rooms ADD COLUMN name TEXT NOT NULL DEFAULT 'Direct chat'")


class DeviceCreate(BaseModel):
    box_public_key: str = Field(min_length=64, max_length=64)
    signing_public_key: str = Field(min_length=64, max_length=64)
    display_name: str = Field(min_length=2, max_length=24)
    monitoring_consent: bool


class RoomCreate(BaseModel):
    name: str = Field(default="Voice & chat room", min_length=1, max_length=48)


class ProfileUpdate(BaseModel):
    display_name: str = Field(min_length=2, max_length=24)
    monitoring_consent: bool


class AdminClaim(BaseModel):
    bootstrap_token: str = Field(min_length=24, max_length=256)


class AdminAction(BaseModel):
    reason: str = Field(default="", max_length=240)


class MessageCreate(BaseModel):
    text: str = Field(min_length=1, max_length=4000)
    signature: str = Field(min_length=128, max_length=128)


class AIMessage(BaseModel):
    role: Literal["user", "assistant"]
    content: str = Field(min_length=1, max_length=4000)


class AIChatRequest(BaseModel):
    messages: list[AIMessage] = Field(min_length=1, max_length=12)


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


def authenticated_device(authorization: Optional[str] = Header(default=None)) -> str:
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Device token required")
    device_id = token_device(authorization[7:])
    with db() as conn:
        row = conn.execute("SELECT banned_at FROM devices WHERE device_id=?", (device_id,)).fetchone()
    if row is None:
        raise HTTPException(status_code=401, detail="Unknown device")
    if row["banned_at"] is not None:
        raise HTTPException(status_code=403, detail="This account is suspended")
    return device_id


def current_device(device_id: str = Depends(authenticated_device)) -> str:
    with db() as conn:
        row = conn.execute("SELECT display_name, monitoring_consent FROM devices WHERE device_id=?", (device_id,)).fetchone()
    if row is None or not row["display_name"] or not row["monitoring_consent"]:
        raise HTTPException(status_code=409, detail="Complete your display name and accept the monitoring notice first")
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
    return {"status": "ok", "service": "winner-tchat-relay", "version": "0.4.0"}


@app.get("/v1/app-config")
def app_config() -> dict:
    with admin_db() as conn:
        rows = {row["setting_key"]: row["setting_value"] for row in conn.execute("SELECT setting_key,setting_value FROM admin_settings WHERE setting_key IN ('announcement','maintenance_mode','public_registration')").fetchall()}
    try:
        provider = active_ai_provider()
    except Exception:
        provider = None
    env_key = os.getenv("OPENROUTER_API_KEY", "").strip()
    use_public_gateway = not provider and not env_key
    return {
        "announcement": rows.get("announcement", ""),
        "maintenance_mode": rows.get("maintenance_mode", "false") == "true",
        "registration_open": rows.get("public_registration", "true") == "true",
        "ai_enabled": bool(provider) or bool(env_key) or use_public_gateway,
        "provider": provider.get("display_name", "") if provider else ("OpenRouter" if env_key else "OVHcloud Anonymous AI"),
        "model": provider.get("model", "") if provider else (os.getenv("OPENROUTER_MODEL", "openrouter/free") if env_key else "Meta-Llama-3_3-70B-Instruct"),
    }


@app.post("/v1/ai/chat")
async def ai_chat(body: AIChatRequest, device_id: str = Depends(current_device)) -> dict:
    if len(body.messages) > 12:
        raise HTTPException(status_code=422, detail="Too many conversation messages")
    if body.messages[-1].role != "user":
        raise HTTPException(status_code=422, detail="The final conversation message must be from the user")
    if sum(len(item.content) for item in body.messages) > 12000:
        raise HTTPException(status_code=422, detail="Conversation is too long")
    system_prompt = "You are WINNER AI, a helpful assistant. Reply in the language used by the user unless asked otherwise. Be accurate, concise, and age-appropriate."
    with admin_db() as conn:
        prompt_row = conn.execute("SELECT setting_value FROM admin_settings WHERE setting_key='system_prompt'").fetchone()
        token_row = conn.execute("SELECT setting_value FROM admin_settings WHERE setting_key='max_output_tokens'").fetchone()
    if prompt_row and prompt_row[0].strip():
        system_prompt = prompt_row[0]
    system_prompt += "\n\nDevice action safety contract: You may suggest only these exact client-validated markers, and only when the user explicitly asks for the action: [[WINNER_ACTION:OPEN_WIFI_SETTINGS]], [[WINNER_ACTION:OPEN_BLUETOOTH_SETTINGS]], [[WINNER_ACTION:OPEN_DISPLAY_SETTINGS]], [[WINNER_ACTION:READ_DEVICE_INFO]], [[WINNER_ACTION:ANIMATIONS_HALF]], [[WINNER_ACTION:ANIMATIONS_NORMAL]]. Never suggest shell commands, arbitrary code, file access, messages, calls, purchases, or security changes. Explain the action in Persian before adding exactly one marker. The Android app independently validates the marker and always asks the user for confirmation; never claim an action has already run."
    max_output_tokens = max(64, min(8192, int(token_row[0]) if token_row else 900))
    messages = [{"role": "system", "content": system_prompt}]
    messages.extend({"role": item.role, "content": item.content.strip()} for item in body.messages)
    if not messages[-1]["content"]:
        raise HTTPException(status_code=422, detail="Message cannot be empty")

    with admin_db() as conn:
        settings = {row["setting_key"]: row["setting_value"] for row in conn.execute("SELECT setting_key,setting_value FROM admin_settings").fetchall()}
    if settings.get("maintenance_mode", "false") == "true":
        raise HTTPException(status_code=503, detail="WINNER AI is temporarily in maintenance mode")
    minute_limit = max(0, min(10000, int(settings.get("minute_ai_limit", "10"))))
    day_limit = max(0, min(10000, int(settings.get("daily_ai_limit", "80"))))
    now = int(time.time())
    with db() as conn:
        conn.execute("DELETE FROM ai_requests WHERE created_at < ?", (now - 86400,))
        minute_count = conn.execute("SELECT COUNT(*) FROM ai_requests WHERE device_id=? AND created_at>=?", (device_id, now - 60)).fetchone()[0]
        day_count = conn.execute("SELECT COUNT(*) FROM ai_requests WHERE device_id=? AND created_at>=?", (device_id, now - 86400)).fetchone()[0]
        if minute_limit == 0 or day_limit == 0 or minute_count >= minute_limit or day_count >= day_limit:
            raise HTTPException(status_code=429, detail="AI request limit reached; try again later")
        conn.execute("INSERT INTO ai_requests(device_id, created_at) VALUES(?,?)", (device_id, now))

    configured = active_ai_provider()
    if configured:
        provider_id = configured["provider_id"]
        model = configured["model"]
        base_url = configured["base_url"].rstrip("/")
        protocol = configured["protocol"]
        api_key = configured["api_key"]
    else:
        api_key = os.getenv("OPENROUTER_API_KEY", "").strip()
        if api_key:
            model = os.getenv("OPENROUTER_MODEL", "openrouter/free").strip() or "openrouter/free"
            base_url = "https://openrouter.ai/api/v1"
            provider_id = "openrouter-env"
        else:
            # Public anonymous gateway: no personal account or private API key required.
            model = "Meta-Llama-3_3-70B-Instruct"
            base_url = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1"
            api_key = ""  # OVHcloud documents anonymous chat access; no Authorization header is sent.
            provider_id = "ovhcloud-public"
        protocol = "openai"
    provider_host = (urlparse(base_url).hostname or "").lower()
    local_host = provider_host in {"localhost", "127.0.0.1", "::1"}
    anonymous_public_host = provider_host == "oai.endpoints.kepler.ai.cloud.ovh.net"
    if not api_key and not local_host and not anonymous_public_host:
        raise HTTPException(status_code=503, detail="AI service is not configured")

    try:
        async with httpx.AsyncClient(timeout=httpx.Timeout(60.0, connect=12.0), follow_redirects=False) as client:
            if protocol == "anthropic":
                system_text = "\n".join(item["content"] for item in messages if item["role"] == "system")
                user_messages = [{"role": item["role"], "content": item["content"]} for item in messages if item["role"] != "system"]
                headers = {"Content-Type": "application/json", "anthropic-version": "2023-06-01"}
                if api_key:
                    headers["x-api-key"] = api_key
                response = await client.post(base_url + "/messages", headers=headers, json={"model": model, "max_tokens": max_output_tokens, "system": system_text, "messages": user_messages})
            else:
                headers = {"Content-Type": "application/json"}
                if api_key:
                    headers["Authorization"] = f"Bearer {api_key}"
                if "openrouter.ai" in base_url:
                    headers["X-OpenRouter-Title"] = "WINNER AI"
                response = await client.post(base_url + "/chat/completions", headers=headers, json={"model": model, "messages": messages, "max_tokens": max_output_tokens, "temperature": 0.7})
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="AI provider timed out")
    except httpx.HTTPError:
        raise HTTPException(status_code=502, detail="Could not reach AI provider")

    if response.status_code >= 400:
        raw = response.text[:1600]
        if api_key:
            raw = raw.replace(api_key, "[REDACTED]")
        raw = re.sub(r"(?i)(bearer\s+)[^\s\"'<>]+", r"\1[REDACTED]", raw)
        raw = re.sub(r"(?i)(sk-[a-z0-9_-]{8,})", "[REDACTED]", raw)
        request_id = next((response.headers.get(name) for name in ("x-request-id", "request-id", "x-oneapi-request-id", "cf-ray") if response.headers.get(name)), "unavailable")
        reason = "AI provider authentication failed" if response.status_code == 401 else "AI provider rejected the chat request"
        raise HTTPException(status_code=502, detail=f"{reason} (HTTP {response.status_code}); provider={provider_id}; model={model}; request-id={request_id}; response={raw or '[empty response body]'}")
    try:
        data = response.json()
    except ValueError:
        raise HTTPException(status_code=502, detail="AI provider returned an invalid response")
    if protocol == "anthropic":
        blocks = data.get("content", []) if isinstance(data, dict) else []
        answer = "\\n".join(block.get("text", "") for block in blocks if isinstance(block, dict) and block.get("type") == "text")
    else:
        choices = data.get("choices", []) if isinstance(data, dict) else []
        message = choices[0].get("message") if choices and isinstance(choices[0], dict) else None
        answer = message.get("content") if isinstance(message, dict) else None
    if not isinstance(answer, str) or not answer.strip():
        raise HTTPException(status_code=502, detail="AI provider returned an empty answer")
    with admin_db() as conn:
        conn.execute("INSERT INTO ai_usage_web(device_id,provider_id,model,status,created_at) VALUES(?,?,?,?,?)", (device_id, provider_id, model, "success", int(time.time())))
    return {"reply": answer.strip(), "model": data.get("model", model), "provider": provider_id}


@app.post("/v1/devices", status_code=201)
def create_device(body: DeviceCreate) -> dict:
    with admin_db() as conn:
        registration = conn.execute("SELECT setting_value FROM admin_settings WHERE setting_key='public_registration'").fetchone()
        maintenance = conn.execute("SELECT setting_value FROM admin_settings WHERE setting_key='maintenance_mode'").fetchone()
    if registration and registration[0] == "false":
        raise HTTPException(status_code=403, detail="Public registration is currently closed")
    if maintenance and maintenance[0] == "true":
        raise HTTPException(status_code=503, detail="Service is temporarily in maintenance mode")
    if not HEX_32.fullmatch(body.box_public_key) or not HEX_32.fullmatch(body.signing_public_key):
        raise HTTPException(status_code=400, detail="Public keys must be 32-byte hexadecimal values")
    if not body.monitoring_consent:
        raise HTTPException(status_code=400, detail="Monitoring notice must be accepted to create an account")
    if not re.fullmatch(r"[\w .-]{2,24}", body.display_name.strip(), flags=re.UNICODE):
        raise HTTPException(status_code=400, detail="Display name must be 2-24 letters, digits, spaces, dots or hyphens")
    with db() as conn:
        duplicate = conn.execute("SELECT 1 FROM devices WHERE lower(display_name)=lower(?)", (body.display_name.strip(),)).fetchone()
    if duplicate:
        raise HTTPException(status_code=409, detail="Display name is already in use")
    device_id = secrets.token_hex(16)
    with db() as conn:
        conn.execute(
            "INSERT INTO devices(device_id, box_public_key, signing_public_key, created_at, display_name, monitoring_consent) VALUES(?,?,?,?,?,?)",
            (device_id, body.box_public_key.lower(), body.signing_public_key.lower(), int(time.time()), body.display_name.strip(), int(body.monitoring_consent)),
        )
    return {
        "device_id": device_id,
        "access_token": issue_token(device_id),
        "token_type": "bearer",
        "expires_in": JWT_TTL_HOURS * 3600,
    }


@app.get("/v1/profile")
def get_profile(device_id: str = Depends(authenticated_device)) -> dict:
    with db() as conn:
        row = conn.execute("SELECT display_name, monitoring_consent FROM devices WHERE device_id=?", (device_id,)).fetchone()
    return dict(row)


@app.post("/v1/profile")
def update_profile(body: ProfileUpdate, device_id: str = Depends(authenticated_device)) -> dict:
    name = body.display_name.strip()
    if not body.monitoring_consent:
        raise HTTPException(status_code=400, detail="Monitoring notice acceptance is required")
    if not re.fullmatch(r"[\w .-]{2,24}", name, flags=re.UNICODE):
        raise HTTPException(status_code=400, detail="Display name must be 2-24 letters, digits, spaces, dots or hyphens")
    with db() as conn:
        duplicate = conn.execute("SELECT 1 FROM devices WHERE lower(display_name)=lower(?) AND device_id<>?", (name, device_id)).fetchone()
        if duplicate:
            raise HTTPException(status_code=409, detail="Display name is already in use")
        conn.execute("UPDATE devices SET display_name=?, monitoring_consent=1 WHERE device_id=?", (name, device_id))
    return {"display_name": name, "monitoring_consent": True}


def require_admin(device_id: str = Depends(current_device)) -> str:
    with db() as conn:
        row = conn.execute("SELECT 1 FROM admin_devices WHERE device_id=?", (device_id,)).fetchone()
    if row is None:
        raise HTTPException(status_code=403, detail="Administrator access required")
    return device_id


@app.post("/v1/admin/claim", status_code=201)
def claim_admin(body: AdminClaim, device_id: str = Depends(current_device)) -> dict:
    configured = os.getenv("ADMIN_BOOTSTRAP_TOKEN", "")
    if len(configured) < 24 or not secrets.compare_digest(configured, body.bootstrap_token):
        raise HTTPException(status_code=403, detail="Invalid or disabled admin bootstrap token")
    with db() as conn:
        claimed = conn.execute("SELECT 1 FROM admin_audit WHERE action='bootstrap_claimed' LIMIT 1").fetchone()
        if claimed:
            raise HTTPException(status_code=409, detail="Admin bootstrap has already been claimed")
        conn.execute("INSERT OR IGNORE INTO admin_devices(device_id, granted_at) VALUES(?,?)", (device_id, int(time.time())))
        conn.execute("INSERT INTO admin_audit(admin_device, action, target, details, created_at) VALUES(?,?,?,?,?)", (device_id, "bootstrap_claimed", device_id, "Initial administrator claimed bootstrap access", int(time.time())))
    return {"admin": True, "message": "Administrator access granted"}


@app.get("/v1/admin/users")
def admin_users(admin_id: str = Depends(require_admin)) -> dict:
    with db() as conn:
        rows = conn.execute("SELECT device_id, display_name, created_at, banned_at, ban_reason FROM devices ORDER BY created_at DESC").fetchall()
    return {"users": [{**dict(row), "online": row["device_id"] in connections} for row in rows]}


@app.get("/v1/admin/rooms")
def admin_rooms(admin_id: str = Depends(require_admin)) -> dict:
    with db() as conn:
        rows = conn.execute("SELECT r.room_id, r.name, r.created_at, COUNT(m.device_id) AS member_count FROM rooms r LEFT JOIN room_members m ON m.room_id=r.room_id GROUP BY r.room_id ORDER BY r.created_at DESC").fetchall()
    return {"rooms": [dict(row) for row in rows]}


@app.get("/v1/admin/rooms/{room_id}/messages")
def admin_room_messages(room_id: str, limit: int = 200, admin_id: str = Depends(require_admin)) -> dict:
    limit = max(1, min(limit, 500))
    with db() as conn:
        rows = conn.execute("SELECT x.message_id, x.room_id, x.content, x.created_at, x.deleted_at, d.display_name, x.sender_device FROM messages x JOIN devices d ON d.device_id=x.sender_device WHERE x.room_id=? ORDER BY x.created_at DESC LIMIT ?", (room_id, limit)).fetchall()
    return {"messages": [dict(row) for row in reversed(rows)]}


@app.delete("/v1/admin/messages/{message_id}")
def admin_delete_message(message_id: int, admin_id: str = Depends(require_admin)) -> dict:
    now = int(time.time())
    with db() as conn:
        changed = conn.execute("UPDATE messages SET deleted_at=?, deleted_by=? WHERE message_id=? AND deleted_at IS NULL", (now, admin_id, message_id)).rowcount
        if not changed:
            raise HTTPException(status_code=404, detail="Message not found or already deleted")
        conn.execute("INSERT INTO admin_audit(admin_device, action, target, details, created_at) VALUES(?,?,?,?,?)", (admin_id, "delete_message", str(message_id), "Message content hidden from user history", now))
    return {"deleted": True}


@app.post("/v1/admin/users/{target_id}/kick")
async def admin_kick_user(target_id: str, body: AdminAction, admin_id: str = Depends(require_admin)) -> dict:
    if target_id == admin_id:
        raise HTTPException(status_code=400, detail="Cannot kick yourself")
    target = connections.pop(target_id, None)
    if target is not None:
        try:
            await target.close(code=4403, reason="Disconnected by administrator")
        except Exception:
            pass
    with db() as conn:
        conn.execute("INSERT INTO admin_audit(admin_device, action, target, details, created_at) VALUES(?,?,?,?,?)", (admin_id, "kick_user", target_id, body.reason, int(time.time())))
    return {"kicked": True, "was_online": target is not None}


@app.post("/v1/admin/users/{target_id}/ban")
async def admin_ban_user(target_id: str, body: AdminAction, admin_id: str = Depends(require_admin)) -> dict:
    if target_id == admin_id:
        raise HTTPException(status_code=400, detail="Cannot ban yourself")
    now = int(time.time())
    with db() as conn:
        exists = conn.execute("SELECT 1 FROM devices WHERE device_id=?", (target_id,)).fetchone()
        if not exists:
            raise HTTPException(status_code=404, detail="User not found")
        conn.execute("UPDATE devices SET banned_at=?, ban_reason=? WHERE device_id=?", (now, body.reason, target_id))
        conn.execute("INSERT INTO admin_audit(admin_device, action, target, details, created_at) VALUES(?,?,?,?,?)", (admin_id, "ban_user", target_id, body.reason, now))
    target = connections.pop(target_id, None)
    if target is not None:
        try:
            await target.close(code=4403, reason="Account suspended")
        except Exception:
            pass
    return {"banned": True}


@app.post("/v1/admin/users/{target_id}/unban")
def admin_unban_user(target_id: str, body: AdminAction, admin_id: str = Depends(require_admin)) -> dict:
    now = int(time.time())
    with db() as conn:
        changed = conn.execute("UPDATE devices SET banned_at=NULL, ban_reason=NULL WHERE device_id=? AND banned_at IS NOT NULL", (target_id,)).rowcount
        if not changed:
            raise HTTPException(status_code=404, detail="Banned user not found")
        conn.execute("INSERT INTO admin_audit(admin_device, action, target, details, created_at) VALUES(?,?,?,?,?)", (admin_id, "unban_user", target_id, body.reason, now))
    return {"unbanned": True}


@app.get("/v1/admin/audit")
def admin_audit(limit: int = 100, admin_id: str = Depends(require_admin)) -> dict:
    limit = max(1, min(limit, 500))
    with db() as conn:
        rows = conn.execute("SELECT audit_id, admin_device, action, target, details, created_at FROM admin_audit ORDER BY created_at DESC LIMIT ?", (limit,)).fetchall()
    return {"events": [dict(row) for row in rows]}


@app.get("/v1/rooms/{room_id}/messages")
def room_messages(room_id: str, limit: int = 100, device_id: str = Depends(current_device)) -> dict:
    limit = max(1, min(limit, 200))
    with db() as conn:
        member = conn.execute("SELECT 1 FROM room_members WHERE room_id=? AND device_id=?", (room_id, device_id)).fetchone()
        if not member:
            raise HTTPException(status_code=404, detail="Room not found")
        rows = conn.execute("SELECT x.message_id, x.content, x.created_at, d.display_name FROM messages x JOIN devices d ON d.device_id=x.sender_device WHERE x.room_id=? AND x.deleted_at IS NULL ORDER BY x.created_at DESC LIMIT ?", (room_id, limit)).fetchall()
    return {"messages": [dict(row) for row in reversed(rows)]}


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
            SELECT r.room_id, r.created_at, r.name, d.device_id AS peer_device_id, d.display_name AS peer_display_name,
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
            "SELECT d.device_id, d.box_public_key, d.signing_public_key, d.display_name FROM room_members m "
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


def is_admin(device_id: str) -> bool:
    with db() as conn:
        return conn.execute("SELECT 1 FROM admin_devices WHERE device_id=?", (device_id,)).fetchone() is not None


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
            user = conn.execute("SELECT display_name, monitoring_consent, banned_at FROM devices WHERE device_id=?", (device_id,)).fetchone()
        if user is None or user["banned_at"] is not None:
            await ws.close(code=4403)
            return
        if not user["display_name"] or not user["monitoring_consent"]:
            await ws.close(code=4403, reason="Profile and monitoring notice acceptance required")
            return
        previous = connections.get(device_id)
        if previous is not None:
            try:
                await previous.close(code=4001)
            except Exception:
                pass
        connections[device_id] = ws
        await ws.send_json({"type": "connected", "device_id": device_id, "display_name": user["display_name"], "admin": is_admin(device_id)})
        while True:
            packet = await ws.receive_json()
            if not isinstance(packet, dict) or packet.get("type") != "message":
                await ws.send_json({"type": "error", "detail": "Unsupported packet"})
                continue
            room_id = packet.get("room_id")
            content = packet.get("text")
            signature = packet.get("signature")
            if not isinstance(room_id, str) or not isinstance(content, str) or not content.strip() or len(content) > 4000 or not isinstance(signature, str) or not HEX_SIGNATURE.fullmatch(signature):
                await ws.send_json({"type": "error", "detail": "Malformed message"})
                continue
            with db() as conn:
                member = conn.execute("SELECT 1 FROM room_members WHERE room_id=? AND device_id=?", (room_id, device_id)).fetchone()
                if member is None:
                    await ws.send_json({"type": "error", "detail": "Not a member of this room"})
                    continue
                sender = device_public_keys(conn, device_id)
                try:
                    VerifyKey(bytes.fromhex(sender["signing_public_key"])).verify(f"{room_id}:{content}".encode("utf-8"), bytes.fromhex(signature))
                except (BadSignatureError, ValueError):
                    await ws.send_json({"type": "error", "detail": "Signature verification failed"})
                    continue
                cursor = conn.execute("INSERT INTO messages(room_id, sender_device, content, created_at) VALUES(?,?,?,?)", (room_id, device_id, content, int(time.time())))
                message_id = cursor.lastrowid
                sender_name = conn.execute("SELECT display_name FROM devices WHERE device_id=?", (device_id,)).fetchone()[0]
                peers = conn.execute("SELECT device_id FROM room_members WHERE room_id=? AND device_id<>?", (room_id, device_id)).fetchall()
            outgoing = {"type": "message", "message_id": message_id, "room_id": room_id, "from_device_id": device_id, "display_name": sender_name, "text": content, "created_at": int(time.time())}
            delivered = 0
            for peer in peers:
                target = connections.get(peer["device_id"])
                if target is not None:
                    try:
                        await target.send_json(outgoing)
                        delivered += 1
                    except Exception:
                        connections.pop(peer["device_id"], None)
            await ws.send_json({"type": "sent", "message_id": message_id, "delivered": delivered})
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
