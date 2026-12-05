import os
import secrets
import tempfile

os.environ["JWT_SECRET"] = secrets.token_hex(32)
_tmp = tempfile.TemporaryDirectory()
os.environ["DATABASE_PATH"] = os.path.join(_tmp.name, "test.db")

from fastapi.testclient import TestClient
from nacl.signing import SigningKey
from server.main import app, startup

client = TestClient(app)
startup()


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


def test_group_room_invites_multiple_members():
    owner, _ = enroll()
    created = client.post("/v1/rooms", headers=auth(owner["access_token"]), json={"name": "Friends"})
    assert created.status_code == 201
    payload = created.json()
    assert payload["name"] == "Friends"
    assert len(payload["invite_code"]) == 8
    second, _ = enroll()
    accepted = client.post("/v1/invites/accept", headers=auth(second["access_token"]), json={"code": payload["invite_code"]})
    assert accepted.status_code == 200
    assert accepted.json()["room_id"] == payload["room_id"]
    invite_again = client.post(f"/v1/rooms/{payload['room_id']}/invites", headers=auth(second["access_token"]))
    assert invite_again.status_code == 201
    third, _ = enroll()
    accepted_third = client.post("/v1/invites/accept", headers=auth(third["access_token"]), json={"code": invite_again.json()["code"]})
    assert accepted_third.status_code == 200
    members = client.get(f"/v1/rooms/{payload['room_id']}/members", headers=auth(owner["access_token"]))
    assert members.status_code == 200
    assert len(members.json()["members"]) == 3


def test_non_member_cannot_get_room_members():
    owner, _ = enroll()
    created = client.post("/v1/rooms", headers=auth(owner["access_token"]), json={})
    outsider, _ = enroll()
    response = client.get(f"/v1/rooms/{created.json()['room_id']}/members", headers=auth(outsider["access_token"]))
    assert response.status_code == 404


def test_voice_token_requires_server_configuration():
    owner, _ = enroll()
    created = client.post("/v1/rooms", headers=auth(owner["access_token"]), json={})
    response = client.post(f"/v1/rooms/{created.json()['room_id']}/voice-token", headers=auth(owner["access_token"]))
    assert response.status_code == 503


def test_group_ciphertexts_are_delivered_only_to_their_recipient():
    owner, owner_signing = enroll()
    created = client.post("/v1/rooms", headers=auth(owner["access_token"]), json={"name": "Relay test"})
    room_id = created.json()["room_id"]
    second, _ = enroll()
    accepted = client.post("/v1/invites/accept", headers=auth(second["access_token"]), json={"code": created.json()["invite_code"]})
    assert accepted.status_code == 200
    third, _ = enroll()
    invite = client.post(f"/v1/rooms/{room_id}/invites", headers=auth(owner["access_token"]))
    accepted_third = client.post("/v1/invites/accept", headers=auth(third["access_token"]), json={"code": invite.json()["code"]})
    assert accepted_third.status_code == 200

    cipher_second = "ab" * 40
    cipher_third = "cd" * 40
    packet = {
        "type": "message",
        "room_id": room_id,
        "ciphertexts": {
            second["device_id"]: {"ciphertext": cipher_second, "signature": owner_signing.sign(f"{room_id}:{cipher_second}".encode("ascii")).signature.hex()},
            third["device_id"]: {"ciphertext": cipher_third, "signature": owner_signing.sign(f"{room_id}:{cipher_third}".encode("ascii")).signature.hex()},
        },
    }
    with client.websocket_connect("/v1/ws") as ws_owner:
        ws_owner.send_json({"token": owner["access_token"]})
        assert ws_owner.receive_json()["type"] == "connected"
        with client.websocket_connect("/v1/ws") as ws_second:
            ws_second.send_json({"token": second["access_token"]})
            assert ws_second.receive_json()["type"] == "connected"
            with client.websocket_connect("/v1/ws") as ws_third:
                ws_third.send_json({"token": third["access_token"]})
                assert ws_third.receive_json()["type"] == "connected"
                ws_owner.send_json(packet)
                delivered_second = ws_second.receive_json()
                delivered_third = ws_third.receive_json()
                assert delivered_second["ciphertext"] == cipher_second
                assert delivered_third["ciphertext"] == cipher_third
                assert delivered_second["from_device_id"] == owner["device_id"]
                assert delivered_third["from_device_id"] == owner["device_id"]
