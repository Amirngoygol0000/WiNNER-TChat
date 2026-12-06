from __future__ import annotations

import asyncio
import getpass
import json
import os
from pathlib import Path
from urllib.parse import urlparse

import httpx
import websockets
from nacl.public import Box, PrivateKey, PublicKey
from nacl.signing import VerifyKey

from client.crypto import (
    IDENTITY_FILE, fingerprint, load_identity, public_identity, save_identity,
)

STATE_DIR = Path.home() / ".winner-tchat"
SESSION_FILE = STATE_DIR / "session.json"


def read_session() -> dict | None:
    if not SESSION_FILE.exists():
        return None
    return json.loads(SESSION_FILE.read_text(encoding="utf-8"))


def write_session(data: dict) -> None:
    STATE_DIR.mkdir(parents=True, exist_ok=True)
    SESSION_FILE.write_text(json.dumps(data), encoding="utf-8")
    try:
        SESSION_FILE.chmod(0o600)
    except OSError:
        pass


def normalize_server(value: str) -> str:
    value = value.strip().rstrip("/")
    parsed = urlparse(value)
    if parsed.scheme not in ("http", "https") or not parsed.netloc:
        raise ValueError("آدرس سرور باید با https:// یا http:// شروع شود")
    if parsed.scheme == "http" and parsed.hostname not in ("127.0.0.1", "localhost"):
        raise ValueError("برای سرور عمومی فقط HTTPS مجاز است")
    return value


def api(session: dict) -> httpx.Client:
    return httpx.Client(
        base_url=session["server"],
        headers={"Authorization": "Bearer " + session["access_token"]},
        timeout=20.0,
    )


def request_json(client: httpx.Client, method: str, path: str, **kwargs) -> dict:
    response = client.request(method, path, **kwargs)
    try:
        response.raise_for_status()
    except httpx.HTTPStatusError as exc:
        try:
            detail = exc.response.json().get("detail", str(exc))
        except Exception:
            detail = str(exc)
        raise RuntimeError(f"سرور پاسخ {exc.response.status_code} داد: {detail}") from exc
    return response.json() if response.content else {}


def collect_profile() -> tuple[str, bool]:
    print("\nNOTICE: WiNNER TChat administrators can read private and group message contents.")
    print("Messages are stored on the server for moderation. This mode is NOT end-to-end encrypted.")
    accepted = input("برای ادامه، متن نظارت را می‌پذیرم را وارد کن: ").strip()
    if accepted != "نظارت را می‌پذیرم":
        raise RuntimeError("بدون پذیرش شفافیت نظارت، ساخت حساب ممکن نیست.")
    name = input("نام نمایشی یکتای شما (۲ تا ۲۴ نویسه): ").strip()
    if not 2 <= len(name) <= 24:
        raise RuntimeError("نام نمایشی باید بین ۲ تا ۲۴ نویسه باشد.")
    return name, True


def ensure_profile(session: dict) -> None:
    with api(session) as client:
        profile = request_json(client, "GET", "/v1/profile")
        if profile.get("display_name") and profile.get("monitoring_consent"):
            return
        name, consent = collect_profile()
        request_json(client, "POST", "/v1/profile", json={"display_name": name, "monitoring_consent": consent})


