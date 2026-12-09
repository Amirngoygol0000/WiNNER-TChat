import os
import secrets
import tempfile
from pathlib import Path
import pytest

from argon2 import PasswordHasher

_tmp = tempfile.TemporaryDirectory()
os.environ["JWT_SECRET"] = secrets.token_hex(32)
os.environ["DATABASE_PATH"] = str(Path(_tmp.name) / "admin-test.db")
os.environ["ADMIN_PANEL_USERNAME"] = "owner-test"
os.environ["ADMIN_PANEL_PASSWORD_HASH"] = PasswordHasher().hash("Very-Strong-Test-Password-123!")
os.environ["ADMIN_PANEL_COOKIE_SECURE"] = "false"
os.environ["AI_CONFIG_ENCRYPTION_KEY"] = secrets.token_hex(32)
os.environ["ADMIN_BOOTSTRAP_TOKEN"] = "test-bootstrap-token-" + secrets.token_hex(16)

from fastapi.testclient import TestClient
from server.main import app

@pytest.fixture
def client():
    with TestClient(app) as test_client:
        yield test_client


def test_admin_panel_login_is_owner_only_and_csrf_protected(client):
    assert client.get("/v1/admin-panel/me").status_code == 401
    bad = client.post("/v1/admin-panel/login", json={"username": "other", "password": "Very-Strong-Test-Password-123!"})
    assert bad.status_code == 401
    good = client.post("/v1/admin-panel/login", json={"username": "owner-test", "password": "Very-Strong-Test-Password-123!"})
    assert good.status_code == 200
    assert client.get("/v1/admin-panel/me").json()["role"] == "owner"
    no_csrf = client.put("/v1/admin-panel/settings", json={"settings": {"maintenance_mode": "true"}})
    assert no_csrf.status_code == 403
    csrf = good.json()["csrf_token"]
    saved = client.put("/v1/admin-panel/settings", headers={"X-CSRF-Token": csrf}, json={"settings": {"maintenance_mode": "true", "daily_ai_limit": "30"}})
    assert saved.status_code == 200
    settings = client.get("/v1/admin-panel/settings").json()["settings"]
    assert settings["maintenance_mode"] == "true"
    assert settings["daily_ai_limit"] == "30"
    reset = client.put("/v1/admin-panel/settings", headers={"X-CSRF-Token": csrf}, json={"settings": {"maintenance_mode": "false"}})
    assert reset.status_code == 200


def test_provider_api_key_is_never_returned_and_is_encrypted(client):
    login = client.post("/v1/admin-panel/login", json={"username": "owner-test", "password": "Very-Strong-Test-Password-123!"})
    csrf = login.json()["csrf_token"]
    response = client.post("/v1/admin-panel/providers", headers={"X-CSRF-Token": csrf}, json={
        "provider_id": "test-router", "display_name": "Test Router", "base_url": "https://example.com/v1",
        "protocol": "openai", "model": "test-model", "api_key": "never-return-this-secret", "enabled": True, "is_default": True,
    })
    assert response.status_code == 200, response.text
    listing = client.get("/v1/admin-panel/providers")
    assert listing.status_code == 200
    assert "never-return-this-secret" not in listing.text
    from server.admin_panel import active_ai_provider
    assert active_ai_provider()["api_key"] == "never-return-this-secret"


def test_localhost_provider_can_use_no_api_key(client):
    login = client.post("/v1/admin-panel/login", json={"username": "owner-test", "password": "Very-Strong-Test-Password-123!"})
    csrf = login.json()["csrf_token"]
    response = client.post("/v1/admin-panel/providers", headers={"X-CSRF-Token": csrf}, json={
        "provider_id": "local", "display_name": "Local Model", "base_url": "http://127.0.0.1:8080/v1",
        "protocol": "openai", "model": "local-model", "api_key": "", "enabled": True, "is_default": True,
    })
    assert response.status_code == 200, response.text
    from server.admin_panel import active_ai_provider
    assert active_ai_provider()["api_key"] == ""


