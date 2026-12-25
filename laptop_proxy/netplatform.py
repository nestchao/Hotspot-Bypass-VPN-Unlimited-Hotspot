"""Platform-specific TUN devices and routing for the desktop client.

``TunManager`` owns the tun2socks process and the health checks.  Everything
that touches the operating system's network stack lives here:

* ``WindowsNet`` uses Wintun, ``netsh`` and the classic ``route`` commands.
* ``LinuxNet`` uses the kernel's ``/dev/net/tun`` through ``linux_helper.py``,
  a small root helper invoked with ``pkexec``.

Both backends expose the same interface so the tunnel lifecycle in main.py has
a single code path.  Linux needs the privileged setup *before* tun2socks starts
(the device must already exist and be owned by the desktop user), while Windows
configures the adapter only after tun2socks created it.
"""
from dataclasses import dataclass
import hashlib
import io
import os
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile

import linux_helper

TUN2SOCKS_VERSION = "2.5.2"
TUN2SOCKS_BASE = (
    "https://github.com/xjasonlyu/tun2socks/releases/download/"
    f"v{TUN2SOCKS_VERSION}"
)

# SHA-256 of each tun2socks release zip. The Windows client runs as Administrator
# and the Linux binary carries all traffic, so a download that does not match is
# rejected instead of being run. Update these when TUN2SOCKS_VERSION changes.
TUN2SOCKS_SHA256 = {
    "windows-amd64": "06c71bc30e557ceab6964543bd0d68e1b9dfefa272b51a46f60171af621b5f42",
    "windows-arm64": "6205ddc22a991d9dba9457361b6d4fde7e51b4ca388fafa89fe883a8969202c0",
    "linux-amd64": "4aa7737009a9f06b9f4957c4fc12932ae0cd2039471d2ae4e5d4666ffeb40a2e",
    "linux-arm64": "b83bc4961b33aa3ec0399c801a97c2c47766462991ffa488a4cbaee1ab3e0bff",
}

# Installed by the .deb package and by the AppImage build.
INSTALLED_HELPER = "/usr/lib/hotspot-bypass/hotspot-bypass-net"


@dataclass(frozen=True)
class Dependency:
    """A file the tunnel needs, downloaded as a zip and extracted."""

    name: str
    url: str
    member: str = ""
    member_suffix: str = ""
    executable: bool = False
    # SHA-256 of the downloaded zip; empty means not pinned.
    sha256: str = ""