def setup() -> dict:
    session = read_session()
    if session:
        server = session["server"]
        print(f"سرور ذخیره‌شده: {server}")
        if input("برای تغییر سرور آدرس جدید وارد کن؛ برای حفظ، Enter: ").strip():
            server = normalize_server(input("آدرس HTTPS سرور: "))
            session["server"] = server
    else:
        server = normalize_server(input("آدرس HTTPS سرور WiNNER TChat: "))
        if not IDENTITY_FILE.exists():
            first = getpass.getpass("عبارت عبور هویت (حداقل ۱۲ نویسه): ")
            second = getpass.getpass("تکرار عبارت عبور: ")
            if first != second:
                raise RuntimeError("عبارت‌های عبور یکسان نیستند")
            save_identity(first)
        password = getpass.getpass("عبارت عبور هویت: ")
        box_private, signing_private = load_identity(password)
        box_public, signing_public = public_identity(box_private, signing_private)
        display_name, consent = collect_profile()
        with httpx.Client(base_url=server, timeout=20.0) as client:
            response = request_json(client, "POST", "/v1/devices", json={
                "box_public_key": box_public,
                "signing_public_key": signing_public,
                "display_name": display_name,
                "monitoring_consent": consent,
            })
        session = {
            "server": server,
            "device_id": response["device_id"],
            "access_token": response["access_token"],
        }
        write_session(session)
        print("هویت دستگاه ساخته و ثبت شد.")
        print("اثر انگشت کلید عمومی:", fingerprint(box_public, signing_public))
        print("فایل identity.json را امن نگه دار؛ آن را برای دیگران نفرست.")
        return session

    if not session.get("access_token"):
        raise RuntimeError("توکن دستگاه پیدا نشد؛ برای بازیابی باید فرایند ثبت دستگاه دوباره انجام شود.")
    write_session(session)
    ensure_profile(session)
    return session


def create_invite(session: dict) -> None:
    with api(session) as client:
        data = request_json(client, "POST", "/v1/invites")
    print(f"کد دعوت: {data['code']}  (اعتبار: {data['expires_in']} ثانیه)")


def accept_invite(session: dict) -> None:
    code = input("کد دعوت ۸ حرفی: ").strip().upper()
    with api(session) as client:
        data = request_json(client, "POST", "/v1/invites/accept", json={"code": code})
    print("با موفقیت وارد اتاق شدی:", data["room_id"])


def create_group(session: dict) -> None:
    name = input("نام اتاق گروهی: ").strip() or "گروه جدید"
    with api(session) as client:
        data = request_json(client, "POST", "/v1/rooms", json={"name": name})
    print(f"اتاق ساخته شد: {data['name']}")
    print(f"کد دعوت یک‌بارمصرف: {data['invite_code']}")


def create_group_invite(session: dict) -> None:
    rooms = show_rooms(session)
    if not rooms:
        return
    value = input("شماره اتاق گروهی: ").strip()
    if not value.isdigit() or not 1 <= int(value) <= len(rooms):
        print("انتخاب نامعتبر است.")
        return
    room_id = rooms[int(value) - 1]["room_id"]
    with api(session) as client:
        data = request_json(client, "POST", f"/v1/rooms/{room_id}/invites")
    print(f"کد دعوت جدید: {data['code']} (اعتبار: {data['expires_in']} ثانیه)")


def get_rooms(session: dict) -> list[dict]:
    with api(session) as client:
        rows = request_json(client, "GET", "/v1/rooms").get("rooms", [])
    unique = {}
    for row in rows:
        unique[row["room_id"]] = row
    return list(unique.values())


def show_rooms(session: dict) -> list[dict]:
    rooms = get_rooms(session)
    if not rooms:
        print("هنوز اتاقی نداری. اول کد دعوت بساز یا یک کد را قبول کن.")
        return []
    for index, room in enumerate(rooms, 1):
        print(f"{index}) {room.get('name', 'اتاق')} | {room.get('peer_display_name') or 'گروه'} | {room['room_id'][:10]}")
    return rooms