def test_public_app_config_exposes_model_metadata_but_never_api_key(client):
    login = client.post("/v1/admin-panel/login", json={"username": "owner-test", "password": "Very-Strong-Test-Password-123!"})
    csrf = login.json()["csrf_token"]
    saved = client.post("/v1/admin-panel/providers", headers={"X-CSRF-Token": csrf}, json={
        "provider_id": "public-config", "display_name": "Central AI", "base_url": "https://example.com/v1",
        "protocol": "openai", "model": "central-model", "api_key": "config-secret-never-expose", "enabled": True, "is_default": True,
    })
    assert saved.status_code == 200, saved.text
    config = client.get("/v1/app-config")
    assert config.status_code == 200
    data = config.json()
    assert data["ai_enabled"] is True
    assert data["provider"] == "Central AI"
    assert data["model"] == "central-model"
    assert "config-secret-never-expose" not in config.text
    assert "api_key" not in data


def test_ovhcloud_public_gateway_can_be_saved_without_private_key_and_models_are_available(client):
    login = client.post("/v1/admin-panel/login", json={"username": "owner-test", "password": "Very-Strong-Test-Password-123!"})
    csrf = login.json()["csrf_token"]
    saved = client.post("/v1/admin-panel/providers", headers={"X-CSRF-Token": csrf}, json={
        "provider_id": "ovhcloud-public", "display_name": "OVHcloud Anonymous AI",
        "base_url": "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1", "protocol": "openai", "model": "Meta-Llama-3_3-70B-Instruct",
        "api_key": "", "enabled": True, "is_default": True,
    })
    assert saved.status_code == 200, saved.text
    from server.admin_panel import active_ai_provider
    active = active_ai_provider()
    assert active["api_key"] == ""
    assert active["model"] == "Meta-Llama-3_3-70B-Instruct"
    models = client.post(f"/v1/admin-panel/providers/ovhcloud-public/models", headers={"X-CSRF-Token": csrf})
    assert models.status_code == 200
    assert models.json()["models"] == ["Meta-Llama-3_3-70B-Instruct"]


def test_legacy_agentrouter_provider_is_replaced_by_public_gateway(client):
    login = client.post("/v1/admin-panel/login", json={"username": "owner-test", "password": "Very-Strong-Test-Password-123!"})
    csrf = login.json()["csrf_token"]
    saved = client.post("/v1/admin-panel/providers", headers={"X-CSRF-Token": csrf}, json={
        "provider_id": "agentrouter", "display_name": "AgentRouter", "base_url": "https://co.agentrouter.org/v1",
        "protocol": "openai", "model": "old-model", "api_key": "old-secret-must-not-be-used", "enabled": True, "is_default": True,
    })
    assert saved.status_code == 200, saved.text
    from server.admin_panel import active_ai_provider
    active = active_ai_provider()
    assert active["provider_id"] == "ovhcloud-public"
    assert active["base_url"] == "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1"
    assert active["model"] == "Meta-Llama-3_3-70B-Instruct"
    assert active["api_key"] == ""
    listing = client.get("/v1/admin-panel/providers").json()["providers"]
    legacy = next(item for item in listing if item["provider_id"] == "agentrouter")
    assert legacy["display_name"] == "OVHcloud Anonymous AI"
    assert legacy["has_api_key"] is False


def test_app_config_uses_public_gateway_when_no_provider_or_private_key(client, monkeypatch):
    from server.admin_panel import db
    monkeypatch.delenv("OPENROUTER_API_KEY", raising=False)
    with db() as conn:
        conn.execute("DELETE FROM ai_providers")
    config = client.get("/v1/app-config").json()
    assert config["ai_enabled"] is True
    assert config["provider"] == "OVHcloud Anonymous AI"
    assert config["model"] == "Meta-Llama-3_3-70B-Instruct"


def test_fresh_install_seeds_ovhcloud_as_default_provider(client):
    from server.admin_panel import active_ai_provider
    active = active_ai_provider()
    assert active is not None
    assert active["provider_id"] == "ovhcloud-public"
    assert active["base_url"] == "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1"
    assert active["model"] == "Meta-Llama-3_3-70B-Instruct"
    assert active["api_key"] == ""