class NetBackend:
    """Common interface for the platform network stacks."""

    name = ""
    device = ""
    tun2socks_name = ""
    creationflags = 0

    def __init__(self, log, bin_dir, dns=linux_helper.DNS):
        self.log = log
        self.bin_dir = bin_dir
        self.dns = dns

    # -- dependencies ---------------------------------------------------
    @property
    def tun2socks_path(self):
        return os.path.join(self.bin_dir, self.tun2socks_name)

    def dependencies(self, arch):
        raise NotImplementedError

    def _marker_path(self):
        return os.path.join(self.bin_dir, "arch.txt")

    def _cached_arch(self):
        try:
            with open(self._marker_path(), encoding="utf-8") as handle:
                return handle.read().strip() or "amd64"
        except OSError:
            # Installs made before the marker existed were always x64.
            return "amd64"

    def dependencies_ready(self, arch):
        if self._cached_arch() != arch:
            return False
        return all(
            os.path.exists(os.path.join(self.bin_dir, dependency.name))
            for dependency in self.dependencies(arch)
        )

    def ensure_dependencies(self, arch, download):
        """Download and extract whatever is missing for ``arch``.

        ``download`` takes a URL and returns the raw bytes.  main.py supplies a
        function that fetches through the phone's proxy.
        """
        os.makedirs(self.bin_dir, exist_ok=True)
        dependencies = self.dependencies(arch)
        cached = self._cached_arch()
        if cached != arch:
            existing = [
                dependency for dependency in dependencies
                if os.path.exists(os.path.join(self.bin_dir, dependency.name))
            ]
            if existing:
                self.log(f"Replacing {cached} VPN files with {arch} ones...")
            for dependency in dependencies:
                try:
                    os.remove(os.path.join(self.bin_dir, dependency.name))
                except OSError:
                    pass

        for dependency in dependencies:
            path = os.path.join(self.bin_dir, dependency.name)
            if os.path.exists(path):
                continue
            self.log(f"Downloading {dependency.name}...")
            self._write_dependency(dependency, download(dependency.url), path)

        with open(self._marker_path(), "w", encoding="utf-8") as handle:
            handle.write(arch)
        self.log("Dependencies downloaded successfully.")
        return self.tun2socks_path

    def _write_dependency(self, dependency, data, path):
        if dependency.sha256:
            actual = hashlib.sha256(data).hexdigest()
            if actual != dependency.sha256.lower():
                raise RuntimeError(
                    f"{dependency.url} does not match its expected checksum "
                    f"(got {actual}); the file was not installed."
                )
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            if dependency.member:
                payload = archive.read(dependency.member)
            else:
                suffix = dependency.member_suffix.lower()
                matches = [
                    entry for entry in archive.infolist()
                    if not entry.is_dir()
                    and (not suffix or entry.filename.lower().endswith(suffix))
                ]
                if not matches:
                    raise RuntimeError(
                        f"{dependency.url} does not contain the expected file "
                        f"({dependency.member_suffix or 'any file'})"
                    )
                payload = archive.read(matches[0])
        with open(path + ".part", "wb") as handle:
            handle.write(payload)
        if dependency.executable:
            os.chmod(path + ".part", 0o755)
        os.replace(path + ".part", path)

    # -- tunnel lifecycle ----------------------------------------------
    def prepare(self):
        """Privileged setup that must happen before tun2socks starts."""

    def command(self, t2s_exe, phone_ip, phone_port):
        return [
            t2s_exe,
            "-device", f"tun://{self.device}",
            "-proxy", f"socks5://{phone_ip}:{phone_port}",
            # "warning" names every site that cannot be reached.
            "-loglevel", "error",
        ]

    def popen_kwargs(self):
        return {"cwd": self.bin_dir, "creationflags": self.creationflags}

    def wait_for_adapter(self, process):
        raise NotImplementedError

    def configure(self):
        """Assign the tunnel address and DNS after the adapter exists."""

    def add_routes(self):
        """Send all traffic through the tunnel."""

    def clean_routes(self):
        """Remove routes left behind by an interrupted run."""

    def teardown(self):
        """Undo configure()/prepare() and remove the virtual adapter."""


