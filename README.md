# Mellon

Use an Android phone's fingerprint as a FIDO/U2F key for a Linux PC (`pam_u2f`, e.g. `sudo`).

```
phone app (Keystore + fingerprint) <- adb forward -> mellond (virtual U2F key via /dev/uhid) -> libfido2 / pam_u2f
```

- `mellon-ctl.py`: small user daemon for PC controls from the phone (below).
- `mellond.py`: stdlib daemon. Env: `MELLON_PORT` (default 8765), `MELLON_DEBUG=1`, `MELLON_CTAP2=1` (WebAuthn, off by default; see below).
- `app/`: native Kotlin Android app (`app.kotibot.mellon`, Android 15+). One Keystore key per credential; a fresh strong fingerprint per signature.
- Gradle project at the repo root; open it in Android Studio or build from the command line (below). Icons marked in their XML are Font Awesome Free (CC BY 4.0).
- `mellon-status.py` and `plasmoid/`: a KDE Plasma 6 tray widget showing whether Mellon is ready (below).
- `systemd/`: units to run the daemon and the adb forward at boot.

Status: works on Pixel XL / LineageOS 22.2 + Fedora 44 (Aurora). U2F by default, so no PIN and no LUKS unlock; WebAuthn for websites is opt-in (below).

## Use

