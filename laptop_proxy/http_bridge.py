"""Local HTTP proxy that forwards to the phone's SOCKS5 proxy.

Used while downloading tun2socks/Wintun, before the VPN adapter exists.
"""
import select
import socket
import struct
import threading

# Reaching the phone is a LAN hop, so it should answer almost immediately.
PHONE_CONNECT_TIMEOUT = 5
# The phone gives itself 15 s to reach the target over mobile data (see
# ProxyServer.Config.connectTimeoutMs), so the bridge must wait longer than that
# for its SOCKS reply. Giving up after 5 s turned slow mobile connections into
# a vague "502 Bad Gateway" (issue #21).
PHONE_REPLY_TIMEOUT = 20

SOCKS_REPLY_TEXT = {
    1: "the phone's proxy reported a general failure",
    2: "the phone's proxy refused the connection",
    3: "the phone has no network route to the internet",
    4: "the phone cannot reach the host",
    5: "the phone could not connect to the host (does it have mobile data?)",
    7: "the phone's proxy does not support this request",
    8: "the phone's proxy does not support this address",
}


class SocksError(Exception):
    """A failed attempt to reach a target through the phone; the text says why."""


def probe_phone(host, port, timeout=PHONE_CONNECT_TIMEOUT):
    """Raise SocksError with a helpful message unless the phone's proxy accepts connections."""
    try:
        socket.create_connection((host, port), timeout=timeout).close()
    except socket.timeout:
        raise SocksError(
            f"Cannot reach the phone at {host}:{port} (no answer). Join the phone's "
            "Wi-Fi Direct network on this PC and make sure Share is running on the phone."
        ) from None
    except OSError as error:
        raise SocksError(
            f"Cannot reach the phone at {host}:{port} ({error.strerror or error}). "
            "Make sure Share is running on the phone and this PC is on its Wi-Fi Direct network."
        ) from None


class HttpSocksBridge:
    def __init__(self, local_port, socks_host, socks_port, log_fn=None):
        self.local_port = local_port
        self.socks_host = socks_host
        self.socks_port = socks_port
        self.log = log_fn or print
        self._running = False
        self._server = None
        self.last_error = ""

    def start(self):
        self._running = True
        threading.Thread(target=self._serve, daemon=True).start()

    def stop(self):
        self._running = False
        if self._server:
            try:
                self._server.close()
            except OSError:
                pass

    def _serve(self):
        try:
            self._server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            self._server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            self._server.bind(("127.0.0.1", self.local_port))
            self._server.listen(100)
            self._server.settimeout(1.0)
            self.log(f"Bridge listening on 127.0.0.1:{self.local_port}")
        except Exception as e:
            self.log(f"Error starting bridge: {e}")
            return

        while self._running:
            try:
                conn, addr = self._server.accept()
                threading.Thread(target=self._handle, args=(conn,), daemon=True).start()
            except socket.timeout:
                continue
            except Exception:
                break

    def _handle(self, client):
        try:
            client.settimeout(10)
            data = b""
            while b"\r\n" not in data:
                chunk = client.recv(4096)
                if not chunk: return
                data += chunk

            first_line = data.split(b"\r\n")[0].decode("utf-8", errors="replace")
            parts = first_line.split()
            if len(parts) < 3: return
            method, target = parts[0], parts[1]

            if method.upper() == "CONNECT":
                host, port = target.rsplit(":", 1)
                port = int(port)
            else:
                from urllib.parse import urlparse
                parsed = urlparse(target)
                host, port = parsed.hostname or "", parsed.port or 80

            relay = self._socks5_connect(host, port)
            if relay is None:
                # The reason phrase ends up in the client's error message
                # ("Tunnel connection failed: 502 <reason>"), so keep it to one short line.
                reason = " ".join(self.last_error.split())[:160] or "Bad Gateway"
                client.sendall(f"HTTP/1.1 502 {reason.encode('ascii', 'replace').decode()}\r\n\r\n".encode("ascii"))
                return

            if method.upper() == "CONNECT":
                client.sendall(b"HTTP/1.1 200 Connection Established\r\n\r\n")
                self._pipe(client, relay)
            else:
                relay.sendall(data)
                self._pipe(client, relay)
        except Exception as e:
            self.log(f"Bridge handler error: {e}")
        finally:
            try: client.close()
            except OSError: pass

    def _open_socks5(self, host, port):
        """Connect to host:port through the phone's SOCKS5 proxy, or raise SocksError."""
        try:
            s = socket.create_connection((self.socks_host, self.socks_port), timeout=PHONE_CONNECT_TIMEOUT)
        except OSError as error:
            raise SocksError(
                f"cannot reach the phone at {self.socks_host}:{self.socks_port} "
                f"({error.strerror or error or 'no answer'})"
            ) from None
        try:
            s.settimeout(PHONE_REPLY_TIMEOUT)
            s.sendall(b"\x05\x01\x00")
            greeting = s.recv(2)
            if len(greeting) < 2 or greeting[1] != 0x00:
                raise SocksError("the phone's proxy did not accept the handshake")

            try:
                ipv4 = socket.inet_aton(host)
            except OSError:
                ipv4 = None
            if ipv4 is not None:
                s.sendall(b"\x05\x01\x00\x01" + ipv4 + struct.pack(">H", port))
            else:
                host_bytes = host.encode()
                s.sendall(b"\x05\x01\x00\x03" + bytes([len(host_bytes)]) + host_bytes + struct.pack(">H", port))

            reply = self._recv_exact(s, 10)
            if len(reply) < 2:
                raise SocksError("the phone's proxy closed the connection without answering")
            if reply[1] != 0x00:
                raise SocksError(SOCKS_REPLY_TEXT.get(reply[1], f"the phone's proxy returned error {reply[1]}"))
            return s
        except socket.timeout:
            s.close()
            raise SocksError(
                f"timed out waiting for the phone to reach {host}:{port} "
                "(slow or no mobile data on the phone?)"
            ) from None
        except SocksError:
            s.close()
            raise
        except OSError as error:
            s.close()
            raise SocksError(f"connection to the phone failed ({error.strerror or error})") from None

    @staticmethod
    def _recv_exact(sock, size):
        data = b""
        while len(data) < size:
            chunk = sock.recv(size - len(data))
            if not chunk:
                break
            data += chunk
        return data

    def _socks5_connect(self, host, port):
        """Returns a connected socket, or None (reason in self.last_error and the log)."""
        try:
            relay = self._open_socks5(host, port)
        except SocksError as error:
            self.last_error = str(error)
            self.log(f"Could not reach {host}:{port}: {error}")
            return None
        self.last_error = ""
        return relay

    def _pipe(self, a, b):
        a.settimeout(None)
        b.settimeout(None)
        sockets = [a, b]
        try:
            while True:
                r, _, e = select.select(sockets, [], sockets, 30)
                if e: break
                for s in r:
                    other = b if s is a else a
                    chunk = s.recv(32768)
                    if not chunk: return
                    other.sendall(chunk)
        finally:
            for s in (a, b):
                try: s.close()
                except OSError: pass
