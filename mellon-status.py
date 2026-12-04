#!/usr/bin/env python3
"""Status and fixed actions for the Mellon tray widget.
status | watch-waiting 0|1 | show-app | unlock-wallet | restart | log | ssh ALIAS | open-ssh ALIAS |
notify STATE"""
import json, os, re, shutil, subprocess, sys, time

APP = "app.kotibot.mellon"
SYSTEM_UNIT = "mellond"
USER_UNITS = ("mellon-forward", "mellon-ctl", "mellon-wallet", "mellon-sudo-agent")
HOME = os.path.expanduser("~")
FORWARD_ENV = os.path.join(HOME, ".config/mellon/forward.env")  # shared with mellon-forward
WALLET_CONFIG = os.path.join(HOME, ".config/mellon/wallet.json")
WALLET_HELPER = os.path.join(HOME, ".local/libexec/mellon-wallet.py")
SERVER_CONF = os.path.join(HOME, ".ssh/mellon-sudo.conf")
WAITING_FILE = "/run/mellon/waiting"  # touched by mellond while the phone asks for a finger
WAITING_FRESH = 3  # seconds: hosts that give up stop asking and leave the file behind
ALIAS = re.compile(r"[A-Za-z0-9_][A-Za-z0-9._-]*")
NOTES = {
    "attention": ("Mellon needs attention", "Open the tray icon to see why."),
    "nophone": ("Mellon phone not connected", "sudo will ask for your password."),
    "fault": ("Mellon service problem", "Open the tray icon to see which one."),
}


def run(args, env=None, timeout=8):
    """(exit status, stdout, stderr); a missing or stuck program is status 127."""
    try:
        p = subprocess.run(args, capture_output=True, text=True, timeout=timeout, env=env)
    except (OSError, subprocess.TimeoutExpired) as e:
        return 127, "", str(e)
    return p.returncode, p.stdout, p.stderr


def adb_path() -> str:
    # The same order as mellon-forward's PATH: a second adb version would restart its server.
    own = os.path.join(HOME, "platform-tools/adb")
    return own if os.access(own, os.X_OK) else shutil.which("adb") or own


def adb_env() -> dict:
    """The environment for adb, with the phone pinned by forward.env if not already set."""
    env = dict(os.environ)
    if "ANDROID_SERIAL" in env:
        return env
    try:
        with open(FORWARD_ENV) as f:
            lines = f.read().splitlines()
    except OSError:
        return env
    for line in lines:
        name, sep, value = line.strip().partition("=")
        value = value.strip().strip("\"'")
        if sep and name == "ANDROID_SERIAL" and value:
            env[name] = value  # as in systemd, the last assignment wins
    return env


def parse_units(text: str) -> dict:
    """`systemctl show -p Id,LoadState,ActiveState` output -> {name: state or None if absent}."""
    units = {}
    for block in text.strip().split("\n\n"):
        props = dict(line.split("=", 1) for line in block.splitlines() if "=" in line)
        if "Id" in props:
            name = props["Id"].removesuffix(".service")
            units[name] = None if props.get("LoadState") == "not-found" else props.get("ActiveState")
    return units


def parse_devices(text: str, serial=None):
    """`adb devices` output -> "device", "unauthorized", "offline", "several" or None."""
    found = {}
    for line in text.splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2:
            found[parts[0]] = parts[1]
    if serial:
        return found.get(serial)
    if len(found) > 1:
        return "several"
    return next(iter(found.values()), None)


# With the screen off the dump has no topResumedActivity line, only ResumedActivity.
PHONE_QUERY = ("dumpsys activity activities | grep -m1 -E '^ *(topResumedActivity=|ResumedActivity:)'; "
               "dumpsys power | grep -m1 mWakefulness=; "
               "dumpsys battery | grep -E 'AC powered|USB powered|level:'")


def parse_phone(text: str) -> dict:
    battery = re.search(r"^\s*level: (\d+)", text, re.M)
    return {
        "foreground": bool(re.search(r"^ *(topResumedActivity=|ResumedActivity:).* " + re.escape(APP) + "/",
                                     text, re.M)),
        "awake": "mWakefulness=Awake" in text,
        "charging": bool(re.search(r"(AC|USB) powered: true", text)),
        "battery": int(battery.group(1)) if battery else None,
    }


def server_aliases(path=SERVER_CONF) -> list:
    """Host names in the Mellon ssh include, if the user has one."""
    try:
        with open(path) as f:
            lines = f.read().splitlines()
    except OSError:
        return []
    names = []
    for line in lines:
        words = line.split()
        if words and words[0].lower() == "host":
            names += [w for w in words[1:] if ALIAS.fullmatch(w) and w not in names]
    return names


def agent_socket() -> str:
    return os.path.join(os.environ.get("XDG_RUNTIME_DIR", f"/run/user/{os.getuid()}"),
                        "mellon-sudo-agent.sock")


