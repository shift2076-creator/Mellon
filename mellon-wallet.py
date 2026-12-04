#!/usr/bin/env python3
"""Unlock KDE Wallet with the Mellon phone's fingerprint.  enroll | unlock [--lock-first] | watch"""
import base64, getpass, hashlib, json, os, shutil, socket, struct, subprocess, sys, tempfile, time

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, padding, rsa

WALLET_DIR = os.path.expanduser("~/.local/share/kwalletd")
CONFIG = os.path.expanduser("~/.config/mellon/wallet.json")
FORWARD_ENV = os.path.expanduser("~/.config/mellon/forward.env")  # shared with mellon-forward
PC_KEY_FILE = os.path.expanduser("~/.config/mellon/ctl-pc.key")  # shared with mellon-ctl.py
WALLET_LABEL = b"mellon-wallet-v1\0"  # must match walletMessage() in the app
COLLECTION = "/org/freedesktop/secrets/collection/kdewallet"
SERVICE = "org.freedesktop.secrets"
KEY_SIZE = SALT_SIZE = 56
ITERATIONS = 50000  # parameters from kwallet-pam pam_kwallet.c
PHONE_AWAY = 75  # exit status: phone not reachable or busy, worth retrying
PHONE_BUSY = "busy: another fingerprint prompt is open"  # BUSY_REPLY in the app
OAEP = padding.OAEP(mgf=padding.MGF1(hashes.SHA1()), algorithm=hashes.SHA256(), label=None)


def derive_key(password: str, salt: bytes) -> bytes:
    return hashlib.pbkdf2_hmac("sha512", password.encode(), salt, ITERATIONS, KEY_SIZE)


def short_code(data: bytes) -> str:
    h = hashlib.sha256(data).hexdigest()[:8].upper()
    return f"{h[:4]} {h[4:]}"


def busctl(*args):
    p = subprocess.run(["busctl", "--user", *args], capture_output=True, text=True, timeout=20)
    return p.returncode, (p.stdout + p.stderr).strip()


def locked():
    rc, out = busctl("get-property", SERVICE, COLLECTION,
                     "org.freedesktop.Secret.Collection", "Locked")
    if rc or out not in ("b true", "b false"):
        sys.exit(f"Cannot read wallet state: {out}")
    return out == "b true"


def lock():
    busctl("call", SERVICE, "/org/freedesktop/secrets",
           "org.freedesktop.Secret.Service", "Lock", "ao", "1", COLLECTION)
    time.sleep(1)
    if not locked():
        sys.exit("STOP: could not lock the wallet.")


def owner_pid():
    rc, out = busctl("call", "org.freedesktop.DBus", "/org/freedesktop/DBus",
                     "org.freedesktop.DBus", "GetConnectionUnixProcessID", "s", SERVICE)
    return int(out.split()[1]) if rc == 0 else None


def launch(binary, key, log):
    """Same handshake as pam_kwallet: key over a pipe, then one socket connection."""
    with tempfile.TemporaryDirectory(dir=os.environ.get("XDG_RUNTIME_DIR")) as tmp:
        path = os.path.join(tmp, "env.socket")
        server = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        server.bind(path)
        server.listen(1)
        read_fd, write_fd = os.pipe()
        try:
            proc = subprocess.Popen(
                [binary, "--pam-login", str(read_fd), str(server.fileno())],
                pass_fds=(read_fd, server.fileno()), start_new_session=True,
                env={**os.environ, "PAM_KWALLET5_LOGIN": path},
                stdin=subprocess.DEVNULL, stdout=log, stderr=log)
            os.write(write_fd, key)
            client = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
            client.connect(path)
            client.close()  # environment is already inherited
        finally:
            os.close(read_fd)
            os.close(write_fd)
            server.close()
        time.sleep(3)  # let it accept before the socket folder is removed
    return proc


def phone_away(message: str):
    print(f"STOP: {message}", file=sys.stderr)
    sys.exit(PHONE_AWAY)


def field(data: bytes) -> bytes:
    return struct.pack(">H", len(data)) + data


