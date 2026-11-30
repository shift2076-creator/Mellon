import importlib.util
import subprocess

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