def probe(run=run) -> dict:
    """Read-only look at the services, the phone and the wallet. Nothing here prompts."""
    show = ["show", "-p", "Id,LoadState,ActiveState"]
    units = parse_units(run(["systemctl", *show, SYSTEM_UNIT])[1])
    units.update(parse_units(run(["systemctl", "--user", *show, *USER_UNITS])[1]))
    found = {"units": units, "device": None, "phone": None, "agent": None, "wallet": None}
    # The adb server belongs to mellon-forward; asking while it is down would start a stray one.
    if units.get("mellon-forward") == "active":
        env = adb_env()
        rc, out, _ = run([adb_path(), "devices"], env=env)
        if rc == 0:
            found["device"] = parse_devices(out, env.get("ANDROID_SERIAL"))
        if found["device"] == "device":
            rc, out, _ = run([adb_path(), "shell", PHONE_QUERY], env=env)
            if out:
                found["phone"] = parse_phone(out)
    if units.get("mellon-sudo-agent") == "active":
        # Listing keys does not use them, so the phone is not asked for anything.
        rc = run(["ssh-add", "-l"], env={**os.environ, "SSH_AUTH_SOCK": agent_socket()})[0]
        found["agent"] = rc == 0
    if units.get("mellon-wallet") == "active":
        rc, out, _ = run(["busctl", "--user", "get-property", "org.freedesktop.secrets",
                          "/org/freedesktop/secrets/collection/kdewallet",
                          "org.freedesktop.Secret.Collection", "Locked"])
        if rc == 0 and out.strip() in ("b true", "b false"):
            found["wallet"] = out.strip() == "b true"
    return found


def evaluate(found: dict, servers=(), wallet_enrolled=False) -> dict:
    """Turn a probe into what the widget shows."""
    units, device, phone = found["units"], found["device"], found["phone"]
    rows = []

    def row(ident, name, state, detail):
        rows.append({"id": ident, "name": name, "state": state, "detail": detail})

    def service(ident, name, unit, ok_detail, needs_app=True):
        state = units.get(unit)
        if state != "active":
            row(ident, name, "err", f"{unit} is {state or 'not installed'}")
        elif needs_app and not app_up:
            row(ident, name, "off", "Waiting for the app")
        else:
            row(ident, name, "ok", ok_detail)

    app_up = bool(phone and phone["foreground"])
    if units.get("mellon-forward") != "active":
        row("phone", "Phone", "off", "Unknown while mellon-forward is down")
    elif device == "device":
        detail = "Connected over USB"
        if phone and phone["battery"] is not None:
            detail += f", {phone['battery']}%" + (" charging" if phone["charging"] else "")
        row("phone", "Phone", "ok", detail)
    elif device == "unauthorized":
        row("phone", "Phone", "warn", "Allow USB debugging on the phone")
    elif device == "several":
        row("phone", "Phone", "warn", "Several devices: pin one in forward.env")
    else:
        row("phone", "Phone", "warn", "Not connected" if device is None else f"adb says {device}")

    if device != "device":
        row("app", "Mellon app", "off", "Waiting for the phone")
    elif phone is None:
        row("app", "Mellon app", "warn", "The phone did not answer")
    elif not phone["foreground"]:
        row("app", "Mellon app", "warn", "Not on screen")
    else:
        row("app", "Mellon app", "ok", "On screen" if phone["awake"] else "Ready, screen off")

    service("key", "Security key", SYSTEM_UNIT, "mellond running", needs_app=False)
    service("forward", "USB forward", "mellon-forward", "Running", needs_app=False)
    if units.get("mellon-ctl") is not None:
        service("ctl", "PC controls", "mellon-ctl", "Service running")
    if units.get("mellon-wallet") is not None:
        locked = found["wallet"]
        service("wallet", "Wallet unlock", "mellon-wallet",
                {True: "Wallet locked", False: "Wallet unlocked", None: "Service running"}[locked])
    if units.get("mellon-sudo-agent") is not None:
        service("agent", "Server key", "mellon-sudo-agent", "Agent holds the Mellon key", False)
        if units["mellon-sudo-agent"] == "active" and not found["agent"]:
            rows[-1].update(state="warn", detail="Agent has no key: restart services")

    by_id = {r["id"]: r for r in rows}
    broken = [r for r in rows if r["state"] == "err"]
    if broken:
        state, title, subtitle = "fault", "Service problem", broken[0]["detail"]
    elif device is None:
        state, title, subtitle = "nophone", "Phone not connected", "sudo will ask for your password"
    elif by_id["phone"]["state"] != "ok":
        state, title, subtitle = "attention", "Check the phone", by_id["phone"]["detail"]
    elif by_id["app"]["state"] != "ok":
        state, title = "attention", "Open Mellon on the phone"
        subtitle = "Until then, sudo asks for your password"
    elif by_id.get("agent", {}).get("state") == "warn":
        state, title, subtitle = "attention", "Server key missing", by_id["agent"]["detail"]
    else:
        state, title, subtitle = "ready", "Ready", "sudo and permission prompts go to your phone"
    return {
        "state": state, "title": title, "subtitle": subtitle, "rows": rows,
        "servers": list(servers) if units.get("mellon-sudo-agent") == "active" else [],
        "canShowApp": device == "device",
        "canUnlock": wallet_enrolled and found["wallet"] is True and app_up,
    }


