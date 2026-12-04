#!/usr/bin/env python3
"""Use the phone on the KDE Plasma lock screen, or with --login on the login screen.
The lock screen asks by itself, through its own fingerprint slot; the login screen
asks when you press Enter.
sudo python3 mellon-lockscreen.py enable | disable [--login]"""
import os, subprocess, sys

SERVICE = "/etc/pam.d/kde-fingerprint"
VENDOR = "/usr/lib/pam.d/kde-fingerprint"
LOGIN_SERVICE = "/etc/pam.d/plasmalogin"
LOGIN_VENDOR = "/usr/lib/pam.d/plasmalogin"
AUTHFILE = "/etc/u2f_mappings"
BLOCK = ("# Added by mellon-lockscreen.py\n"
         f"auth        sufficient    pam_u2f.so cue authfile={AUTHFILE}\n")


def enabled(text: str) -> str:
    """text with the phone tried before the other auth lines."""
    if BLOCK in text:
        return text
    lines = text.splitlines(True)
    for i, line in enumerate(lines):
        # pam_selinux_permit must stay first where the vendor file has it.
        if line.split()[:1] == ["auth"] and "pam_selinux_permit" not in line:
            return "".join(lines[:i]) + BLOCK + "".join(lines[i:])
    raise ValueError("no auth line")


def disabled(text: str) -> str:
    return text.replace(BLOCK, "")


def change(command: str, service=SERVICE, vendor=VENDOR, authfile=AUTHFILE):
    if command == "enable" and not os.path.exists(authfile):
        sys.exit(f"STOP: {authfile} is missing: register the phone first (see README).")
    source = service if os.path.exists(service) else vendor
    try:
        with open(source) as f:
            old = f.read()
        new = enabled(old) if command == "enable" else disabled(old)
    except (OSError, ValueError) as e:
        sys.exit(f"STOP: cannot use {source}: {e}")
    if new == old:
        return
    if command == "disable" and os.path.exists(vendor):
        with open(vendor) as f:
            if f.read() == new:  # drop the copy, so vendor updates apply again
                os.remove(service)
                return
    temporary = service + ".mellon-new"
    with open(temporary, "w") as f:
        f.write(new)
    os.chmod(temporary, 0o644)
    os.replace(temporary, service)


def linger(user, run=subprocess.run):
    """The phone connection is a user service: have it start at boot, before any login."""
    if not user or user == "root":
        sys.exit("STOP: run with sudo from your own account.")
    if run(["loginctl", "enable-linger", user]).returncode:
        sys.exit("STOP: could not enable lingering.")


def main(argv):
    if argv[1:2] not in (["enable"], ["disable"]) or argv[2:] not in ([], ["--login"]):
        sys.exit(__doc__)
    command, login = argv[1], bool(argv[2:])
    try:
        if login and command == "enable":
            linger(os.environ.get("SUDO_USER"))
        change(command, *((LOGIN_SERVICE, LOGIN_VENDOR) if login else (SERVICE, VENDOR)))
    except PermissionError:
        sys.exit("STOP: run with sudo.")
    print(f"{'Login' if login else 'Lock'} screen with the phone: {command}d.")


if __name__ == "__main__":
    main(sys.argv)
