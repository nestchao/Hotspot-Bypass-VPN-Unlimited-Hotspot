"""Linux backend and privileged-helper behaviour.

These tests never touch the real network: they assert the exact command lines
the helper will run as root and exercise dependency extraction with a fake
download function.
"""
import importlib
import io
import os
from pathlib import Path
import sys
import zipfile

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
netplatform = importlib.import_module("netplatform")
linux_helper = importlib.import_module("linux_helper")


def test_tun2socks_urls_follow_the_architecture():
    backend = netplatform.LinuxNet(lambda _message: None, "/tmp/bin")

    amd64 = backend.dependencies("amd64")[0]
    assert amd64.url.endswith("/tun2socks-linux-amd64.zip")
    assert amd64.member == "tun2socks-linux-amd64"
    assert amd64.name == "tun2socks"
    assert amd64.executable

    arm64 = backend.dependencies("arm64")[0]
    assert arm64.url.endswith("/tun2socks-linux-arm64.zip")
    assert arm64.member == "tun2socks-linux-arm64"


def test_interface_commands_create_the_documented_device():
    assert linux_helper.interface_commands(1000) == [
        ["ip", "link", "delete", "hbvpn0"],
        ["ip", "tuntap", "add", "dev", "hbvpn0", "mode", "tun", "user", "1000"],
        ["ip", "addr", "add", "10.0.0.2/24", "dev", "hbvpn0"],
        ["ip", "link", "set", "hbvpn0", "up"],
        ["ip", "route", "replace", "0.0.0.0/1", "dev", "hbvpn0", "metric", "1"],
        ["ip", "route", "replace", "128.0.0.0/1", "dev", "hbvpn0", "metric", "1"],
    ]


def test_dns_and_teardown_commands():
    assert linux_helper.dns_commands() == [
        ["resolvectl", "dns", "hbvpn0", "8.8.8.8"],
        ["resolvectl", "domain", "hbvpn0", "~."],
    ]
    assert linux_helper.down_commands() == [
        ["resolvectl", "revert", "hbvpn0"],
        ["ip", "link", "delete", "hbvpn0"],
    ]


def test_the_chosen_dns_server_reaches_the_system(monkeypatch, tmp_path):
    run = FakeRun()
    _fake_helper(monkeypatch, run)
    monkeypatch.setattr(linux_helper, "_resolved_available", lambda: True)
    assert linux_helper.up(1000, "9.9.9.9") == 0
    assert ["resolvectl", "dns", "hbvpn0", "9.9.9.9"] in run.commands

    linux = netplatform.LinuxNet(lambda _message: None, str(tmp_path), "9.9.9.9")
    calls = []
    monkeypatch.setattr(linux, "_run_helper", lambda *args, **_kwargs: calls.append(args))
    monkeypatch.setattr(netplatform.os, "getuid", lambda: 1000, raising=False)
    linux.prepare()
    assert calls == [("up", "1000", "9.9.9.9")]

    commands = []
    monkeypatch.setattr(netplatform.subprocess, "run", lambda command, **_kwargs: commands.append(command))
    netplatform.WindowsNet(lambda _message: None, str(tmp_path), "9.9.9.9").configure()
    assert commands[1] == ["netsh", "interface", "ip", "set", "dns", "name=LaptopProxyVPN",
                           "static", "9.9.9.9", "validate=no"]


@pytest.mark.parametrize("dns", [
    "", "dns.google", "8.8.8", "::1", "127.0.0.1", "0.0.0.0", "224.0.0.1", "169.254.1.1",
    "255.255.255.255", "8.8.8.8; reboot", "-h",
])
def test_unusable_dns_servers_are_refused(dns):
    with pytest.raises(ValueError):
        linux_helper.parse_args(["up", "1000", dns])


def test_failed_sites_stay_out_of_the_log(tmp_path):
    command = netplatform.WindowsNet(print, str(tmp_path)).command("t", "192.168.49.1", 8080)
    assert command[command.index("-loglevel") + 1] == "error"


def test_ipv6_block_covers_everything_and_is_undone():
    assert linux_helper.ipv6_block_commands() == [
        ["ip", "-6", "route", "replace", "unreachable", "::/1", "metric", "1"],
        ["ip", "-6", "route", "replace", "unreachable", "8000::/1", "metric", "1"],
    ]
    assert linux_helper.ipv6_unblock_commands() == [
        ["ip", "-6", "route", "del", "unreachable", "::/1", "metric", "1"],
        ["ip", "-6", "route", "del", "unreachable", "8000::/1", "metric", "1"],
    ]