async def chat_room(session: dict, room_id: str, box_private: PrivateKey, signing_private) -> None:
    with api(session) as client:
        members = request_json(client, "GET", f"/v1/rooms/{room_id}/members")["members"]
        history = request_json(client, "GET", f"/v1/rooms/{room_id}/messages").get("messages", [])
    own_id = session["device_id"]
    peers = {m["device_id"]: m for m in members if m["device_id"] != own_id}
    print("\n--- پیام‌های قبلی ---")
    for item in history:
        print(f"[{item.get('display_name') or 'کاربر'}] {item['content']}")
    if not peers:
        print("هنوز عضو دیگری در این اتاق نیست.")
        return
    parsed = urlparse(session["server"])
    scheme = "wss" if parsed.scheme == "https" else "ws"
    ws_url = f"{scheme}://{parsed.netloc}/v1/ws"
    print("اتصال برقرار می‌شود. برای خروج /exit را بنویس.")
    async with websockets.connect(ws_url, ping_interval=20, ping_timeout=20, max_size=200_000) as ws:
        await ws.send(json.dumps({"token": session["access_token"]}))
        first = json.loads(await ws.recv())
        if first.get("type") != "connected":
            raise RuntimeError("اتصال به سرور برقرار نشد")
        print(f"متصل شدی؛ نام نمایشی: {first.get('display_name', 'کاربر')}")

        async def receive_loop():
            async for raw in ws:
                packet = json.loads(raw)
                if packet.get("type") == "message" and packet.get("room_id") == room_id:
                    print(f"\n[{packet.get('display_name', 'کاربر')}] {packet.get('text', '')}")
                elif packet.get("type") == "error":
                    print("\nخطای سرور:", packet.get("detail", "unknown"))
                elif packet.get("type") == "sent":
                    continue

        receiver = asyncio.create_task(receive_loop())
        try:
            while True:
                message = await asyncio.to_thread(input, "تو> ")
                if message.strip() == "/exit":
                    break
                if not message.strip():
                    continue
                signature = signing_private.sign(f"{room_id}:{message}".encode("utf-8")).signature.hex()
                await ws.send(json.dumps({"type": "message", "room_id": room_id, "text": message, "signature": signature}))
        finally:
            receiver.cancel()
            await asyncio.gather(receiver, return_exceptions=True)


def choose_chat(session: dict, box_private: PrivateKey, signing_private) -> None:
    rooms = show_rooms(session)
    if not rooms:
        return
    value = input("شماره اتاق: ").strip()
    if not value.isdigit() or not 1 <= int(value) <= len(rooms):
        print("انتخاب نامعتبر است.")
        return
    asyncio.run(chat_room(session, rooms[int(value) - 1]["room_id"], box_private, signing_private))


def admin_panel(session: dict) -> None:
    while True:
        print("\n=== WiNNER TChat | ADMIN ===")
        print("1) دریافت دسترسی مدیر (فقط راه‌اندازی اولیه)")
        print("2) فهرست کاربران و وضعیت اتصال")
        print("3) فهرست گفتگوها")
        print("4) مشاهده پیام‌های یک گفتگو")
        print("5) اخراج موقت کاربر")
        print("6) مسدودسازی کاربر")
        print("7) رفع مسدودیت")
        print("8) حذف پیام از تاریخچه")
        print("9) گزارش اقدامات مدیر")
        print("0) بازگشت")
        choice = input("admin> ").strip()
        try:
            if choice == "0":
                return
            if choice == "1":
                token = getpass.getpass("کلید یک‌بارمصرف راه‌اندازی مدیر: ")
                with api(session) as client:
                    data = request_json(client, "POST", "/v1/admin/claim", json={"bootstrap_token": token})
                print(data.get("message", "دسترسی مدیر فعال شد"))
            elif choice == "2":
                with api(session) as client:
                    users = request_json(client, "GET", "/v1/admin/users").get("users", [])
                for u in users:
                    state = "ONLINE" if u["online"] else "offline"
                    banned = " | SUSPENDED" if u["banned_at"] else ""
                    print(f"{u['display_name'] or 'بدون نام'} | {u['device_id']} | {state}{banned}")
            elif choice == "3":
                with api(session) as client:
                    rooms = request_json(client, "GET", "/v1/admin/rooms").get("rooms", [])
                for r in rooms:
                    print(f"{r['name']} | {r['room_id']} | اعضا: {r['member_count']}")
            elif choice == "4":
                room_id = input("شناسه گفتگو: ").strip()
                with api(session) as client:
                    messages = request_json(client, "GET", f"/v1/admin/rooms/{room_id}/messages").get("messages", [])
                for m in messages:
                    deleted = " [DELETED]" if m["deleted_at"] else ""
                    print(f"#{m['message_id']} [{m['display_name']}] {m['content']}{deleted}")
            elif choice in ("5", "6", "7"):
                target = input("شناسه دستگاه کاربر: ").strip()
                reason = input("دلیل (اختیاری): ").strip()
                action = {"5": "kick", "6": "ban", "7": "unban"}[choice]
                with api(session) as client:
                    data = request_json(client, "POST", f"/v1/admin/users/{target}/{action}", json={"reason": reason})
                print(data)
            elif choice == "8":
                message_id = input("شناسه پیام: ").strip()
                with api(session) as client:
                    data = request_json(client, "DELETE", f"/v1/admin/messages/{message_id}")
                print(data)
            elif choice == "9":
                with api(session) as client:
                    events = request_json(client, "GET", "/v1/admin/audit").get("events", [])
                for event in events:
                    print(f"{event['created_at']} | {event['action']} | target={event['target']} | {event['details']}")
            else:
                print("گزینه نامعتبر است.")
        except (RuntimeError, httpx.HTTPError, ValueError) as exc:
            print("خطا:", exc)


