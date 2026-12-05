import os
import secrets
import tempfile

os.environ["JWT_SECRET"] = secrets.token_hex(32)
_tmp = tempfile.TemporaryDirectory()
os.environ["DATABASE_PATH"] = os.path.join(_tmp.name, "test.db")

from fastapi.testclient import TestClient
from nacl.signing import SigningKey
from server.main import app

client = TestClient(app)


def enroll():
    box_key = secrets.token_bytes(32).hex()
    signing = SigningKey.generate()
    response = client.post("/v1/devices", json={
        "box_public_key": box_key,
        "signing_public_key": bytes(signing.verify_key).hex(),
    })
    assert response.status_code == 201
    data = response.json()
    return data, signing


def auth(token):
    return {"Authorization": f"Bearer {token}"}


def test_health():
    assert client.get("/health").json()["status"] == "ok"


def test_invite_pairing_and_single_use():
    first, _ = enroll()
    second, _ = enroll()

    invite = client.post("/v1/invites", headers=auth(first["access_token"]))
    assert invite.status_code == 201
    code = invite.json()["code"]

    accepted = client.post(
        "/v1/invites/accept",
        headers=auth(second["access_token"]),
        json={"code": code},
    )
    assert accepted.status_code == 200
    room = accepted.json()["room_id"]
    assert accepted.json()["peer_device_id"] == first["device_id"]

    rooms_first = client.get("/v1/rooms", headers=auth(first["access_token"])).json()["rooms"]
    rooms_second = client.get("/v1/rooms", headers=auth(second["access_token"])).json()["rooms"]
    assert any(item["room_id"] == room for item in rooms_first)
    assert any(item["room_id"] == room for item in rooms_second)

    reused = client.post(
        "/v1/invites/accept",
        headers=auth(second["access_token"]),
        json={"code": code},
    )
    assert reused.status_code == 404


def test_cannot_accept_own_invite():
    first, _ = enroll()
    invite = client.post("/v1/invites", headers=auth(first["access_token"]))
    response = client.post(
        "/v1/invites/accept",
        headers=auth(first["access_token"]),
        json={"code": invite.json()["code"]},
    )
    assert response.status_code == 400
