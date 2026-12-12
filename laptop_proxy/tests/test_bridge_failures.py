"""Bridge and phone-reachability behaviour (issue #21: vague "502 Bad Gateway")."""
import socket
import threading

import pytest

# main imports customtkinter (and so tkinter); skip where the GUI toolkit is unavailable.
pytest.importorskip("customtkinter")
import main  # noqa: E402
from main import HttpSocksBridge, SocksError, TunManager, probe_phone  # noqa: E402


class FakeSocksServer:
    """Accepts one SOCKS5 CONNECT, records the request bytes and replies success."""

    def __init__(self):
        self.server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.server.bind(("127.0.0.1", 0))
        self.server.listen(1)
        self.port = self.server.getsockname()[1]
        self.request = None
        self.thread = threading.Thread(target=self._serve, daemon=True)
        self.thread.start()

    def _recv_exact(self, conn, size):
        data = b""
        while len(data) < size:
            chunk = conn.recv(size - len(data))
            if not chunk:
                raise EOFError
            data += chunk
        return data

    def _serve(self):
        conn, _ = self.server.accept()
        with conn:
            self._recv_exact(conn, 3)  # greeting
            conn.sendall(b"\x05\x00")
            head = self._recv_exact(conn, 4)
            if head[3] == 1:
                rest = self._recv_exact(conn, 4 + 2)
            else:
                length = self._recv_exact(conn, 1)
                rest = length + self._recv_exact(conn, length[0] + 2)
            self.request = head + rest
            conn.sendall(b"\x05\x00\x00\x01" + b"\x00" * 6)

    def close(self):
        self.thread.join(timeout=2)
        self.server.close()


def test_ipv4_target_uses_address_type_1():
    fake = FakeSocksServer()
    bridge = HttpSocksBridge(0, "127.0.0.1", fake.port, log_fn=lambda _m: None)
    sock = bridge._socks5_connect("93.184.216.34", 443)
    assert sock is not None
    sock.close()
    fake.close()
    assert fake.request == b"\x05\x01\x00\x01" + bytes([93, 184, 216, 34]) + (443).to_bytes(2, "big")


def test_hostname_target_uses_address_type_3():
    fake = FakeSocksServer()
    bridge = HttpSocksBridge(0, "127.0.0.1", fake.port, log_fn=lambda _m: None)
    sock = bridge._socks5_connect("github.com", 443)
    assert sock is not None
    sock.close()
    fake.close()
    assert fake.request == b"\x05\x01\x00\x03" + bytes([10]) + b"github.com" + (443).to_bytes(2, "big")


def test_unreachable_proxy_returns_none():
    unused = socket.socket()
    unused.bind(("127.0.0.1", 0))
    port = unused.getsockname()[1]
    unused.close()
    bridge = HttpSocksBridge(0, "127.0.0.1", port, log_fn=lambda _m: None)
    assert bridge._socks5_connect("github.com", 443) is None


# --- Failure reasons and timeouts (issue #21) --------------------------------

import time
import urllib.request


class ScriptedSocks:
    """Fake phone proxy: accepts the SOCKS5 handshake, waits `delay`, then sends `reply_code`."""

    def __init__(self, reply_code=0, delay=0.0, answer=True):
        self.reply_code = reply_code
        self.delay = delay
        self.answer = answer
        self.server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.server.bind(("127.0.0.1", 0))
        self.server.listen(5)
        self.port = self.server.getsockname()[1]
        threading.Thread(target=self._serve, daemon=True).start()

    def _serve(self):
        while True:
            try:
                conn, _ = self.server.accept()
            except OSError:
                return
            threading.Thread(target=self._handle, args=(conn,), daemon=True).start()

    def _handle(self, conn):
        try:
            conn.recv(3)
            conn.sendall(b"\x05\x00")
            conn.recv(256)
            time.sleep(self.delay)
            if self.answer:
                conn.sendall(bytes([5, self.reply_code, 0, 1, 0, 0, 0, 0, 0, 0]))
                time.sleep(0.2)
        except OSError:
            pass
        finally:
            conn.close()

    def close(self):
        self.server.close()


def _free_port():
    sock = socket.socket()
    sock.bind(("127.0.0.1", 0))
    port = sock.getsockname()[1]
    sock.close()
    return port


def _bridge(port):
    logs = []
    return HttpSocksBridge(0, "127.0.0.1", port, log_fn=logs.append), logs


def test_reply_wait_is_longer_than_the_phones_own_connect_timeout():
    # ProxyServer.Config.connectTimeoutMs is 15 s; waiting less made slow mobile
    # connections fail with "502 Bad Gateway" after 5 s.
    assert main.PHONE_REPLY_TIMEOUT > 15


def test_slow_phone_reply_still_succeeds(monkeypatch):
    monkeypatch.setattr(main, "PHONE_REPLY_TIMEOUT", 3)
    phone = ScriptedSocks(delay=0.8)  # longer than the old fixed 5 s would be at this scale
    bridge, _ = _bridge(phone.port)
    sock = bridge._socks5_connect("github.com", 443)
    assert sock is not None
    sock.close()
    phone.close()


@pytest.mark.parametrize("code, expected", [
    (2, "refused"),
    (3, "no network route"),
    (4, "cannot reach the host"),
    (5, "mobile data"),
    (7, "does not support"),
])
def test_phone_error_codes_are_explained(code, expected):
    phone = ScriptedSocks(reply_code=code)
    bridge, logs = _bridge(phone.port)
    assert bridge._socks5_connect("github.com", 443) is None
    phone.close()
    assert expected in bridge.last_error
    assert any(expected in line for line in logs)