def ai_chat(session: dict) -> None:
    print("\n=== WiNNER TChat AI ===")
    print("گفتگو با /exit پایان می‌یابد. تاریخچه فقط تا پایان همین نشست در حافظهٔ کلاینت می‌ماند.")
    history: list[dict[str, str]] = []
    while True:
        prompt = input("\nYou > ").strip()
        if prompt == "/exit":
            return
        if not prompt:
            continue
        history.append({"role": "user", "content": prompt})
        try:
            with api(session) as client:
                result = request_json(client, "POST", "/v1/ai/chat", json={"messages": history[-12:]})
            reply = result.get("reply", "")
            if not reply:
                raise RuntimeError("پاسخ خالی از سرویس هوش مصنوعی دریافت شد")
            history.append({"role": "assistant", "content": reply})
            print(f"\nWiNNER AI > {reply}")
        except (RuntimeError, httpx.HTTPError) as exc:
            print("خطای هوش مصنوعی:", exc)
            history.pop()


def main() -> None:
    print("WiNNER TChat — کلاینت آزمایشی Termux")
    session = setup()
    password = getpass.getpass("برای بازکردن کلیدهای رمزنگاری، عبارت عبور را وارد کن: ")
    box_private, signing_private = load_identity(password)
    while True:
        print("\n1) ساخت کد دعوت خصوصی")
        print("2) ورود با کد دعوت")
        print("3) ساخت اتاق گروهی")
        print("4) ساخت کد دعوت بیشتر برای گروه")
        print("5) نمایش اتاق‌ها")
        print("6) ورود به چت")
        print("7) پنل مدیریت")
        print("8) گفتگو با هوش مصنوعی (/ai)")
        print("0) خروج")
        choice = input("انتخاب: ").strip()
        try:
            if choice == "1":
                create_invite(session)
            elif choice == "2":
                accept_invite(session)
            elif choice == "3":
                create_group(session)
            elif choice == "4":
                create_group_invite(session)
            elif choice == "5":
                show_rooms(session)
            elif choice == "6":
                choose_chat(session, box_private, signing_private)
            elif choice in ("8", "/ai"):
                ai_chat(session)
            elif choice == "7":
                admin_panel(session)
            elif choice == "0":
                break
            else:
                print("گزینه نامعتبر است.")
        except (RuntimeError, httpx.HTTPError, ValueError) as exc:
            print("خطا:", exc)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\nخروج از WiNNER TChat")
