from __future__ import annotations

import json
import os
import re
import secrets
import sqlite3
import time
from collections import defaultdict, deque
from contextlib import contextmanager
from pathlib import Path
from typing import Optional
from urllib.parse import urlparse

import jwt
import httpx
from argon2 import PasswordHasher
from argon2.exceptions import VerifyMismatchError, VerificationError
from fastapi import APIRouter, Depends, Header, HTTPException, Request, Response
from fastapi.responses import FileResponse
from nacl.secret import SecretBox
from pydantic import BaseModel, Field

APP_DIR = Path(__file__).resolve().parent.parent
DB_PATH = Path(os.getenv("DATABASE_PATH", str(APP_DIR / "data" / "devices.db")))
JWT_SECRET = os.getenv("JWT_SECRET", "")
COOKIE_NAME = "winner_admin_session"
CSRF_COOKIE = "winner_admin_csrf"
router = APIRouter()
password_hasher = PasswordHasher(time_cost=3, memory_cost=65536, parallelism=2)
_login_attempts: dict[str, deque[float]] = defaultdict(deque)


@contextmanager
def db():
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


def init_tables() -> None:
    with db() as conn:
        conn.executescript("""
        CREATE TABLE IF NOT EXISTS ai_providers (
            provider_id TEXT PRIMARY KEY,
            display_name TEXT NOT NULL,
            base_url TEXT NOT NULL,
            protocol TEXT NOT NULL DEFAULT 'openai',
            model TEXT NOT NULL,
            api_key_cipher BLOB NOT NULL,
            enabled INTEGER NOT NULL DEFAULT 1,
            is_default INTEGER NOT NULL DEFAULT 0,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL
        );
        CREATE TABLE IF NOT EXISTS admin_settings (
            setting_key TEXT PRIMARY KEY,
            setting_value TEXT NOT NULL,
            updated_at INTEGER NOT NULL
        );
        CREATE TABLE IF NOT EXISTS admin_audit_web (
            audit_id INTEGER PRIMARY KEY AUTOINCREMENT,
            action TEXT NOT NULL,
            target TEXT NOT NULL DEFAULT '',
            created_at INTEGER NOT NULL,
            ip_hash TEXT NOT NULL DEFAULT ''
        );
        CREATE TABLE IF NOT EXISTS ai_usage_web (
            usage_id INTEGER PRIMARY KEY AUTOINCREMENT,
            device_id TEXT NOT NULL DEFAULT '',
            provider_id TEXT NOT NULL DEFAULT '',
            model TEXT NOT NULL DEFAULT '',
            status TEXT NOT NULL,
            created_at INTEGER NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_ai_usage_web_time ON ai_usage_web(created_at);
        """)
        # Fresh installations start with the verified anonymous OVHcloud model.
        count = conn.execute("SELECT COUNT(*) FROM ai_providers").fetchone()[0]
        if count == 0:
            now = int(time.time())
            conn.execute(
                "INSERT INTO ai_providers(provider_id,display_name,base_url,protocol,model,api_key_cipher,enabled,is_default,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)",
                ("ovhcloud-public", "OVHcloud Anonymous AI", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1", "openai", "Meta-Llama-3_3-70B-Instruct", b"", 1, 1, now, now),
            )


@router.on_event("startup")
def startup_admin_panel() -> None:
    init_tables()


class LoginBody(BaseModel):
    username: str = Field(min_length=1, max_length=80)
    password: str = Field(min_length=1, max_length=256)


class ProviderBody(BaseModel):
    provider_id: str = Field(pattern=r"^[a-z0-9][a-z0-9_-]{1,39}$")
    display_name: str = Field(min_length=1, max_length=80)
    base_url: str = Field(min_length=8, max_length=300)
    protocol: str = Field(default="openai", pattern=r"^(openai|anthropic)$")
    model: str = Field(default="", max_length=180)
    api_key: str = Field(default="", max_length=2000)
    enabled: bool = True
    is_default: bool = False


class SettingBody(BaseModel):
    settings: dict[str, str] = Field(max_length=50)


class UserActionBody(BaseModel):
    reason: str = Field(default="", max_length=240)


def _password_hash() -> str:
    return os.getenv("ADMIN_PANEL_PASSWORD_HASH", "").strip()


def _owner_username() -> str:
    return os.getenv("ADMIN_PANEL_USERNAME", "").strip()


def _cookie_secure() -> bool:
    return os.getenv("ADMIN_PANEL_COOKIE_SECURE", "true").lower() not in {"0", "false", "no"}


def _csrf_ok(request: Request, header: Optional[str]) -> None:
    cookie = request.cookies.get(CSRF_COOKIE, "")
    if not cookie or not header or not secrets.compare_digest(cookie, header):
        raise HTTPException(status_code=403, detail="CSRF validation failed")


def require_panel_admin(request: Request) -> str:
    token = request.cookies.get(COOKIE_NAME, "")
    if not token:
        raise HTTPException(status_code=401, detail="Admin login required")
    try:
        payload = jwt.decode(token, JWT_SECRET, algorithms=["HS256"])
    except jwt.PyJWTError:
        raise HTTPException(status_code=401, detail="Admin session expired")
    if payload.get("scope") != "admin_panel" or payload.get("sub") != _owner_username():
        raise HTTPException(status_code=403, detail="Owner access required")
    return str(payload["sub"])


def audit(action: str, target: str = "", ip: str = "") -> None:
    ip_hash = __import__("hashlib").sha256(ip.encode()).hexdigest()[:20] if ip else ""
    with db() as conn:
        conn.execute("INSERT INTO admin_audit_web(action,target,created_at,ip_hash) VALUES(?,?,?,?)", (action, target[:180], int(time.time()), ip_hash))


def _box() -> SecretBox:
    raw = os.getenv("AI_CONFIG_ENCRYPTION_KEY", "").strip()
    try:
        key = bytes.fromhex(raw)
    except ValueError:
        key = b""
    if len(key) != SecretBox.KEY_SIZE:
        raise HTTPException(status_code=503, detail="AI_CONFIG_ENCRYPTION_KEY must be a 32-byte hex secret")
    return SecretBox(key)


def _validate_base_url(value: str) -> str:
    value = value.strip().rstrip("/")
    parsed = urlparse(value)
    host = (parsed.hostname or "").lower()
    local = host in {"localhost", "127.0.0.1", "::1"}
    if not parsed.hostname or parsed.username or parsed.password or parsed.query or parsed.fragment:
        raise HTTPException(status_code=422, detail="Invalid provider base URL")
    if parsed.scheme != "https" and not (parsed.scheme == "http" and local):
        raise HTTPException(status_code=422, detail="Provider URLs must use HTTPS; HTTP is allowed only for localhost")
    return value


def active_ai_provider() -> Optional[dict]:
    with db() as conn:
        row = conn.execute("SELECT * FROM ai_providers WHERE enabled=1 AND is_default=1 LIMIT 1").fetchone()
    if row is None:
        return None
    # The previously configured AgentRouter provider is intentionally replaced
    # by the public OVHcloud endpoint. No stored AgentRouter credential is used.
    if row["provider_id"] == "agentrouter":
        return {"provider_id": "ovhcloud-public", "display_name": "OVHcloud Anonymous AI", "base_url": "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1", "protocol": "openai", "model": "Meta-Llama-3_3-70B-Instruct", "api_key": ""}
    encrypted_key = bytes(row["api_key_cipher"] or b"")
    key = _box().decrypt(encrypted_key).decode("utf-8") if encrypted_key else ""
    return {"provider_id": row["provider_id"], "display_name": row["display_name"], "base_url": row["base_url"], "protocol": row["protocol"], "model": row["model"], "api_key": key}


@router.get("/admin")
def admin_home():
    return FileResponse(Path(__file__).parent / "static" / "admin" / "index.html")


@router.get("/admin/")
def admin_home_slash():
    return admin_home()


@router.post("/v1/admin-panel/login")
def admin_login(body: LoginBody, request: Request, response: Response):
    username = _owner_username()
    encoded = _password_hash()
    if not username or not encoded:
        raise HTTPException(status_code=503, detail="Admin credentials are not configured on the server")
    ip = request.client.host if request.client else "unknown"
    now = time.time()
    attempts = _login_attempts[ip]
    while attempts and attempts[0] < now - 900:
        attempts.popleft()
    if len(attempts) >= 8:
        raise HTTPException(status_code=429, detail="Too many login attempts; try again in 15 minutes")
    attempts.append(now)
    try:
        valid = secrets.compare_digest(body.username.encode("utf-8"), username.encode("utf-8")) and password_hasher.verify(encoded, body.password)
    except (VerifyMismatchError, VerificationError, ValueError):
        valid = False
    if not valid:
        audit("login_failed", "", ip)
        raise HTTPException(status_code=401, detail="Incorrect username or password")
    if password_hasher.check_needs_rehash(encoded):
        # The hash is managed as a deployment secret; do not silently rewrite server secrets.
        pass
    csrf = secrets.token_urlsafe(32)
    token = jwt.encode({"sub": username, "scope": "admin_panel", "iat": int(now), "exp": int(now) + 8 * 3600}, JWT_SECRET, algorithm="HS256")
    response.set_cookie(COOKIE_NAME, token, max_age=8 * 3600, httponly=True, secure=_cookie_secure(), samesite="strict", path="/")
    response.set_cookie(CSRF_COOKIE, csrf, max_age=8 * 3600, httponly=False, secure=_cookie_secure(), samesite="strict", path="/")
    audit("login_success", username, ip)
    return {"ok": True, "username": username, "csrf_token": csrf, "expires_in": 28800}


@router.post("/v1/admin-panel/logout")
def admin_logout(request: Request, response: Response, admin: str = Depends(require_panel_admin), x_csrf_token: Optional[str] = Header(default=None)):
    _csrf_ok(request, x_csrf_token)
    response.delete_cookie(COOKIE_NAME, path="/", secure=_cookie_secure(), httponly=True, samesite="strict")
    response.delete_cookie(CSRF_COOKIE, path="/", secure=_cookie_secure(), samesite="strict")
    audit("logout", admin, request.client.host if request.client else "")
    return {"ok": True}


@router.get("/v1/admin-panel/me")
def admin_me(admin: str = Depends(require_panel_admin)):
    return {"authenticated": True, "username": admin, "role": "owner"}


@router.get("/v1/admin-panel/overview")
def overview(admin: str = Depends(require_panel_admin)):
    with db() as conn:
        users = conn.execute("SELECT COUNT(*) FROM devices").fetchone()[0]
        banned = conn.execute("SELECT COUNT(*) FROM devices WHERE banned_at IS NOT NULL").fetchone()[0]
        rooms = conn.execute("SELECT COUNT(*) FROM rooms").fetchone()[0]
        messages = conn.execute("SELECT COUNT(*) FROM messages").fetchone()[0]
        providers = conn.execute("SELECT COUNT(*) FROM ai_providers WHERE enabled=1").fetchone()[0]
        requests_today = conn.execute("SELECT COUNT(*) FROM ai_usage_web WHERE created_at>=?", (int(time.time()) - 86400,)).fetchone()[0]
    return {"users": users, "banned_users": banned, "rooms": rooms, "messages": messages, "providers": providers, "ai_requests_24h": requests_today}


@router.get("/v1/admin-panel/providers")
def list_providers(admin: str = Depends(require_panel_admin)):
    with db() as conn:
        rows = conn.execute("SELECT provider_id,display_name,base_url,protocol,model,enabled,is_default,updated_at, length(api_key_cipher) AS configured FROM ai_providers ORDER BY display_name").fetchall()
    providers = []
    for row in rows:
        item = dict(row)
        if item["provider_id"] == "agentrouter":
            item.update({"display_name": "OVHcloud Anonymous AI", "base_url": "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1", "protocol": "openai", "model": "Meta-Llama-3_3-70B-Instruct", "configured": 0})
        item["has_api_key"] = bool(item["configured"])
        item["configured"] = None
        providers.append(item)
    return {"providers": providers}


@router.post("/v1/admin-panel/providers")
def save_provider(body: ProviderBody, request: Request, admin: str = Depends(require_panel_admin), x_csrf_token: Optional[str] = Header(default=None)):
    _csrf_ok(request, x_csrf_token)
    base_url = _validate_base_url(body.base_url)
    with db() as conn:
        old = conn.execute("SELECT api_key_cipher FROM ai_providers WHERE provider_id=?", (body.provider_id,)).fetchone()
    host = (urlparse(base_url).hostname or "").lower()
    if host == "oai.endpoints.kepler.ai.cloud.ovh.net":
        # This exact public gateway explicitly documents anonymous access.
        cipher = b""
    elif body.api_key:
        cipher = _box().encrypt(body.api_key.encode("utf-8"))
    elif old:
        cipher = bytes(old["api_key_cipher"])
    else:
        if host not in {"localhost", "127.0.0.1", "::1"}:
            raise HTTPException(status_code=422, detail="API key is required for a remote provider")
        cipher = b""
    now = int(time.time())
    with db() as conn:
        if body.is_default:
            conn.execute("UPDATE ai_providers SET is_default=0")
        conn.execute("""INSERT INTO ai_providers(provider_id,display_name,base_url,protocol,model,api_key_cipher,enabled,is_default,created_at,updated_at)
            VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(provider_id) DO UPDATE SET display_name=excluded.display_name,base_url=excluded.base_url,protocol=excluded.protocol,model=excluded.model,api_key_cipher=excluded.api_key_cipher,enabled=excluded.enabled,is_default=excluded.is_default,updated_at=excluded.updated_at""",
            (body.provider_id, body.display_name, base_url, body.protocol, body.model, cipher, int(body.enabled), int(body.is_default), now, now))
    audit("provider_saved", body.provider_id, request.client.host if request.client else "")
    return {"ok": True, "provider_id": body.provider_id}


@router.delete("/v1/admin-panel/providers/{provider_id}")
def delete_provider(provider_id: str, request: Request, admin: str = Depends(require_panel_admin), x_csrf_token: Optional[str] = Header(default=None)):
    _csrf_ok(request, x_csrf_token)
    with db() as conn:
        changed = conn.execute("DELETE FROM ai_providers WHERE provider_id=?", (provider_id,)).rowcount
    if not changed:
        raise HTTPException(status_code=404, detail="Provider not found")
    audit("provider_deleted", provider_id, request.client.host if request.client else "")
    return {"ok": True}


@router.post("/v1/admin-panel/providers/{provider_id}/models")
async def provider_models(provider_id: str, request: Request, admin: str = Depends(require_panel_admin), x_csrf_token: Optional[str] = Header(default=None)):
    _csrf_ok(request, x_csrf_token)
    with db() as conn:
        row = conn.execute("SELECT base_url,api_key_cipher,protocol FROM ai_providers WHERE provider_id=?", (provider_id,)).fetchone()
    if row is None:
        raise HTTPException(status_code=404, detail="Provider not found")
    if row["protocol"] != "openai":
        raise HTTPException(status_code=422, detail="Model discovery currently supports OpenAI-compatible /models endpoints")
    if provider_id == "agentrouter" or (urlparse(row["base_url"]).hostname or "").lower() == "oai.endpoints.kepler.ai.cloud.ovh.net":
        # OVHcloud model catalog can change; expose the model validated by the live API probe.
        return {"models": ["Meta-Llama-3_3-70B-Instruct"]}
    encrypted_key = bytes(row["api_key_cipher"] or b"")
    key = _box().decrypt(encrypted_key).decode("utf-8") if encrypted_key else ""
    headers = {"Accept": "application/json"}
    if key:
        headers["Authorization"] = f"Bearer {key}"
    try:
        async with httpx.AsyncClient(timeout=20, follow_redirects=False) as client:
            result = await client.get(row["base_url"].rstrip("/") + "/models", headers=headers)
    except httpx.HTTPError:
        raise HTTPException(status_code=502, detail="Could not reach provider")
    if result.status_code >= 400:
        raw = result.text[:1600]
        if key:
            raw = raw.replace(key, "[REDACTED]")
        raw = re.sub(r"(?i)(bearer\s+)[^\s\"'<>]+", r"\1[REDACTED]", raw)
        raw = re.sub(r"(?i)(sk-[a-z0-9_-]{8,})", "[REDACTED]", raw)
        request_id = next((result.headers.get(name) for name in ("x-request-id", "request-id", "x-oneapi-request-id", "cf-ray") if result.headers.get(name)), "unavailable")
        reason = "Provider authentication failed" if result.status_code == 401 else "Provider rejected the /models request"
        detail = f"{reason} (HTTP {result.status_code}); request-id={request_id}; response={raw or '[empty response body]'}"
        raise HTTPException(status_code=502, detail=detail)
    try:
        payload = result.json()
        models = sorted({str(item["id"]) for item in payload.get("data", []) if isinstance(item, dict) and item.get("id")})
    except (ValueError, AttributeError, TypeError):
        raise HTTPException(status_code=502, detail="Provider returned an invalid models response")
    return {"models": models}


@router.get("/v1/admin-panel/settings")
def get_settings(admin: str = Depends(require_panel_admin)):
    defaults = {"public_registration": "true", "maintenance_mode": "false", "daily_ai_limit": "80", "minute_ai_limit": "10", "announcement": "", "system_prompt": "You are WINNER AI, a helpful assistant. Reply in the user language. Be accurate and age-appropriate.", "max_output_tokens": "900"}
    with db() as conn:
        rows = conn.execute("SELECT setting_key,setting_value FROM admin_settings").fetchall()
    defaults.update({row["setting_key"]: row["setting_value"] for row in rows})
    return {"settings": defaults}


@router.put("/v1/admin-panel/settings")
def put_settings(body: SettingBody, request: Request, admin: str = Depends(require_panel_admin), x_csrf_token: Optional[str] = Header(default=None)):
    _csrf_ok(request, x_csrf_token)
    allowed = {"public_registration", "maintenance_mode", "daily_ai_limit", "minute_ai_limit", "announcement", "system_prompt", "max_output_tokens"}
    if set(body.settings) - allowed:
        raise HTTPException(status_code=422, detail="Unsupported setting key")
    for key in ("public_registration", "maintenance_mode"):
        if key in body.settings and body.settings[key] not in {"true", "false"}:
            raise HTTPException(status_code=422, detail=f"{key} must be true or false")
    for key in ("daily_ai_limit", "minute_ai_limit"):
        if key in body.settings:
            try:
                value = int(body.settings[key])
            except ValueError:
                raise HTTPException(status_code=422, detail=f"{key} must be an integer")
            if not 0 <= value <= 10000:
                raise HTTPException(status_code=422, detail=f"{key} out of range")
    if "system_prompt" in body.settings and len(body.settings["system_prompt"]) > 3000:
        raise HTTPException(status_code=422, detail="system_prompt is too long")
    if "max_output_tokens" in body.settings:
        try:
            output_tokens = int(body.settings["max_output_tokens"])
        except ValueError:
            raise HTTPException(status_code=422, detail="max_output_tokens must be an integer")
        if not 64 <= output_tokens <= 8192:
            raise HTTPException(status_code=422, detail="max_output_tokens must be between 64 and 8192")
    now = int(time.time())
    with db() as conn:
        for key, value in body.settings.items():
            conn.execute("INSERT INTO admin_settings(setting_key,setting_value,updated_at) VALUES(?,?,?) ON CONFLICT(setting_key) DO UPDATE SET setting_value=excluded.setting_value,updated_at=excluded.updated_at", (key, value, now))
    audit("settings_updated", ",".join(body.settings), request.client.host if request.client else "")
    return {"ok": True}


@router.get("/v1/admin-panel/users")
def panel_users(admin: str = Depends(require_panel_admin)):
    with db() as conn:
        rows = conn.execute("SELECT device_id,display_name,created_at,banned_at,ban_reason FROM devices ORDER BY created_at DESC LIMIT 1000").fetchall()
    return {"users": [dict(row) for row in rows]}


@router.post("/v1/admin-panel/users/{device_id}/ban")
def panel_ban(device_id: str, body: UserActionBody, request: Request, admin: str = Depends(require_panel_admin), x_csrf_token: Optional[str] = Header(default=None)):
    _csrf_ok(request, x_csrf_token)
    with db() as conn:
        changed = conn.execute("UPDATE devices SET banned_at=?,ban_reason=? WHERE device_id=?", (int(time.time()), body.reason, device_id)).rowcount
    if not changed:
        raise HTTPException(status_code=404, detail="User not found")
    audit("user_banned", device_id, request.client.host if request.client else "")
    return {"ok": True}


@router.post("/v1/admin-panel/users/{device_id}/unban")
def panel_unban(device_id: str, request: Request, admin: str = Depends(require_panel_admin), x_csrf_token: Optional[str] = Header(default=None)):
    _csrf_ok(request, x_csrf_token)
    with db() as conn:
        changed = conn.execute("UPDATE devices SET banned_at=NULL,ban_reason=NULL WHERE device_id=?", (device_id,)).rowcount
    if not changed:
        raise HTTPException(status_code=404, detail="User not found")
    audit("user_unbanned", device_id, request.client.host if request.client else "")
    return {"ok": True}


@router.get("/v1/admin-panel/audit")
def panel_audit(admin: str = Depends(require_panel_admin)):
    with db() as conn:
        rows = conn.execute("SELECT audit_id,action,target,created_at,ip_hash FROM admin_audit_web ORDER BY created_at DESC LIMIT 200").fetchall()
    return {"events": [dict(row) for row in rows]}
