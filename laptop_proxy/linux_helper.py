#!/usr/bin/env python3
"""Privileged network setup for the Linux client.

The GUI never runs as root.  ``LinuxNet`` invokes this script through
``pkexec`` with one of two verbs:

    hotspot-bypass-net up <uid>   create hbvpn0, assign it to <uid>, route all
                                  traffic through it and point DNS at the tunnel
    hotspot-bypass-net down       remove the device and its routes

Only standard-library modules are used so the helper can run from a .deb, an
AppImage, or the source tree.  It is installed as
``/usr/lib/hotspot-bypass/hotspot-bypass-net`` with a matching polkit policy.
"""
import os
import shutil
import subprocess
import sys

DEVICE = "hbvpn0"
ADDRESS = "10.0.0.2/24"
DNS = "8.8.8.8"
ROUTES = ("0.0.0.0/1", "128.0.0.0/1")
MAX_UID = 2 ** 32 - 1


def parse_uid(value):
    """Return a valid uid or raise ValueError."""
    text = str(value)
    if not text.isdigit():
        raise ValueError("uid must be a non-negative integer")
    uid = int(text)
    if uid > MAX_UID:
        raise ValueError("uid is out of range")
    return uid


def parse_args(argv):
    """Return (verb, uid) for the helper command line."""
    if not argv:
        raise ValueError("usage: hotspot-bypass-net up <uid> | down")
    verb = argv[0]
    if verb == "up":
        if len(argv) != 2:
            raise ValueError("up needs exactly one argument: <uid>")
        return verb, parse_uid(argv[1])
    if verb == "down":
        if len(argv) != 1:
            raise ValueError("down takes no arguments")
        return verb, None
    raise ValueError(f"unknown command: {verb}")


def validate_invoker(uid, pkexec_uid):
    """When started by pkexec, the requested uid must be the caller's uid."""
    if pkexec_uid in (None, ""):
        return
    if not str(pkexec_uid).isdigit() or int(pkexec_uid) != uid:
        raise PermissionError("the requested uid does not match the caller")


def interface_commands(uid):
    """Commands that create and configure the tunnel device."""
    uid = str(uid)
    return [
        # Remove leftovers from a previous run; missing device is fine.
        ["ip", "link", "delete", DEVICE],
        # ip tuntap creates a persistent device: it survives this helper
        # exiting, which is required because tun2socks opens it afterwards.
        ["ip", "tuntap", "add", "dev", DEVICE, "mode", "tun", "user", uid],
        ["ip", "addr", "add", ADDRESS, "dev", DEVICE],
        ["ip", "link", "set", DEVICE, "up"],
        ["ip", "route", "replace", ROUTES[0], "dev", DEVICE, "metric", "1"],
        ["ip", "route", "replace", ROUTES[1], "dev", DEVICE, "metric", "1"],
    ]


def dns_commands():
    """Commands that send DNS lookups through the tunnel (systemd-resolved)."""
    return [
        ["resolvectl", "dns", DEVICE, DNS],
        ["resolvectl", "domain", DEVICE, "~."],
    ]


def down_commands():
    return [
        ["resolvectl", "revert", DEVICE],
        ["ip", "link", "delete", DEVICE],
    ]


def _run(command, check=True):
    result = subprocess.run(command, capture_output=True, text=True)
    if check and result.returncode != 0:
        detail = (result.stderr or result.stdout).strip()
        raise RuntimeError(
            f"{' '.join(command)} failed"
            + (f": {detail}" if detail else f" (exit code {result.returncode})")
        )
    return result


def _device_exists():
    return subprocess.run(
        ["ip", "link", "show", "dev", DEVICE], capture_output=True
    ).returncode == 0


def _resolved_available():
    if not shutil.which("resolvectl"):
        return False
    return subprocess.run(
        ["resolvectl", "status"], capture_output=True
    ).returncode == 0


def _validate_user(uid):
    import pwd  # Unix-only, imported lazily so the module is importable anywhere

    try:
        pwd.getpwuid(uid)
    except KeyError:
        raise RuntimeError(f"there is no local user with uid {uid}") from None


def up(uid):
    _validate_user(uid)
    commands = interface_commands(uid)
    # The first command removes leftovers from an interrupted run; a missing
    # device is expected and must not abort the setup.
    _run(commands[0], check=False)
    for command in commands[1:]:
        _run(command)

    if _resolved_available():
        for command in dns_commands():
            result = _run(command, check=False)
            if result.returncode != 0:
                detail = (result.stderr or result.stdout).strip()
                print(f"warning: {' '.join(command)} failed: {detail}")
    else:
        print(
            "warning: systemd-resolved is not available; DNS was not moved "
            "to the tunnel (lookups may bypass the VPN)."
        )
    return 0


def down():
    if not _device_exists():
        return 0
    revert, delete = down_commands()
    if shutil.which("resolvectl"):
        result = _run(revert, check=False)
        if result.returncode != 0:
            detail = (result.stderr or result.stdout).strip()
            print(f"warning: could not revert DNS settings: {detail}")
    _run(delete)
    return 0


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    try:
        verb, uid = parse_args(argv)
    except ValueError as error:
        print(f"error: {error}", file=sys.stderr)
        return 2

    if not hasattr(os, "geteuid") or os.geteuid() != 0:
        print("error: this helper must run as root (use pkexec).", file=sys.stderr)
        return 2

    try:
        if verb == "up":
            validate_invoker(uid, os.environ.get("PKEXEC_UID"))
            return up(uid)
        return down()
    except (RuntimeError, PermissionError, OSError) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
