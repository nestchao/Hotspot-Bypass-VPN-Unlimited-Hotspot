import importlib
from pathlib import Path
import sys

import pytest

pytest.importorskip("customtkinter")
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
main = importlib.import_module("main")


def _env(monkeypatch, wow=None, arch=None, machine=""):
    for key, value in (("PROCESSOR_ARCHITEW6432", wow), ("PROCESSOR_ARCHITECTURE", arch)):
        if value is None:
            monkeypatch.delenv(key, raising=False)
        else:
            monkeypatch.setenv(key, value)
    monkeypatch.setattr(main.platform, "machine", lambda: machine)


def test_native_arm64(monkeypatch):
    _env(monkeypatch, arch="ARM64", machine="ARM64")
    assert main.native_arch() == "arm64"


def test_x64_python_emulated_on_arm_is_arm64(monkeypatch):
    _env(monkeypatch, wow="ARM64", arch="AMD64", machine="AMD64")
    assert main.native_arch() == "arm64"


def test_plain_x64(monkeypatch):
    _env(monkeypatch, arch="AMD64", machine="AMD64")
    assert main.native_arch() == "amd64"


def test_console_sharing_is_disabled():
    assert main.CONSOLE_SHARING_ENABLED is False
