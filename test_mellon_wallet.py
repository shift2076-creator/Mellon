import importlib.util
import socket
import struct
import subprocess
import threading

import pytest

spec = importlib.util.spec_from_file_location("wallet", "mellon-wallet.py")
wallet = importlib.util.module_from_spec(spec)
spec.loader.exec_module(wallet)


@pytest.fixture
def forward_env(tmp_path, monkeypatch):
    path = tmp_path / "forward.env"
    monkeypatch.setattr(wallet, "FORWARD_ENV", str(path))
    monkeypatch.delenv("ANDROID_SERIAL", raising=False)
    return path


@pytest.mark.parametrize("text, serial", [
    ("ANDROID_SERIAL=ABC123\n", "ABC123"),
    ('# pin\n ANDROID_SERIAL="ABC123" \n', "ABC123"),
    ("ANDROID_SERIAL=old\nANDROID_SERIAL=new\n", "new"),
    ("#ANDROID_SERIAL=ABC123\nOTHER=1\nANDROID_SERIAL=\n", None),
])
def test_serial_comes_from_forward_env(forward_env, text, serial):
    forward_env.write_text(text)
    env = wallet.adb_env()
    assert env.get("ANDROID_SERIAL") == serial
    assert "OTHER" not in env


def test_serial_already_set_wins(forward_env, monkeypatch):
    forward_env.write_text("ANDROID_SERIAL=file\n")
    monkeypatch.setenv("ANDROID_SERIAL", "shell")
    assert wallet.adb_env()["ANDROID_SERIAL"] == "shell"


def test_no_file_pins_nothing(forward_env):
    assert "ANDROID_SERIAL" not in wallet.adb_env()


def test_both_adb_calls_use_the_pinned_serial(forward_env, monkeypatch):
    forward_env.write_text("ANDROID_SERIAL=ABC123\n")
    seen = []

    def fake(cmd, **kw):
        seen.append((cmd[1:3], kw["env"]["ANDROID_SERIAL"]))
        return subprocess.CompletedProcess(cmd, 0, "1234\n", "")

    monkeypatch.setattr(wallet.subprocess, "run", fake)
    monkeypatch.setattr(wallet, "exchange", lambda port, request: b"ok")
    assert wallet.with_phone(b"P") == b"ok"
    assert seen == [(["forward", "tcp:0"], "ABC123"), (["forward", "--remove"], "ABC123")]


def test_request_code_is_announced_before_the_phone_is_asked():
    events = []

    class Stop(Exception):
        pass

    def phone(request):
        events.append(("phone", request))
        raise Stop

    with pytest.raises(Stop):
        wallet.phone_unlock(b"blob", phone, lambda summary, body: events.append(("note", body)))
    assert [e[0] for e in events] == ["note", "phone"]
    public = events[1][1][1 + 2 + len(b"blob") + 2:]
    assert events[0][1].endswith(wallet.short_code(public))


@pytest.mark.parametrize("error", [OSError("no busctl"), subprocess.TimeoutExpired("busctl", 20)])
def test_a_failed_notification_is_ignored(monkeypatch, error):
    def broken(*args):
        raise error

    monkeypatch.setattr(wallet, "busctl", broken)
    wallet.notify("s", "b")


@pytest.mark.parametrize("message, status", [
    (wallet.PHONE_BUSY, wallet.PHONE_AWAY),  # watch retries
    ("cancelled", None),                     # watch stays quiet
])
def test_only_a_busy_phone_is_retried(message, status):
    server = socket.socket()
    server.bind(("127.0.0.1", 0))
    server.listen(1)

    def phone():
        with server, server.accept()[0] as client:
            client.recv(64)
            client.sendall(struct.pack(">BH", 1, len(message)) + message.encode())

    thread = threading.Thread(target=phone, daemon=True)
    thread.start()
    with pytest.raises(SystemExit) as stop:
        wallet.exchange(server.getsockname()[1], b"U")
    thread.join(5)
    if status:
        assert stop.value.code == status
    else:
        assert "phone said: cancelled" in stop.value.code


def test_busy_text_matches_the_app():
    with open("app/src/main/java/app/kotibot/mellon/WalletUnlock.kt") as f:
        assert f'BUSY_REPLY = "{wallet.PHONE_BUSY}"' in f.read()


@pytest.mark.parametrize("status, retracted", [
    (wallet.PHONE_AWAY, [42]),     # busy or away: the code matches no prompt
    ("STOP: phone said: x", []),   # a prompt may have been shown
])
def test_notification_is_closed_only_when_no_prompt_was_shown(status, retracted):
    closed = []

    def phone(request):
        raise SystemExit(status)

    with pytest.raises(SystemExit):
        wallet.phone_unlock(b"blob", phone, lambda s, b: 42, closed.append)
    assert closed == retracted


@pytest.mark.parametrize("result, note", [
    ((0, "u 42"), 42), ((1, "u 42"), None), ((1, "Call failed: no service"), None), ((0, ""), None),
])
def test_notify_returns_the_id_when_there_is_one(monkeypatch, result, note):
    monkeypatch.setattr(wallet, "busctl", lambda *args: result)
    assert wallet.notify("s", "b") == note


def test_dismiss_closes_by_id_and_ignores_none(monkeypatch):
    calls = []
    monkeypatch.setattr(wallet, "busctl", lambda *args: calls.append(args))
    wallet.dismiss(None)
    wallet.dismiss(42)
    assert [c[-3:] for c in calls] == [("CloseNotification", "u", "42")]
