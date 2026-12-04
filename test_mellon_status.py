import importlib.util, json, os, re

import pytest

spec = importlib.util.spec_from_file_location(
    "mellon_status", os.path.join(os.path.dirname(__file__), "mellon-status.py"))
st = importlib.util.module_from_spec(spec)
spec.loader.exec_module(st)

UP = {"mellond": "active", "mellon-forward": "active", "mellon-ctl": "active",
      "mellon-wallet": "active", "mellon-sudo-agent": "active"}
PHONE = {"foreground": True, "awake": True, "charging": True, "battery": 67}
DUMP = """    topResumedActivity=ActivityRecord{232648753 u0 app.kotibot.mellon/.MainActivity t105}
  mWakefulness=Awake
  AC powered: true
  USB powered: false
  level: 67
  Capacity level: -1
"""


def found(units=None, device="device", phone=PHONE, agent=True, wallet=False):
    return {"units": {**UP, **(units or {})}, "device": device, "phone": phone,
            "agent": agent, "wallet": wallet}


def rows(result):
    return {r["id"]: r["state"] for r in result["rows"]}


def test_ready():
    r = st.evaluate(found(), ["pigate-sudo"], True)
    assert r["state"] == "ready" and set(rows(r).values()) == {"ok"}
    assert r["servers"] == ["pigate-sudo"] and r["canShowApp"] and not r["canUnlock"]


def test_wallet_unlock_offered_only_when_it_can_work():
    assert st.evaluate(found(wallet=True), wallet_enrolled=True)["canUnlock"]
    assert not st.evaluate(found(wallet=True))["canUnlock"]
    away = {**PHONE, "foreground": False}
    assert not st.evaluate(found(wallet=True, phone=away), wallet_enrolled=True)["canUnlock"]


def test_a_dark_screen_is_still_ready():
    r = st.evaluate(found(wallet=True, phone={**PHONE, "awake": False}), wallet_enrolled=True)
    assert r["state"] == "ready" and r["canUnlock"]
    assert {x["id"]: x["detail"] for x in r["rows"]}["app"] == "Ready, screen off"


@pytest.mark.parametrize("phone", [{**PHONE, "foreground": False}, None])
def test_app_not_usable(phone):
    r = st.evaluate(found(phone=phone))
    assert r["state"] == "attention" and rows(r)["app"] == "warn"
    assert rows(r)["ctl"] == "off" and rows(r)["key"] == "ok"


@pytest.mark.parametrize("device,state", [(None, "nophone"), ("unauthorized", "attention"),
                                          ("offline", "attention"), ("several", "attention")])
def test_phone_states(device, state):
    r = st.evaluate(found(device=device, phone=None))
    assert r["state"] == state and not r["canShowApp"]


@pytest.mark.parametrize("unit", list(UP))
def test_any_dead_service_is_a_fault(unit):
    assert st.evaluate(found({unit: "failed"}))["state"] == "fault"


def test_optional_services_may_be_absent_but_core_ones_may_not():
    r = st.evaluate(found({"mellon-ctl": None, "mellon-wallet": None, "mellon-sudo-agent": None}),
                    ["pigate-sudo"])
    assert r["state"] == "ready" and r["servers"] == []
    assert set(rows(r)) == {"phone", "app", "key", "forward"}
    assert st.evaluate(found({"mellond": None}))["state"] == "fault"


def test_agent_without_key():
    r = st.evaluate(found(agent=False))
    assert r["state"] == "attention" and rows(r)["agent"] == "warn"


def test_parsers():
    text = ("Id=mellond.service\nLoadState=loaded\nActiveState=active\n\n"
            "Id=mellon-ctl.service\nLoadState=not-found\nActiveState=inactive\n")
    assert st.parse_units(text) == {"mellond": "active", "mellon-ctl": None}
    two = "List of devices attached\nAAA\tdevice\nBBB\tunauthorized\n"
    assert st.parse_devices(two) == "several"
    assert st.parse_devices(two, "BBB") == "unauthorized"
    assert st.parse_devices(two, "CCC") is None
    assert st.parse_devices("List of devices attached\n\n") is None
    assert st.parse_phone(DUMP) == PHONE
    other = DUMP.replace("app.kotibot.mellon/", "com.android.launcher3/")
    assert not st.parse_phone(other)["foreground"]
    # As reported by the Pixel XL with the screen off.
    dozing = ("  ResumedActivity: ActivityRecord{238521105 u0 app.kotibot.mellon/.MainActivity t121}\n"
              "  mWakefulness=Dozing\n")
    parsed = st.parse_phone(dozing)
    assert parsed["foreground"] and not parsed["awake"]


def test_probe_leaves_adb_alone_while_the_forward_is_down():
    calls = []

    def fake(args, env=None, timeout=8):
        calls.append(args)
        if args[0] == "systemctl":
            return 0, "Id=mellon-forward.service\nLoadState=loaded\nActiveState=inactive\n", ""
        return 1, "", ""

    st.probe(fake)
    assert [c[0] for c in calls] == ["systemctl", "systemctl"]