1. Build and install: `./gradlew :app:installRelease` (needs the Android SDK). Enroll a fingerprint on the phone first.
   The release build is not debuggable. It is signed with the building machine's debug key, so keep `~/.android/debug.keystore`: a build signed with another key can only be installed after uninstalling, which deletes the phone's keys.
   Each prompt (register, sign in, wallet unlock) opens with a short rolling vibration (`PromptVibration.kt`) and one soft rising tone (`PromptSound.kt`, at the phone's notification volume). They help you notice Mellon but prove nothing: still read the prompt.
   The prompt says **Register a new key** or **Sign in**. If it says Register when you did not ask to add a key, cancel it.
2. Open the app and keep it in the foreground. Reopen it after every reinstall.
   The screen may be off or locked: a request turns it on and shows the fingerprint prompt over the lock screen, and your finger approves it without unlocking the phone. The lock screen returns when the prompt ends, or after 60 s unanswered. While the phone is locked, Mellon's own screen ignores touches. A dialog that was already open when the phone locked is not covered by that.
   On first launch Mellon asks to be the home app, so it opens after a restart, once the phone is unlocked; decline if the phone is not dedicated to it. It can also be set under Android Settings > Apps > Default apps > Home app. Settings stays reachable from the notification shade. To undo, choose the previous home app there; with adb: `adb shell am start -a android.settings.HOME_SETTINGS`.
   While the fingerprint prompt is open the app icon glows large above it (dim and pulsing while it waits, a full flare when the
   finger is accepted, a short flicker on cancel or error). The system dialog itself cannot be restyled, so `AuthArchView.kt` draws this in the
   app's own window behind it.
3. `adb forward tcp:8766 localabstract:mellon`
4. `sudo env MELLON_PORT=8766 python3 mellond.py`
5. Register into a root-owned file (origin must match the machine that will check it). From a root shell (`sudo -i`), if `/etc/u2f_mappings` does not exist yet:
   `pamu2fcfg -u <your-user> -o pam://$(hostname) -i pam://$(hostname) > /etc/u2f_mappings && echo >> /etc/u2f_mappings && chmod 644 /etc/u2f_mappings`
   Do not use a file your user can write (such as `~/.config/Yubico/u2f_keys`): software running as you could add its own key to it.
6. Add `auth sufficient pam_u2f.so cue authfile=/etc/u2f_mappings` above the other `auth` lines in `/etc/pam.d/sudo` (and in `/etc/pam.d/polkit-1` if you use the key for permission pop-ups). Back up each file and keep a root shell open while testing; the password stays as fallback.
   A new app install or app ID means new keys: register again. With a saved key the phone does not know, `sudo` was seen to hang until Ctrl+C.

## WebAuthn for websites (experimental, `MELLON_CTAP2=1`)

With `MELLON_CTAP2=1`, `mellond` also speaks CTAP2, so browsers and `libfido2` can register and sign in with the phone on any site that accepts a security key. No phone-app change: `makeCredential` and `getAssertion` are translated to the U2F REGISTER/AUTHENTICATE calls the app already answers (the phone's signature is already the bytes CTAP2 signs; see the commit messages). Existing `pam_u2f` registrations keep working.

Enable (the host keeps the default of off; keep a root shell open the first time):

```sh
sudo install -Dm 755 mellond.py /usr/local/libexec/mellond.py
sudo systemctl edit mellond      # add:  [Service]  Environment=MELLON_CTAP2=1
sudo systemctl restart mellond
```

Check, in this order:
1. `sudo -k && sudo true`, touch the sensor. `libfido2` switches to CTAP2 once it is advertised, so this must still work.
2. `distrobox enter mellon-build -- fido2-token -L`, then `fido2-token -I <hidraw path>`: `version strings` should list `U2F_V2, FIDO_2_0`.
3. A site that takes security keys (e.g. https://webauthn.io): register, then sign in. Keep the phone unlocked with Mellon in the foreground, as for `sudo`.

Roll back: remove the `Environment=MELLON_CTAP2=1` line (`sudo systemctl revert mellond` drops the whole override), then `sudo systemctl restart mellond`.

Limits: no resident keys (so no username-less/passkey sign-in; sites must send the credential list), no PIN and no user-verification flag (the phone still needs the fingerprint for every signature, but the assertion only claims user presence, so sites that *require* UV refuse it), self-signed attestation. The browser must be able to open the `Mellon` hidraw node; systemd's FIDO udev rules normally grant the logged-in user access (check `ls -l /dev/hidraw*`).

Tests: `python3 -m pytest` (the interop test also needs `pip install fido2 cryptography`; it is skipped without them).

## PC controls (now playing, volume, mic, power)

The app is two swipeable pages (page dots at the bottom, tap to switch). Page 1, top to bottom in portrait: the PC's GPU and CPU rings (same look as the Pi kiosk: usage fills the top half, memory is liquid in the bottom half, temperature inside; one to three GPUs plus the CPU), now playing with previous, play/pause (ultraviolet) and next, then cyan volume and mic dials; drag around a dial to set the level, tap its icon to mute. Page 2: Lock, Sleep, Log off, Restart and Shut down (the last three ask first). In landscape the rings sit on the left, on both pages, and the rest (pages and dots) on the right, laid out as in portrait; there, swipe up and down between pages. Volume, mic and power are ported from the DroidCon daemon, minus the start menu; now playing is new (MPRIS via `busctl --user`, so it controls whichever player is active).

**When the PC isn't connected**, these two pages are replaced by an offline screen — not a third page to swipe to, since there is nothing to control while the PC is gone. It shows the PC's name and how long ago it was last seen, plus a **Wake PC** button. That button is the one thing here that doesn't go through `mellon-ctl.py`, since it has to work while the PC is asleep or off: it sends a standard Wake-on-LAN magic packet as a UDP broadcast over Wi-Fi. Tap it the first time (or long-press any time after) to enter the PC's name and MAC address (`ip link` on the PC shows the MAC); Wake-on-LAN also needs to be turned on in the PC's BIOS/UEFI and its network settings, which this app can't do for you. A magic packet carries no proof of sender — that's true of Wake-on-LAN everywhere, not a gap specific to this app, since anything already on the LAN can read the same MAC address off the wire. This is also the one feature here that needs network access at all (`android.permission.INTERNET`); everything else is adb-only local sockets.

```
app (@mellon-ctl) <- adb forward tcp:8767 -> mellon-ctl.py (user service) -> wpctl / busctl --user / systemctl
```

- Before any command flows, each end proves who it is. `mellon-ctl.py` checks the phone's signature over a fresh PC challenge (non-exportable Keystore key); the phone checks the PC's signature over both ends' fresh challenges against the PC key you trusted. The PC's private key is `~/.config/mellon/ctl-pc.key` (mode 600), so this keeps out programs and users that cannot read your files, **not** software running as you. Limit: it checks the other end once per connection; a PC program that can use `adb` could relay the challenge to the real phone (it can already control the phone).
- Enroll once (and again if the app is reinstalled or `ctl-pc.key` is lost): open Mellon, then run `systemctl --user stop mellon-ctl; python3 -I ~/.local/libexec/mellon-ctl.py enroll; systemctl --user start mellon-ctl`. The phone asks **Trust this PC?** with two codes. If both match the terminal, tap **Trust this PC** and type `yes`. Cancel any such question you did not start. Needs the Python `cryptography` package. Update the app and `mellon-ctl.py` together.
- The PC connects out to the phone; nothing listens on the PC. `mellon-ctl.py` runs a fixed allowlist: `wpctl` for volume and mic, Plasma's `org.kde.Shutdown` and `org.freedesktop.ScreenSaver` over the session bus, `systemctl suspend`. Env: `MELLON_CTL_PORT` (default 8767).
- It must run as you, not root: it needs your PipeWire and Plasma session.
- Try it: `adb forward tcp:8767 localabstract:mellon-ctl && python3 mellon-ctl.py` (after enrolling), open the app, drag a dial. Now playing refreshes every 2 s while page 1 is showing.
- Now playing picks the player that has a track title, so a Bluetooth headset's title-less MPRIS proxy (`mpris-proxy`) does not hide the browser. Media buttons act on that same player. Previous restarts the track when there is no queue (or the track is past 3 s); Next greys out when the player has no next track. After updating `mellon-ctl.py`, reinstall it and `systemctl --user restart mellon-ctl`.
- The rings come from `STATS`, polled with `NOW` every 2 s. The reply is `G<TAB>{"gpus":[{name,usage,temp,mem}],"cpu":{...}}` (percents, degrees C, null when unknown). GPU numbers need `nvidia-smi`; CPU usage comes from `/proc/stat`, temperature from the `k10temp`/`coretemp` hwmon, `mem` is VRAM for a GPU and RAM for the CPU. Update the PC side with the same reinstall + restart as above.
- `@mellon-ctl` accepts adb connections only. Fingerprint is not required for these commands.

## KDE Wallet unlock

`mellon-wallet.py` unlocks KDE Wallet with the phone fingerprint. The wallet key stays on the PC only in encrypted form (`~/.config/mellon/wallet.json`), openable by a phone Keystore key; it is in the clear on the PC during an unlock. Needs the Python `cryptography` package, `adb`, and the PC to be enrolled as a trusted controller (above): an unlock request signed by any other key never reaches a fingerprint prompt.

Each unlock request also shows its **request code** in a desktop notification, for a second, independent check; the phone prompt must show the same code.

```sh
install -Dm 755 mellon-wallet.py ~/.local/libexec/mellon-wallet.py
python3 -I ~/.local/libexec/mellon-wallet.py enroll
install -Dm 644 systemd/mellon-wallet.service ~/.config/systemd/user/mellon-wallet.service
systemctl --user daemon-reload && systemctl --user enable --now mellon-wallet
```

Needs `mellon-ctl.py enroll` (above) to have been run at least once, even if you don't use PC controls: that is where the owner trusts this PC's key, which wallet unlock now also checks.

## Run at boot

```sh
sudo mkdir -p /usr/local/libexec && sudo install -m 755 mellond.py /usr/local/libexec/mellond.py
sudo install -m 644 systemd/mellond.service /etc/systemd/system/ && sudo systemctl enable --now mellond
install -Dm 644 systemd/mellon-forward.service ~/.config/systemd/user/mellon-forward.service
systemctl --user enable --now mellon-forward      # needs adb and an authorized phone
install -Dm 755 mellon-ctl.py ~/.local/libexec/mellon-ctl.py
install -Dm 644 systemd/mellon-ctl.service ~/.config/systemd/user/mellon-ctl.service
systemctl --user daemon-reload && systemctl --user enable --now mellon-ctl
```

With more than one Android device attached, `adb` cannot choose one and the forwards fail. Pin the phone: find its serial with `adb devices`, put `ANDROID_SERIAL=<serial>` in `~/.config/mellon/forward.env` (kept out of the repo), then `systemctl --user restart mellon-forward`. The wallet helper reads the same file. Errors: `journalctl --user -u mellon-forward`.

The units use ports 8766 (key) and 8767 (controls). After updating `mellond.py`, reinstall it and `sudo systemctl restart mellond`.

## Lock screen (KDE Plasma 6)

After registering the phone (above): `sudo python3 mellon-lockscreen.py enable`. It adds `pam_u2f` to `/etc/pam.d/kde-fingerprint`, the lock screen's own fingerprint slot, so the phone is asked without pressing anything and the password box keeps working. `disable` removes it.

Login screen: `sudo python3 mellon-lockscreen.py enable --login`, then press Enter on the empty password box. A typed password also asks the phone first. This enables lingering so the phone connection starts at boot; the wallet still needs its own unlock afterwards. While enabled, `/etc/pam.d/plasmalogin` overrides the system's file.

The phone may be asked whenever the lock screen is showing, including right after locking. A USB or built-in fingerprint reader stays configured behind the phone.

## Tray widget (KDE Plasma 6)

A fingerprint icon in the system tray that says whether `sudo` will reach the phone, and why not if it will not: **ready**, **needs attention** (triangle badge), **no phone** (struck through) or **service problem** (cross badge). The popup lists the phone, the app, `mellond`, the forward and, where installed, the controls, wallet and `mellon-sudo-agent` services. Buttons: show Mellon on the phone (wakes the screen; it cannot unlock it), unlock the wallet, open a server shell (one per `Host` name in `~/.ssh/mellon-sudo.conf`, if present), restart services, view the log, settings (notifications, check interval).

```sh
install -Dm 755 mellon-status.py ~/.local/libexec/mellon-status.py
kpackagetool6 --type Plasma/Applet --install plasmoid/app.kotibot.mellon.tray   # later: --upgrade
systemctl --user restart plasma-plasmashell
```

If the icon does not appear, enable **Mellon** in the system tray settings. Remove: `kpackagetool6 --type Plasma/Applet --remove app.kotibot.mellon.tray`, delete `~/.local/libexec/mellon-status.py`, restart `plasma-plasmashell`.

- Checking never asks the phone for anything: it reads `systemctl`, `adb devices`, `dumpsys` over `adb`, the agent's key list and the wallet's locked flag. `adb` is only called while `mellon-forward` is up.
- "Service running" for the controls means the service is up, not that the phone and PC have finished their handshake.
- **Restart services** restarts the user services (the wallet watcher may then ask for your fingerprint if the wallet is locked). It touches `mellond` only when that is down, which brings up a permission prompt.
- The tray icon is the `fingerprint` glyph from [Phosphor Icons](https://github.com/phosphor-icons/core) (MIT; licence beside it in `plasmoid/`). The popup shows the app's own mark.
- The icon is a convenience. Software running as you could imitate it, so it proves nothing about security.
- **Waiting for fingerprint** (the icon pulses in the highlight colour) covers sign-in and register requests, such as `sudo`; wallet unlock is not included. It needs the current `mellond` and `RuntimeDirectory=mellon` in its unit. `mellond` touches the empty file `/run/mellon/waiting`, which any local user can see, and the tray keeps one sleeping helper process watching it.

## Troubleshooting

- `FIDO_ERR_RX` or a silent fall-through to the password: app not on screen, app not running, no forward, or daemon down. Check `adb logcat -d -s mellon` and `systemctl status mellond`.
- `Caller is not foreground` in logcat: unlock the phone and open the app. After a restart nothing works until the first unlock.
- `PreAuthInfo ... Status: 7`: no fingerprint enrolled. Enrolling another finger later invalidates the keys; register again.
- Probe the phone link: send APDU `00 03 00 00` (length-prefixed) to the port; expect `U2F_V2` + `9000`.

## Limits

- `@mellon`, `@mellon-ctl` and `@mellon-wallet` accept adb connections only. Anything on the PC that can use the forward can still reach them; every signature needs your fingerprint.
- Unlocked bootloader means nothing attests the OS: "device present + fingerprint", not attested hardware.
- Transport is adb over USB; Mellon must be the app on screen, even while the screen is off.
- Any request reaching the phone can light the screen and show Mellon over the lock screen until the prompt ends.

Tests: `python3 -m pytest`