def test_phone_that_never_answers_reports_a_timeout(monkeypatch):
    monkeypatch.setattr(main, "PHONE_REPLY_TIMEOUT", 0.5)
    phone = ScriptedSocks(delay=5, answer=False)
    bridge, _ = _bridge(phone.port)
    started = time.time()
    assert bridge._socks5_connect("github.com", 443) is None
    phone.close()
    assert time.time() - started < 3
    assert "timed out waiting for the phone" in bridge.last_error


def test_phone_that_hangs_up_is_reported():
    phone = ScriptedSocks(answer=False)
    bridge, _ = _bridge(phone.port)
    assert bridge._socks5_connect("github.com", 443) is None
    phone.close()
    assert "closed the connection without answering" in bridge.last_error


def test_unreachable_phone_is_reported_with_its_address():
    port = _free_port()
    bridge, _ = _bridge(port)
    assert bridge._socks5_connect("github.com", 443) is None
    assert f"cannot reach the phone at 127.0.0.1:{port}" in bridge.last_error


def test_client_sees_the_reason_instead_of_a_bare_502():
    phone = ScriptedSocks(reply_code=5)
    local = _free_port()
    bridge = HttpSocksBridge(local, "127.0.0.1", phone.port, log_fn=lambda _m: None)
    bridge.start()
    time.sleep(0.4)
    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({"https": f"http://127.0.0.1:{local}"})
    )
    with pytest.raises(Exception) as error:
        opener.open("https://github.com/x.zip", timeout=10)
    bridge.stop()
    phone.close()
    assert "502" in str(error.value)
    assert "mobile data" in str(error.value)


def test_probe_phone_passes_when_the_proxy_is_listening():
    phone = ScriptedSocks()
    probe_phone("127.0.0.1", phone.port)
    phone.close()


def test_probe_phone_explains_what_to_check():
    with pytest.raises(SocksError) as error:
        probe_phone("127.0.0.1", _free_port())
    message = str(error.value)
    assert "Cannot reach the phone" in message
    assert "Wi-Fi Direct" in message and "Share" in message


def test_connecting_the_vpn_fails_early_when_the_phone_is_unreachable():
    logs = []
    tunnel = TunManager("127.0.0.1", _free_port(), 0, logs.append)
    with pytest.raises(RuntimeError, match="Cannot reach the phone"):
        tunnel.start()
    # It must stop before touching routes, downloads or the tun2socks process.
    assert not any("Cleaning up old routes" in line or "Downloading" in line for line in logs)
    assert tunnel.process is None


# --- Request parsing in the bridge -------------------------------------------

class RecordingSocks(FakeSocksServer):
    """Like FakeSocksServer, but also records what the client sends through the tunnel."""

    def __init__(self):
        self.tunnelled = b""
        super().__init__()

    def _serve(self):
        conn, _ = self.server.accept()
        with conn:
            self._recv_exact(conn, 3)
            conn.sendall(b"\x05\x00")
            head = self._recv_exact(conn, 4)
            if head[3] == 1:
                rest = self._recv_exact(conn, 4 + 2)
            else:
                length = self._recv_exact(conn, 1)
                rest = length + self._recv_exact(conn, length[0] + 2)
            self.request = head + rest
            conn.sendall(b"\x05\x00\x00\x01" + b"\x00" * 6)
            conn.settimeout(2)
            try:
                while True:
                    chunk = conn.recv(4096)
                    if not chunk:
                        break
                    self.tunnelled += chunk
            except OSError:
                pass


def _send_connect(bridge_port, pieces, payload):
    client = socket.create_connection(("127.0.0.1", bridge_port), timeout=5)
    for piece in pieces:
        client.sendall(piece)
        time.sleep(0.2)
    reply = b""
    while b"\r\n\r\n" not in reply:
        reply += client.recv(4096)
    client.sendall(payload)
    time.sleep(0.3)
    client.close()
    return reply


def _running_bridge(socks_port):
    local = _free_port()
    bridge = HttpSocksBridge(local, "127.0.0.1", socks_port, log_fn=lambda _m: None)
    bridge.start()
    time.sleep(0.3)
    return bridge, local


def test_connect_headers_split_across_packets_stay_out_of_the_tunnel():
    phone = RecordingSocks()
    bridge, local = _running_bridge(phone.port)
    reply = _send_connect(local, [
        b"CONNECT github.com:443 HTTP/1.1\r\n",
        b"Host: github.com:443\r\nUser-Agent: test\r\n\r\n",
    ], b"tls-client-hello")
    bridge.stop()
    phone.close()
    assert reply.startswith(b"HTTP/1.1 200")
    assert phone.tunnelled == b"tls-client-hello"


def test_connect_to_a_bracketed_ipv6_address_drops_the_brackets():
    phone = RecordingSocks()
    bridge, local = _running_bridge(phone.port)
    _send_connect(local, [b"CONNECT [2001:db8::1]:443 HTTP/1.1\r\n\r\n"], b"x")
    bridge.stop()
    phone.close()
    assert phone.request == b"\x05\x01\x00\x03" + bytes([11]) + b"2001:db8::1" + (443).to_bytes(2, "big")
