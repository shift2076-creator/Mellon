import importlib.util, os

import pytest

spec = importlib.util.spec_from_file_location(
    "mellon_lockscreen", os.path.join(os.path.dirname(__file__), "mellon-lockscreen.py"))
ls = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ls)

STOCK = ("auth        substack      fingerprint-auth\n"
         "auth        include       postlogin\n"
         "account     required      pam_nologin.so\n")


def test_enable_puts_the_phone_first_once_and_disable_restores():
    text = ls.enabled(STOCK)
    assert text == ls.BLOCK + STOCK and ls.enabled(text) == text
    assert ls.disabled(text) == STOCK


def test_files(tmp_path):
    vendor, service, authfile = tmp_path / "vendor", tmp_path / "service", tmp_path / "keys"
    vendor.write_text(STOCK)
    paths = (str(service), str(vendor), str(authfile))
    with pytest.raises(SystemExit):
        ls.change("enable", *paths)  # nothing registered yet
    assert not service.exists()
    authfile.write_text("user:key\n")
    ls.change("enable", *paths)
    assert service.read_text() == ls.BLOCK + STOCK and service.stat().st_mode & 0o777 == 0o644
    ls.change("disable", *paths)
    assert not service.exists() and vendor.read_text() == STOCK  # same as vendor: dropped


def test_a_file_without_auth_lines_is_left_alone():
    with pytest.raises(ValueError):
        ls.enabled("account required pam_nologin.so\n")


def test_login_keeps_selinux_permit_first_and_disable_drops_the_copy(tmp_path):
    permit = "auth     [success=done ignore=ignore default=bad] pam_selinux_permit.so\n"
    rest = "auth        substack      password-auth\n"
    assert ls.enabled(permit + rest) == permit + ls.BLOCK + rest
    vendor, service, authfile = tmp_path / "vendor", tmp_path / "service", tmp_path / "keys"
    vendor.write_text(permit + rest)
    authfile.write_text("user:key\n")
    ls.change("enable", str(service), str(vendor), str(authfile))
    assert service.read_text() == permit + ls.BLOCK + rest
    ls.change("disable", str(service), str(vendor), str(authfile))
    assert not service.exists()


def test_linger_needs_a_real_user():
    calls = []

    class Done:
        returncode = 0

    ls.linger("someone", run=lambda args: calls.append(args) or Done())
    assert calls == [["loginctl", "enable-linger", "someone"]]
    for user in (None, "root"):
        with pytest.raises(SystemExit):
            ls.linger(user, run=None)