class FakeRun:
    """Records helper commands; those starting with ``failing`` return an error."""

    def __init__(self, failing=()):
        self.commands = []
        self.failing = failing

    def __call__(self, command, check=True):
        self.commands.append(command)
        failed = bool(self.failing) and command[:len(self.failing)] == list(self.failing)
        if failed and check:
            raise RuntimeError("failed")
        return type("Result", (), {"returncode": int(failed), "stdout": "", "stderr": ""})()


def _fake_helper(monkeypatch, run, ipv6=True, device=True):
    monkeypatch.setattr(linux_helper, "_run", run)
    monkeypatch.setattr(linux_helper, "_validate_user", lambda _uid: None)
    monkeypatch.setattr(linux_helper, "_resolved_available", lambda: False)
    monkeypatch.setattr(linux_helper, "_ipv6_enabled", lambda: ipv6)
    monkeypatch.setattr(linux_helper, "_device_exists", lambda: device)


def test_up_undoes_everything_when_ipv6_cannot_be_blocked(monkeypatch):
    run = FakeRun(failing=("ip", "-6", "route", "replace"))
    _fake_helper(monkeypatch, run)
    with pytest.raises(RuntimeError):
        linux_helper.up(1000)
    assert run.commands[-3:] == [["ip", "link", "delete", "hbvpn0"],
                                 *linux_helper.ipv6_unblock_commands()]


def test_up_works_on_a_computer_without_ipv6(monkeypatch):
    run = FakeRun(failing=("ip", "-6"))
    _fake_helper(monkeypatch, run, ipv6=False)
    assert linux_helper.up(1000) == 0


def test_down_unblocks_ipv6_even_without_the_device(monkeypatch):
    run = FakeRun()
    _fake_helper(monkeypatch, run, device=False)
    assert linux_helper.down() == 0
    assert run.commands == linux_helper.ipv6_unblock_commands()


@pytest.mark.parametrize("output, blocked", [
    ("unreachable ::/1 dev lo metric 1 error -113 pref medium\n", True),
    ("unreachable 8000::/1 dev lo metric 1 error -101 pref medium\n", True),
    ("unreachable fd00::/8 dev lo metric 1 error -101 pref medium\n", False),
    ("", False),
])
def test_leftover_ipv6_block_is_recognised(monkeypatch, tmp_path, output, blocked):
    backend = netplatform.LinuxNet(lambda _message: None, str(tmp_path))
    monkeypatch.setattr(netplatform.subprocess, "run",
                        lambda *_a, **_k: type("Result", (), {"stdout": output})())
    assert backend._ipv6_blocked() is blocked


def test_windows_sends_ipv6_into_the_tunnel_and_cleans_up(monkeypatch, tmp_path):
    commands = []

    def run(command, **_kwargs):
        commands.append(command)
        return type("Result", (), {"returncode": 0, "stdout": b"", "stderr": b""})()

    monkeypatch.setattr(netplatform.subprocess, "run", run)
    logs = []
    backend = netplatform.WindowsNet(logs.append, str(tmp_path))

    backend.add_routes()
    for route in ("::/1", "8000::/1"):
        assert ["netsh", "interface", "ipv6", "add", "route", route,
                "interface=LaptopProxyVPN", "metric=1", "store=active"] in commands
    assert logs == []

    commands.clear()
    backend.clean_routes()
    for route in ("::/1", "8000::/1"):
        assert ["netsh", "interface", "ipv6", "delete", "route", route,
                "interface=LaptopProxyVPN", "store=active"] in commands


def test_windows_warns_when_ipv6_could_not_be_routed(monkeypatch, tmp_path):
    monkeypatch.setattr(
        netplatform.subprocess, "run",
        lambda command, **_k: type("Result", (), {"returncode": int("ipv6" in command)})())
    logs = []
    netplatform.WindowsNet(logs.append, str(tmp_path)).add_routes()
    assert len(logs) == 1 and "IPv6" in logs[0]


@pytest.mark.parametrize("argv", [
    [],                         # missing verb
    ["bogus"],                  # unknown verb
    ["up"],                     # missing uid
    ["up", "abc"],              # non-numeric uid
    ["up", "-1"],               # negative uid
    ["up", str(2 ** 32)],       # out of range
    ["up", "1000", "extra"],    # too many arguments
    ["down", "1000"],           # down takes no uid
])
def test_parse_args_rejects_bad_input(argv):
    with pytest.raises(ValueError):
        linux_helper.parse_args(argv)


def test_parse_args_accepts_valid_commands():
    assert linux_helper.parse_args(["up", "1000"]) == ("up", 1000, "8.8.8.8")
    assert linux_helper.parse_args(["up", "1000", "1.1.1.1"]) == ("up", 1000, "1.1.1.1")
    assert linux_helper.parse_args(["up", "0"]) == ("up", 0, "8.8.8.8")
    assert linux_helper.parse_args(["down"]) == ("down", None, None)


