import importlib
import os
import re
import sys

import pytest

pytest.importorskip("customtkinter", exc_type=ImportError)
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))
main = importlib.import_module("main")


@pytest.mark.parametrize("own_ip, expected", [("192.168.49.23", True), ("192.168.1.23", False)])
def test_on_phone_wifi_compares_the_network(monkeypatch, own_ip, expected):
    class Probe:
        def __init__(self, *_args): pass
        def __enter__(self): return self
        def __exit__(self, *_args): pass
        def connect(self, _address): pass
        def getsockname(self): return (own_ip, 5000)

    monkeypatch.setattr(main.socket, "socket", Probe)
    assert main.on_phone_wifi("192.168.49.1") is expected


def test_on_phone_wifi_accepts_a_half_typed_address():
    assert main.on_phone_wifi("not an address") is False


def test_guide_page_has_every_file_it_uses():
    page = main.guide_page()
    text = page.read_text(encoding="utf-8")
    assert "http://" not in text and "https://" not in text  # The laptop is offline when it opens this.
    assert re.search(r"\$\{guide\}-\$\{lang\}\.mp4", text)
    for guide in ("phone", "laptop"):
        for lang in ("en", "zh"):
            assert (page.parent / f"{guide}-{lang}.mp4").is_file()
            for step in range(1, 7):
                assert (page.parent / f"{guide}-{lang}-{step}.webp").is_file()


def test_open_guide_reports_a_missing_page(monkeypatch, tmp_path):
    monkeypatch.setattr(main, "guide_page", lambda: tmp_path / "index.html")
    assert main.open_guide() is False
