import os
import secrets
import tempfile
import pytest

os.environ["JWT_SECRET"] = secrets.token_hex(32)
os.environ["ADMIN_BOOTSTRAP_TOKEN"] = "test-bootstrap-token-" + secrets.token_hex(16)
_tmp = tempfile.TemporaryDirectory()
os.environ["DATABASE_PATH"] = os.path.join(_tmp.name, "test.db")

from fastapi.testclient import TestClient
from nacl.signing import SigningKey
from server.main import app

@pytest.fixture
def client():
    with TestClient(app) as test_client:
        yield test_client


def enroll(client, name):
    signing = SigningKey.generate()
    response = client.post("/v1/devices", json={
        "box_public_key": secrets.token_hex(32),
        "signing_public_key": bytes(signing.verify_key).hex(),
        "display_name": name,
        "monitoring_consent": True,
    })
    assert response.status_code == 201, response.text
    return response.json(), signing


def auth(token):
    return {"Authorization": f"Bearer {token}"}


def test_00_admin_routes_are_protected_and_ban_is_enforced(client):
    global ADMIN_TOKEN
    admin, _ = enroll(client, "AdminUser")
    victim, _ = enroll(client, "VictimUser")
    assert client.get("/v1/admin/users", headers=auth(victim["access_token"])).status_code == 403
    claimed = client.post("/v1/admin/claim", headers=auth(admin["access_token"]), json={"bootstrap_token": os.environ["ADMIN_BOOTSTRAP_TOKEN"]})
    assert claimed.status_code == 201
    ADMIN_TOKEN = admin["access_token"]
    users = client.get("/v1/admin/users", headers=auth(ADMIN_TOKEN))
    assert users.status_code == 200
    assert any(item["display_name"] == "VictimUser" for item in users.json()["users"])
    banned = client.post(f"/v1/admin/users/{victim['device_id']}/ban", headers=auth(ADMIN_TOKEN), json={"reason": "test"})
    assert banned.status_code == 200
    assert client.get("/v1/profile", headers=auth(victim["access_token"])).status_code == 403


def test_10_health_and_consent_gate(client):
    assert client.get("/health").json()["status"] == "ok"
    response = client.post("/v1/devices", json={
        "box_public_key": secrets.token_hex(32),
        "signing_public_key": bytes(SigningKey.generate().verify_key).hex(),
        "display_name": "NoConsent",
        "monitoring_consent": False,
    })
    assert response.status_code == 400


def test_20_unique_display_names_and_profile(client):
    first, _ = enroll(client, "UniqueName")
    second = client.post("/v1/devices", json={
        "box_public_key": secrets.token_hex(32),
        "signing_public_key": bytes(SigningKey.generate().verify_key).hex(),
        "display_name": "uniquename",
        "monitoring_consent": True,
    })
    assert second.status_code == 409
    profile = client.get("/v1/profile", headers=auth(first["access_token"]))
    assert profile.json() == {"display_name": "UniqueName", "monitoring_consent": 1}


def test_30_invite_and_message_history_visible_to_admin(client):
    owner, owner_signing = enroll(client, "Owner")
    peer, _ = enroll(client, "Peer")
    invite = client.post("/v1/invites", headers=auth(owner["access_token"]))
    assert invite.status_code == 201
    accepted = client.post("/v1/invites/accept", headers=auth(peer["access_token"]), json={"code": invite.json()["code"]})
    assert accepted.status_code == 200
    room_id = accepted.json()["room_id"]

    admin_token = ADMIN_TOKEN


    with client.websocket_connect("/v1/ws") as owner_ws:
        owner_ws.send_json({"token": owner["access_token"]})
        assert owner_ws.receive_json()["type"] == "connected"
        with client.websocket_connect("/v1/ws") as peer_ws:
            peer_ws.send_json({"token": peer["access_token"]})
            assert peer_ws.receive_json()["type"] == "connected"
            text = "hello admin-visible room"
            signature = owner_signing.sign(f"{room_id}:{text}".encode()).signature.hex()
            owner_ws.send_json({"type": "message", "room_id": room_id, "text": text, "signature": signature})
            incoming = peer_ws.receive_json()
            assert incoming["text"] == text
            assert incoming["display_name"] == "Owner"

    user_history = client.get(f"/v1/rooms/{room_id}/messages", headers=auth(peer["access_token"]))
    assert user_history.status_code == 200
    assert user_history.json()["messages"][0]["content"] == "hello admin-visible room"
    admin_history = client.get(f"/v1/admin/rooms/{room_id}/messages", headers=auth(admin_token))
    assert admin_history.status_code == 200
    assert admin_history.json()["messages"][0]["content"] == "hello admin-visible room"


