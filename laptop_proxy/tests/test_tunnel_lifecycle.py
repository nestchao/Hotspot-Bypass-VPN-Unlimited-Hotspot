import importlib
from pathlib import Path
import sys
import threading

import pytest

pytest.importorskip("customtkinter")
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
main = importlib.import_module("main")


def test_first_failed_proxy_probe_marks_tunnel_unhealthy_and_stops_sharing(monkeypatch):
    events = []
    tunnel = main.TunManager("192.168.49.1", 8080, 8081, lambda message: None,
                             on_tunnel_lost=lambda: events.append("lost"))
    tunnel._monitoring_active = True
    tunnel._connection_healthy = True
    sleeps = 0

    def sleep(_duration):
        nonlocal sleeps
        sleeps += 1
        if sleeps > 1:
            tunnel._monitoring_active = False

    def disconnected(*_args, **_kwargs):
        raise OSError("proxy unreachable")

    monkeypatch.setattr(main.time, "sleep", sleep)
    monkeypatch.setattr(main.socket, "create_connection", disconnected)
    tunnel._monitor_health()
    assert events == ["lost"]
    assert not tunnel._connection_healthy


def test_tunnel_loss_callback_stops_active_console_sharing():
    class FakeSharing:
        needs_cleanup = True
        stopped = False

        def stop(self):
            self.stopped = True
            self.needs_cleanup = False

    class FakeRoot:
        def after(self, _delay, callback):
            callback()

    class FakeStatus:
        value = None

        def set(self, value):
            self.value = value

    app = main.App.__new__(main.App)
    app.ics_mgr = FakeSharing()
    app._bridge_lock = threading.RLock()
    app.root = FakeRoot()
    app.bridge_status = FakeStatus()
    app.log = lambda _message: None
    app._update_bridge_button = lambda: None
    app._on_tunnel_lost()
    assert app.ics_mgr.stopped
    assert "VPN lost" in app.bridge_status.value


def test_monitors_from_before_a_restart_exit_instead_of_piling_up(monkeypatch):
    tunnel = main.TunManager("192.168.49.1", 8080, 8081, lambda message: None)
    tunnel._monitoring_active = True
    tunnel._monitor_generation = 2
    probes = []

    monkeypatch.setattr(main.time, "sleep", lambda _duration: None)
    monkeypatch.setattr(main.socket, "create_connection",
                        lambda *args, **kwargs: probes.append(args))

    # A health monitor started before the latest restart stops without probing.
    tunnel._monitor_health(generation=1)
    tunnel._monitor_process(generation=1)
    assert probes == []
    assert tunnel._monitor_is_current(2)
    assert not tunnel._monitor_is_current(1)


def test_tunnel_waits_for_the_phone_and_restarts_only_once_it_answers(monkeypatch):
    tunnel = main.TunManager("192.168.49.1", 8080, 8081, lambda message: None)
    tunnel._monitoring_active = True
    tunnel._connection_healthy = True
    answers = iter([False, False, False, True])
    last_answer = []
    restarts = []

    class Connection:
        def __enter__(self):
            return self

        def __exit__(self, *_args):
            return False

    def connect(*_args, **_kwargs):
        answer = next(answers)
        last_answer.append(answer)
        if not answer:
            raise OSError("proxy unreachable")
        return Connection()

    monkeypatch.setattr(main.time, "sleep", lambda _duration: None)
    monkeypatch.setattr(main.socket, "create_connection", connect)
    monkeypatch.setattr(tunnel, "_restart_tun2socks",
                        lambda: restarts.append("phone answering" if last_answer[-1] else "phone away"))

    tunnel._monitor_health()
    # No restart while the phone was out of reach, one restart when it came back.
    assert restarts == ["phone answering"]
    assert tunnel.state_changed.is_set()


def test_a_failed_restart_is_retried_before_giving_up(monkeypatch):
    messages = []
    tunnel = main.TunManager("192.168.49.1", 8080, 8081, messages.append)
    tunnel._monitoring_active = True
    attempts = []

    def restart_once():
        attempts.append(1)
        if len(attempts) < 3:
            raise RuntimeError("phone not answering yet")

    monkeypatch.setattr(main.time, "sleep", lambda _duration: None)
    monkeypatch.setattr(tunnel, "_restart_once", restart_once)
    monkeypatch.setattr(tunnel, "_start_monitors", lambda: None)

    tunnel._restart_tun2socks()
    assert len(attempts) == 3
    assert tunnel._monitoring_active
    assert tunnel._connection_healthy


def test_the_tunnel_gives_up_after_the_last_restart_attempt(monkeypatch):
    tunnel = main.TunManager("192.168.49.1", 8080, 8081, lambda message: None)
    tunnel._monitoring_active = True

    def restart_once():
        raise RuntimeError("still down")

    monkeypatch.setattr(main.time, "sleep", lambda _duration: None)
    monkeypatch.setattr(tunnel, "_restart_once", restart_once)

    tunnel._restart_tun2socks()
    assert not tunnel._monitoring_active
    assert tunnel.state_changed.is_set()