def wallet_message(blob: bytes, reply_key: bytes) -> bytes:
    """What the PC's link key signs, so only the PC the phone already trusts (enrolled
    with mellon-ctl.py) can make a 'U' request reach a fingerprint prompt."""
    return WALLET_LABEL + field(blob) + field(reply_key)


def load_pc_key():
    """This PC's private link key (made by mellon-ctl.py enroll), or None."""
    try:
        with open(PC_KEY_FILE, "rb") as f:
            key = serialization.load_pem_private_key(f.read(), password=None)
    except (OSError, ValueError, TypeError):
        return None
    return key if isinstance(key, ec.EllipticCurvePrivateKey) else None


def exchange(port: int, request: bytes) -> bytes:
    """One request to the phone; returns the reply field or exits with its error."""
    def read(sock, n):
        buf = b""
        while len(buf) < n:
            chunk = sock.recv(n - len(buf))
            if not chunk:
                phone_away("phone closed the connection. Is Mellon open on screen?")
            buf += chunk
        return buf

    try:
        with socket.create_connection(("127.0.0.1", port), timeout=75) as sock:
            sock.sendall(request)
            status, size = struct.unpack(">BH", read(sock, 3))
            body = read(sock, size)
    except OSError as e:
        phone_away(f"phone connection failed: {e}")
    if status:
        if body.decode(errors="replace") == PHONE_BUSY:
            phone_away(PHONE_BUSY)  # retry after the other prompt, do not give up
        sys.exit(f"STOP: phone said: {body.decode(errors='replace')}")
    return body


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


def with_phone(request: bytes) -> bytes:
    adb = shutil.which("adb") or os.path.expanduser("~/platform-tools/adb")
    env = adb_env()
    p = subprocess.run([adb, "forward", "tcp:0", "localabstract:mellon-wallet"],
                       capture_output=True, text=True, timeout=20, env=env)
    if p.returncode:
        phone_away(f"adb forward failed: {p.stderr.strip()}")
    port = int(p.stdout.strip())
    try:
        return exchange(port, request)
    finally:
        subprocess.run([adb, "forward", "--remove", f"tcp:{port}"], capture_output=True,
                       timeout=20, env=env)


NOTIFICATIONS = ("org.freedesktop.Notifications", "/org/freedesktop/Notifications",
                 "org.freedesktop.Notifications")


def notify(summary: str, body: str):
    """Desktop notification, best effort: a failure never blocks the unlock.
    Returns its id, or None."""
    try:
        rc, out = busctl("call", *NOTIFICATIONS, "Notify", "susssasa{sv}i",
                         "Mellon", "0", "dialog-password", summary, body, "0", "0", "60000")
        kind, number = out.split()
        return int(number) if rc == 0 and kind == "u" else None
    except (OSError, ValueError, subprocess.SubprocessError):
        return None


def dismiss(note):
    """Close a notification from notify(), best effort."""
    if note is None:
        return
    try:
        busctl("call", *NOTIFICATIONS, "CloseNotification", "u", str(note))
    except (OSError, subprocess.SubprocessError):
        pass


def phone_unlock(blob: bytes, phone=with_phone, announce=notify, retract=dismiss,
                 pc_key=load_pc_key) -> bytes:
    """Ask the phone to open the blob; the reply is encrypted to a one-time key."""
    pc = pc_key()
    if pc is None:
        sys.exit("STOP: not enrolled as a trusted PC. Run: mellon-ctl.py enroll")
    one_time = rsa.generate_private_key(public_exponent=65537, key_size=3072)
    public = one_time.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    sig = pc.sign(wallet_message(blob, public), ec.ECDSA(hashes.SHA256()))
    code = short_code(public)
    print(f"Touch the sensor if the phone shows request code {code}")
    note = announce("Mellon wallet unlock", f"Touch the sensor only if the phone shows code {code}")
    try:
        reply = phone(b"U" + field(blob) + field(public) + field(sig))
    except SystemExit as stop:
        if stop.code == PHONE_AWAY:  # busy or unreachable: no prompt matches this code
            retract(note)
        raise
    key = one_time.decrypt(reply, OAEP)
    if len(key) != KEY_SIZE:
        sys.exit("STOP: phone returned unexpected data.")
    return key