class WindowsNet(NetBackend):
    name = "Windows"
    device = "LaptopProxyVPN"
    tun2socks_name = "tun2socks.exe"
    creationflags = 0x08000000  # CREATE_NO_WINDOW

    def dependencies(self, arch):
        return [
            Dependency(
                name="tun2socks.exe",
                url=f"{TUN2SOCKS_BASE}/tun2socks-windows-{arch}.zip",
                member_suffix=".exe",
                sha256=TUN2SOCKS_SHA256.get(f"windows-{arch}", ""),
            ),
            Dependency(
                name="wintun.dll",
                url="https://www.wintun.net/builds/wintun-0.14.1.zip",
                member=f"wintun/bin/{arch}/wintun.dll",
            ),
        ]

    def wait_for_adapter(self, process):
        for _ in range(15):
            if process.poll() is not None:
                return False
            result = subprocess.run(
                ["netsh", "interface", "ipv4", "show", "interfaces"],
                capture_output=True,
            )
            # Read raw bytes: netsh prints in the OEM code page, and with
            # text=True a locale mismatch kills subprocess's reader thread
            # and leaves stdout as None ("argument of type 'NoneType' is
            # not iterable").
            output = (result.stdout or b"").decode("utf-8", errors="replace")
            if self.device in output:
                return True
            time.sleep(1)
        return False

    def configure(self):
        subprocess.run(
            ["netsh", "interface", "ip", "set", "address",
             f"name={self.device}", "static", "10.0.0.2",
             "255.255.255.0", "10.0.0.1"],
            check=True, capture_output=True,
        )
        subprocess.run(
            ["netsh", "interface", "ip", "set", "dns",
             # Without "validate=no", Windows refuses a server it cannot reach yet.
             f"name={self.device}", "static", self.dns, "validate=no"],
            check=True, capture_output=True,
        )

    # Together these cover all of IPv6 and are more specific than a default route.
    IPV6_ROUTES = ("::/1", "8000::/1")

    def add_routes(self):
        self._add_ipv6_routes()
        subprocess.run(
            ["route", "add", "0.0.0.0", "mask", "128.0.0.0",
             "10.0.0.1", "metric", "1"],
            check=True, capture_output=True,
        )
        subprocess.run(
            ["route", "add", "128.0.0.0", "mask", "128.0.0.0",
             "10.0.0.1", "metric", "1"],
            check=True, capture_output=True,
        )

    def _add_ipv6_routes(self):
        """Send IPv6 into the tunnel too, so it cannot leave over another connection.

        The routes belong to the VPN adapter: Windows drops them when it goes away,
        and store=active keeps them from surviving a reboot.
        """
        for route in self.IPV6_ROUTES:
            result = subprocess.run(
                ["netsh", "interface", "ipv6", "add", "route", route,
                 f"interface={self.device}", "metric=1", "store=active"],
                capture_output=True,
            )
            if result.returncode != 0:
                # Expected when IPv6 is switched off on this computer.
                self.log("Warning: IPv6 was not routed into the VPN. If this computer "
                         "uses IPv6, that traffic may bypass the VPN.")
                return

    def clean_routes(self):
        for route in self.IPV6_ROUTES:
            subprocess.run(
                ["netsh", "interface", "ipv6", "delete", "route", route,
                 f"interface={self.device}", "store=active"],
                capture_output=True,
            )
        subprocess.run(
            ["route", "delete", "0.0.0.0", "mask", "128.0.0.0"],
            capture_output=True,
        )
        subprocess.run(
            ["route", "delete", "128.0.0.0", "mask", "128.0.0.0"],
            capture_output=True,
        )

    def teardown(self):
        subprocess.run(
            ["netsh", "interface", "set", "interface", self.device, "disable"],
            capture_output=True,
        )