def status() -> dict:
    return evaluate(probe(), server_aliases(), os.path.exists(WALLET_CONFIG))


def is_waiting(path=WAITING_FILE) -> bool:
    try:
        return time.time() - os.stat(path).st_mtime < WAITING_FRESH
    except OSError:
        return False


def watch_waiting(last: bool, limit=60, read=is_waiting, sleep=time.sleep, clock=time.monotonic) -> bool:
    """Returns once waiting differs from last, or after limit seconds."""
    end = clock() + limit
    while True:
        now = read()
        if now != last or clock() >= end:
            return now
        sleep(0.5)


def notify(summary: str, body: str):
    run(["busctl", "--user", "call", "org.freedesktop.Notifications",
         "/org/freedesktop/Notifications", "org.freedesktop.Notifications", "Notify",
         "susssasa{sv}i", "Mellon", "0", "dialog-password", summary, body, "0", "0", "10000"])


def terminal_command(command: list, which=shutil.which) -> list:
    for name, prefix in (("xdg-terminal-exec", []), ("ptyxis", ["--"]), ("konsole", ["-e"])):
        path = which(name)
        if path:
            return [path, *prefix, *command]
    raise SystemExit("STOP: no terminal found (xdg-terminal-exec, ptyxis or konsole).")


def open_terminal(command: list):
    # A unit of its own, so restarting Plasma does not close the terminal.
    rc, _, err = run(["systemd-run", "--user", "--collect", "--quiet", "--",
                      *terminal_command(command)])
    if rc:
        sys.exit(f"STOP: could not open a terminal: {err.strip()}")


def check_alias(alias: str):
    if not ALIAS.fullmatch(alias) or alias not in server_aliases():
        sys.exit("STOP: unknown server name.")


def ssh(alias: str):
    """Runs inside the new terminal."""
    check_alias(alias)
    # ssh forwards the Mellon agent only if the client's own SSH_AUTH_SOCK agent answers.
    if run(["ssh-add", "-l"])[0] not in (0, 1):
        os.environ["SSH_AUTH_SOCK"] = agent_socket()
    if subprocess.run(["ssh", alias]).returncode == 255:
        input("ssh failed. Press Enter to close.")


def restart(run=run):
    units = probe(run)["units"]
    present = [u for u in USER_UNITS if units.get(u) is not None]
    rc, _, err = run(["systemctl", "--user", "restart", *present], timeout=30)
    # The system daemon is touched only when it is down; polkit then asks for approval.
    if units.get(SYSTEM_UNIT) != "active":
        rc2, _, err2 = run(["systemctl", "restart", SYSTEM_UNIT], timeout=90)
        rc, err = rc or rc2, err + err2
    if rc:
        notify("Mellon restart failed", err.strip()[-200:])
        sys.exit(f"STOP: {err.strip()}")


def show_app():
    rc, out, err = run([adb_path(), "shell",
                        f"input keyevent KEYCODE_WAKEUP; am start -n {APP}/.MainActivity"],
                       env=adb_env())
    if rc or "Error" in out + err:
        notify("Mellon could not open the app", (err or out).strip()[-200:])
        sys.exit(f"STOP: {(err or out).strip()}")


def unlock_wallet():
    # The wallet helper shows its own request code notification and does the unlock.
    rc, out, err = run([sys.executable, "-I", "-u", WALLET_HELPER, "unlock"], timeout=100)
    if rc:
        lines = (err or out).strip().splitlines()
        notify("Mellon wallet not unlocked", lines[-1][:200] if lines else f"exit status {rc}")
        sys.exit(rc)


def main(argv):
    command, rest = (argv[1] if len(argv) > 1 else ""), argv[2:]
    me = [sys.executable, "-I", os.path.abspath(__file__)]
    plain = {"show-app": show_app, "unlock-wallet": unlock_wallet, "restart": restart}
    if command == "status" and not rest:
        print(json.dumps(status()))
    elif command == "watch-waiting" and rest in (["0"], ["1"]):
        print(int(watch_waiting(rest == ["1"])))
    elif command in plain and not rest:
        plain[command]()
    elif command == "log" and not rest:
        units = [f"--user-unit={u}.service" for u in USER_UNITS]
        open_terminal(["journalctl", "-n", "100", "-f", f"--unit={SYSTEM_UNIT}.service", *units])
    elif command == "open-ssh" and len(rest) == 1:
        check_alias(rest[0])
        open_terminal([*me, "ssh", rest[0]])
    elif command == "ssh" and len(rest) == 1:
        ssh(rest[0])
    elif command == "notify" and len(rest) == 1 and rest[0] in NOTES:
        notify(*NOTES[rest[0]])
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
