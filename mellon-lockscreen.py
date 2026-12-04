#!/usr/bin/env python3
"""Unlock the KDE Plasma lock screen with the phone, through the lock screen's own
fingerprint slot: it asks by itself and the password box keeps working as before.
sudo python3 mellon-lockscreen.py enable | disable"""
import os, sys

SERVICE = "/etc/pam.d/kde-fingerprint"
VENDOR = "/usr/lib/pam.d/kde-fingerprint"
AUTHFILE = "/etc/u2f_mappings"
BLOCK = ("# Added by mellon-lockscreen.py\n"
         f"auth        sufficient    pam_u2f.so cue authfile={AUTHFILE}\n")


def enabled(text: str) -> str:
    """text with the phone tried before the other auth lines."""
    if BLOCK in text:
        return text
    lines = text.splitlines(True)
    for i, line in enumerate(lines):
        if line.split()[:1] == ["auth"]:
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
    temporary = service + ".mellon-new"
    with open(temporary, "w") as f:
        f.write(new)
    os.chmod(temporary, 0o644)
    os.replace(temporary, service)


def main(argv):
    if len(argv) != 2 or argv[1] not in ("enable", "disable"):
        sys.exit(__doc__)
    try:
        change(argv[1])
    except PermissionError:
        sys.exit("STOP: run with sudo.")
    print(f"Lock screen unlock with the phone: {argv[1]}d.")


if __name__ == "__main__":
    main(sys.argv)