class LinuxNet(NetBackend):
    name = "Linux"
    device = "hbvpn0"
    tun2socks_name = "tun2socks"

    def __init__(self, log, bin_dir, dns=linux_helper.DNS):
        super().__init__(log, bin_dir, dns)
        # The device is persistent and survives tun2socks restarts, so the
        # password prompt is only needed once per connection.
        self._prepared = False

    def dependencies(self, arch):
        return [
            Dependency(
                name="tun2socks",
                url=f"{TUN2SOCKS_BASE}/tun2socks-linux-{arch}.zip",
                member=f"tun2socks-linux-{arch}",
                executable=True,
                sha256=TUN2SOCKS_SHA256.get(f"linux-{arch}", ""),
            ),
        ]

    def helper_path(self):
        if getattr(sys, "frozen", False):
            local = os.path.join(
                os.path.dirname(os.path.abspath(sys.executable)),
                "hotspot-bypass-net",
            )
            if os.path.exists(local):
                return local
        if os.path.exists(INSTALLED_HELPER):
            return INSTALLED_HELPER
        return os.path.join(os.path.dirname(os.path.abspath(__file__)),
                            "linux_helper.py")

    def _stage_for_elevation(self, helper):
        """Copy the helper where root can read it.

        An AppImage is a FUSE mount that only its owner may access, and that
        includes root, so ``pkexec`` cannot execute the bundled copy.  Staging
        it in a private temporary directory keeps the AppImage self-contained
        while giving root a normal file to run.
        """
        real = os.path.realpath(helper)
        if not (os.environ.get("APPIMAGE") or "/.mount_" in real):
            return helper, None
        directory = tempfile.mkdtemp(prefix="hotspot-bypass-")
        target = os.path.join(directory, "hotspot-bypass-net")
        shutil.copyfile(helper, target)
        os.chmod(target, 0o755)
        return target, directory

    def _run_helper(self, *args, timeout=120):
        helper = self.helper_path()
        if not os.path.exists(helper):
            raise RuntimeError(f"The network helper is missing ({helper}).")

        euid = os.geteuid() if hasattr(os, "geteuid") else 0
        staged_dir = None
        if euid == 0:
            command = ([helper] if os.access(helper, os.X_OK)
                       else [sys.executable, helper])
        else:
            pkexec = shutil.which("pkexec")
            if not pkexec:
                raise RuntimeError(
                    "pkexec is required to configure the VPN. Install "
                    "policykit-1 (or the pkexec package) and retry."
                )
            helper, staged_dir = self._stage_for_elevation(helper)
            command = ([pkexec, helper] if os.access(helper, os.X_OK)
                       else [pkexec, sys.executable, helper])

        self.log("Requesting administrator rights for the network configuration...")
        try:
            result = subprocess.run(
                command + list(args), capture_output=True, text=True, timeout=timeout
            )
        finally:
            if staged_dir:
                shutil.rmtree(staged_dir, ignore_errors=True)
        output = "\n".join(
            part.strip() for part in (result.stdout, result.stderr) if part.strip()
        )
        if result.returncode != 0:
            if result.returncode == 126:
                raise RuntimeError(
                    "Administrator authorization was dismissed; the VPN was not started."
                )
            if result.returncode == 127:
                raise RuntimeError(
                    "Administrator authorization failed (no authentication agent?)."
                )
            raise RuntimeError(
                output or f"Network helper exited with code {result.returncode}."
            )
        for line in result.stdout.splitlines():
            if line.strip():
                self.log(line.strip())

    def prepare(self):
        if self._prepared:
            return
        self._run_helper("up", str(os.getuid()), self.dns)
        self._prepared = True

    def wait_for_adapter(self, process):
        # The device exists before tun2socks starts, so checking that it is
        # still there and the process is alive is enough.
        for _ in range(15):
            if process.poll() is not None:
                return False
            result = subprocess.run(
                ["ip", "link", "show", "dev", self.device],
                capture_output=True, text=True,
            )
            if result.returncode == 0:
                return True
            time.sleep(1)
        return False

    def _ipv6_blocked(self):
        try:
            result = subprocess.run(
                ["ip", "-6", "route", "show", "type", "unreachable"],
                capture_output=True, text=True,
            )
        except OSError:
            return False
        blocked = {line.split()[1] for line in (result.stdout or "").splitlines()
                   if line.startswith("unreachable ") and " metric 1 " in line + " "}
        return bool(blocked & {"::/1", "8000::/1"})

    def teardown(self):
        self._prepared = False
        # Avoid an unnecessary password prompt when nothing was set up. The IPv6 block is
        # separate from the device and can outlive it.
        if (not os.path.exists(f"/sys/class/net/{self.device}")
                and not self._ipv6_blocked()):
            return
        try:
            self._run_helper("down", timeout=60)
        except Exception as error:
            # Keep the UI responsive, but make the leftover configuration
            # visible: traffic stays blackholed until it is removed.
            self.log(f"Could not remove the VPN interface: {error}")


def create_backend(log, bin_dir, dns=linux_helper.DNS):
    if sys.platform == "win32":
        return WindowsNet(log, bin_dir, dns)
    if sys.platform.startswith("linux"):
        return LinuxNet(log, bin_dir, dns)
    raise RuntimeError(
        f"The desktop client does not support {sys.platform} yet; "
        "supported platforms are Windows and Linux."
    )
