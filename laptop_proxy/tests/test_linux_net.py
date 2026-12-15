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
    assert linux_helper.parse_args(["up", "1000"]) == ("up", 1000)
    assert linux_helper.parse_args(["up", "0"]) == ("up", 0)
    assert linux_helper.parse_args(["down"]) == ("down", None)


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


def test_every_windows_download_is_pinned():
    backend = netplatform.WindowsNet(lambda _message: None, "/tmp/bin")
    for arch in ("amd64", "arm64"):
        for dependency in backend.dependencies(arch):
            assert len(dependency.sha256) == 64, (dependency.name, arch)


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