@pytest.mark.parametrize("daemon,system_calls", [("active", 0), ("failed", 1)])
def test_restart_touches_the_system_daemon_only_when_down(daemon, system_calls):
    calls = []

    def fake(args, env=None, timeout=8):
        calls.append(args)
        if args[1] == "show":
            return 0, f"Id=mellond.service\nLoadState=loaded\nActiveState={daemon}\n", ""
        if args[1:3] == ["--user", "show"]:
            return 0, "Id=mellon-forward.service\nLoadState=loaded\nActiveState=active\n", ""
        return 0, "", ""

    st.restart(fake)
    assert ["systemctl", "--user", "restart", "mellon-forward"] in calls
    assert calls.count(["systemctl", "restart", "mellond"]) == system_calls


def test_server_names(tmp_path, monkeypatch):
    conf = tmp_path / "mellon-sudo.conf"
    conf.write_text("Host a-sudo b-sudo\n  ForwardAgent /x\nHost a-sudo\n  HostName h\n"
                    "Host * -oProxyCommand=x bad;name\n")
    assert st.server_aliases(str(conf)) == ["a-sudo", "b-sudo"]
    assert st.server_aliases(str(tmp_path / "none")) == []
    monkeypatch.setattr(st, "server_aliases", lambda: ["a-sudo"])
    st.check_alias("a-sudo")
    for bad in ("c-sudo", "a-sudo;id", "-v"):
        with pytest.raises(SystemExit):
            st.check_alias(bad)


def test_terminal_choice():
    have = {"konsole": "/usr/bin/konsole"}
    assert st.terminal_command(["x"], have.get) == ["/usr/bin/konsole", "-e", "x"]
    with pytest.raises(SystemExit):
        st.terminal_command(["x"], {}.get)


def test_unknown_commands_are_refused():
    for argv in (["m"], ["m", "rm"], ["m", "status", "x"], ["m", "notify", "hello"]):
        with pytest.raises(SystemExit):
            st.main(argv)


def test_adb_is_the_one_the_forward_unit_uses(tmp_path, monkeypatch):
    monkeypatch.setattr(st, "HOME", str(tmp_path))
    monkeypatch.setattr(st.shutil, "which", lambda name: "/usr/bin/adb")
    assert st.adb_path() == "/usr/bin/adb"
    own = tmp_path / "platform-tools" / "adb"
    own.parent.mkdir()
    own.write_text("")
    own.chmod(0o755)
    assert st.adb_path() == str(own)


def test_widget_and_helper_agree():
    base = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                        "plasmoid", "app.kotibot.mellon.tray")
    with open(os.path.join(base, "metadata.json")) as f:
        meta = json.load(f)
    assert meta["KPlugin"]["Id"] == os.path.basename(base)
    assert meta["X-Plasma-API-Minimum-Version"] == "6.0"
    assert meta["X-Plasma-NotificationAreaCategory"]
    with open(os.path.join(base, "contents", "ui", "main.qml")) as f:
        qml = f.read()
    sent = {c.split()[0] for c in re.findall(r'root\.act\("([^"]+)"', qml)}
    assert sent == {"show-app", "unlock-wallet", "restart", "log", "open-ssh"}
    assert all(f'"{c}"' in open(spec.origin).read() for c in sent)
    for state in st.NOTES:
        assert os.path.exists(os.path.join(base, "contents", "icons", f"badge-{state}.svg"))


def test_tray_mark_is_a_single_colour_icon_with_its_licence():
    icons = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                         "plasmoid", "app.kotibot.mellon.tray", "contents", "icons")
    with open(os.path.join(icons, "mark.svg")) as f:
        svg = f.read()
    assert 'viewBox="0 0 256 256"' in svg and 'fill="#000000"' in svg
    assert svg.count("<path ") == 1 and "Phosphor" in svg
    with open(os.path.join(icons, "LICENSE.phosphor")) as f:
        assert "Copyright (c) 2023 Phosphor Icons" in f.read()


def test_waiting_needs_a_recently_touched_file(tmp_path):
    path = tmp_path / "waiting"
    assert not st.is_waiting(path)
    path.touch()
    assert st.is_waiting(path)
    old = os.stat(path).st_mtime - st.WAITING_FRESH - 1
    os.utime(path, (old, old))
    assert not st.is_waiting(path)


def test_watch_returns_on_a_change_or_at_the_limit():
    ticks = iter(range(100))
    seen = iter([False, False, True])
    assert st.watch_waiting(False, read=lambda: next(seen), sleep=lambda s: None, clock=lambda: next(ticks))
    assert not st.watch_waiting(False, limit=3, read=lambda: False, sleep=lambda s: None,
                                clock=lambda: next(ticks))