def read_salt():
    try:
        with open(os.path.join(WALLET_DIR, "kdewallet.salt"), "rb") as f:
            salt = f.read()
    except OSError as e:
        sys.exit(f"STOP: {e}")
    if len(salt) != SALT_SIZE:
        sys.exit("STOP: unexpected salt size.")
    return salt


def save(blob: bytes):
    os.makedirs(os.path.dirname(CONFIG), mode=0o700, exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=os.path.dirname(CONFIG))  # created mode 600
    with os.fdopen(fd, "w") as f:
        json.dump({"blob": base64.b64encode(blob).decode()}, f)
    os.replace(tmp, CONFIG)


def enroll(phone=with_phone):
    salt = read_salt()
    der = phone(b"P")
    if input(f"Phone should show key code {short_code(der)}. Same? Type yes: ") != "yes":
        sys.exit("Cancelled. Nothing was saved.")
    key = derive_key(getpass.getpass("KWallet password (not shown or saved): "), salt)
    save(serialization.load_der_public_key(der).encrypt(key, OAEP))
    print(f"Enrolled. Encrypted wallet key saved to {CONFIG}")


def unlock(lock_first=False):
    try:
        with open(CONFIG) as f:
            blob = base64.b64decode(json.load(f)["blob"])
    except (OSError, ValueError, KeyError):
        sys.exit("STOP: not enrolled. Run: mellon-wallet.py enroll")
    if lock_first and not locked():
        lock()
    if not locked():
        print("Wallet is already unlocked.")
        return
    old = owner_pid()
    if not old:
        sys.exit("STOP: no wallet service is running.")
    binary = os.readlink(f"/proc/{old}/exe").removesuffix(" (deleted)")
    if os.path.basename(binary) != "ksecretd":
        sys.exit("STOP: your secrets service is not ksecretd.")
    key = phone_unlock(blob)
    log_dir = os.path.expanduser("~/.local/state/mellon")
    os.makedirs(log_dir, mode=0o700, exist_ok=True)
    with open(os.path.join(log_dir, "ksecretd.log"), "w") as log:
        proc = launch(binary, key, log)
    time.sleep(2)
    if owner_pid() == proc.pid and not locked():
        print("RESULT: PASS - wallet unlocked with your fingerprint")
    else:
        sys.exit(f"RESULT: FAIL - wrong wallet password at enrollment? Log: {log.name}")


def wallet_state():
    """True locked, False unlocked, None not known yet (service still starting)."""
    try:
        return locked()
    except (SystemExit, OSError, subprocess.TimeoutExpired):
        return None


def run_unlock() -> int:
    # A child process, so only it (and the new ksecretd) moves into a separate scope.
    return subprocess.run([sys.executable, "-I", "-u", os.path.abspath(__file__), "unlock"]).returncode


def watch(state=wallet_state, attempt=run_unlock, sleep=time.sleep):
    """Ask the phone each time the wallet becomes locked.

    Retries while the phone is away. After a cancel or any other failure it stays
    quiet until the wallet has been unlocked again, so it never nags.
    """
    handled = False
    sleep(5)  # at login, let a password-based unlock happen first
    while True:
        is_locked = state()
        pause = 3
        if is_locked is False:
            handled = False
        elif is_locked and not handled:
            status = attempt()
            handled = status != PHONE_AWAY
            if not handled:
                pause = 10
        sleep(pause)


def main(argv):
    if argv[1:] == ["watch"]:
        watch()
    elif argv[1:] == ["enroll"]:
        enroll()
    elif argv[1:] in (["unlock"], ["unlock", "--lock-first"]):
        if not os.environ.get("MELLON_SCOPED"):
            # Own systemd scope, so the new ksecretd outlives the terminal that started it.
            os.environ["MELLON_SCOPED"] = "1"
            os.execvp("systemd-run", ["systemd-run", "--user", "--scope", "--quiet", "--collect",
                                      sys.executable, "-I", os.path.abspath(argv[0]), *argv[1:]])
        os.environ.pop("MELLON_SCOPED")
        unlock("--lock-first" in argv)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