def test_helper_refuses_to_act_for_a_different_uid():
    linux_helper.validate_invoker(1000, "1000")
    with pytest.raises(PermissionError):
        linux_helper.validate_invoker(1000, "0")
    with pytest.raises(PermissionError):
        linux_helper.validate_invoker(1000, "not-a-uid")
    # Running via sudo (no PKEXEC_UID) is allowed for a root-called helper.
    linux_helper.validate_invoker(1000, None)


def test_dependencies_are_extracted_and_the_arch_is_remembered(tmp_path, monkeypatch):
    # The fake zips below cannot match the pinned release checksums.
    monkeypatch.setattr(netplatform, "TUN2SOCKS_SHA256", {})
    backend = netplatform.LinuxNet(lambda _message: None, str(tmp_path))
    downloads = []

    def download(url):
        downloads.append(url)
        entry = url.rsplit("/", 1)[-1][:-len(".zip")]
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            archive.writestr(entry, b"fake tun2socks")
        return buffer.getvalue()

    path = backend.ensure_dependencies("arm64", download)
    assert path == os.path.join(str(tmp_path), "tun2socks")
    assert Path(path).read_bytes() == b"fake tun2socks"
    assert (tmp_path / "arch.txt").read_text() == "arm64"
    assert downloads == [
        "https://github.com/xjasonlyu/tun2socks/releases/download/"
        "v2.5.2/tun2socks-linux-arm64.zip"
    ]

    # A second run uses the cached files and downloads nothing.
    assert backend.dependencies_ready("arm64")
    backend.ensure_dependencies("arm64", download)
    assert len(downloads) == 1


def test_switching_arch_replaces_cached_binaries(tmp_path, monkeypatch):
    monkeypatch.setattr(netplatform, "TUN2SOCKS_SHA256", {})
    backend = netplatform.LinuxNet(lambda _message: None, str(tmp_path))
    (tmp_path / "tun2socks").write_bytes(b"old")
    (tmp_path / "arch.txt").write_text("amd64")

    def download(url):
        entry = url.rsplit("/", 1)[-1][:-len(".zip")]
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            archive.writestr(entry, b"new")
        return buffer.getvalue()

    assert not backend.dependencies_ready("arm64")
    backend.ensure_dependencies("arm64", download)
    assert (tmp_path / "tun2socks").read_bytes() == b"new"
    assert (tmp_path / "arch.txt").read_text() == "arm64"


def test_appimage_helper_is_staged_where_root_can_read_it(monkeypatch, tmp_path):
    backend = netplatform.LinuxNet(lambda _message: None, str(tmp_path))
    source = tmp_path / ".mount_abc" / "hotspot-bypass-net"
    source.parent.mkdir()
    source.write_text("#!/usr/bin/env python3\n")
    monkeypatch.setenv("APPIMAGE", str(tmp_path / "app.AppImage"))

    staged, directory = backend._stage_for_elevation(str(source))
    try:
        assert directory and os.path.isdir(directory)
        assert staged != str(source)
        assert Path(staged).read_text() == source.read_text()
        assert os.access(staged, os.X_OK)
    finally:
        netplatform.shutil.rmtree(directory, ignore_errors=True)


def test_helper_outside_an_appimage_is_used_in_place(monkeypatch, tmp_path):
    backend = netplatform.LinuxNet(lambda _message: None, str(tmp_path))
    source = tmp_path / "hotspot-bypass-net"
    source.write_text("#!/usr/bin/env python3\n")
    monkeypatch.delenv("APPIMAGE", raising=False)

    assert backend._stage_for_elevation(str(source)) == (str(source), None)


def test_every_tun2socks_download_is_pinned():
    for backend in (netplatform.LinuxNet(lambda _message: None, "/tmp/bin"),
                    netplatform.WindowsNet(lambda _message: None, "/tmp/bin")):
        for arch in ("amd64", "arm64"):
            tun2socks = backend.dependencies(arch)[0]
            assert len(tun2socks.sha256) == 64, (backend.name, arch)


def test_a_download_with_the_wrong_checksum_is_not_installed(tmp_path):
    backend = netplatform.LinuxNet(lambda _message: None, str(tmp_path))

    def download(url):
        entry = url.rsplit("/", 1)[-1][:-len(".zip")]
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            archive.writestr(entry, b"tampered")
        return buffer.getvalue()

    with pytest.raises(RuntimeError, match="expected checksum"):
        backend.ensure_dependencies("amd64", download)
    assert not (tmp_path / "tun2socks").exists()
    assert not backend.dependencies_ready("amd64")
