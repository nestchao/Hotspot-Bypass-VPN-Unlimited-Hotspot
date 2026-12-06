#!/usr/bin/env bash
# Build the Linux desktop client as an AppImage and a .deb.
#
# Run from a checkout on the target architecture (x86_64 or aarch64), for
# example from the release workflow:
#
#   cd laptop_proxy
#   VERSION=6.1.0 bash packaging/linux/build_linux.sh
#
# Output:
#   dist/Hotspot_Bypass_VPN_Linux-<arch>.AppImage
#   dist/Hotspot_Bypass_VPN_Linux_<deb-arch>.deb
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
APP_NAME="Hotspot_Bypass_VPN_Linux"
VERSION="${VERSION:-0.0.0}"
VERSION="${VERSION#v}"
PYTHON="${PYTHON:-python3}"

if ! [[ "$VERSION" =~ ^[0-9][A-Za-z0-9.+~-]*$ ]]; then
    echo "warning: invalid VERSION '$VERSION'; using 0.0.0" >&2
    VERSION="0.0.0"
fi

cd "$ROOT"

echo "==> Building the application with PyInstaller"
HBV_APP_NAME="$APP_NAME" "$PYTHON" -m PyInstaller --clean --noconfirm LaptopProxy.spec

BUNDLE="$ROOT/dist/$APP_NAME"
if [[ ! -x "$BUNDLE/$APP_NAME" ]]; then
    echo "error: PyInstaller did not produce $BUNDLE/$APP_NAME" >&2
    exit 1
fi

# The root helper is a script with a python3 shebang. Install it next to the
# executable so pkexec can run the exact bundled copy from an AppImage.
install -m 0755 "$ROOT/linux_helper.py" "$BUNDLE/hotspot-bypass-net"
install -m 0644 "$HERE/hotspot-bypass.desktop" "$BUNDLE/hotspot-bypass.desktop"
install -m 0644 "$HERE/hotspot-bypass.png" "$BUNDLE/hotspot-bypass.png"

# ---------------------------------------------------------------- AppImage
echo "==> Building the AppImage"
APPDIR="$ROOT/build/appdir"
rm -rf "$APPDIR"
mkdir -p "$APPDIR/usr/lib/hotspot-bypass" \
         "$APPDIR/usr/share/applications" \
         "$APPDIR/usr/share/icons/hicolor/256x256/apps"
cp -a "$BUNDLE/." "$APPDIR/usr/lib/hotspot-bypass/"
install -m 0644 "$HERE/hotspot-bypass.desktop" "$APPDIR/hotspot-bypass.desktop"
install -m 0644 "$HERE/hotspot-bypass.desktop" \
    "$APPDIR/usr/share/applications/hotspot-bypass.desktop"
install -m 0644 "$HERE/hotspot-bypass.png" "$APPDIR/hotspot-bypass.png"
install -m 0644 "$HERE/hotspot-bypass.png" \
    "$APPDIR/usr/share/icons/hicolor/256x256/apps/hotspot-bypass.png"

cat > "$APPDIR/AppRun" <<'APP_RUN'
#!/bin/sh
HERE="$(dirname "$(readlink -f "$0")")"
exec "$HERE/usr/lib/hotspot-bypass/Hotspot_Bypass_VPN_Linux" "$@"
APP_RUN
chmod 0755 "$APPDIR/AppRun"

HOST_ARCH="$(uname -m)"
case "$HOST_ARCH" in
    x86_64)  ASSET_ARCH="x86_64" ;;
    aarch64) ASSET_ARCH="aarch64" ;;
    *)
        echo "error: unsupported architecture $HOST_ARCH" >&2
        exit 1
        ;;
esac

TOOL="$ROOT/build/appimagetool-$HOST_ARCH.AppImage"
if [[ ! -x "$TOOL" ]]; then
    curl -fsSL \
        "https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-$HOST_ARCH.AppImage" \
        -o "$TOOL"
    chmod +x "$TOOL"
fi

APPIMAGE="$ROOT/dist/Hotspot_Bypass_VPN_Linux-$ASSET_ARCH.AppImage"
rm -f "$APPIMAGE"
ARCH="$HOST_ARCH" "$TOOL" --appimage-extract-and-run "$APPDIR" "$APPIMAGE"

# -------------------------------------------------------------------- .deb
echo "==> Building the .deb"
DEB_ARCH="$(dpkg --print-architecture)"
PKGROOT="$ROOT/build/deb"
rm -rf "$PKGROOT"
mkdir -p "$PKGROOT/DEBIAN" \
         "$PKGROOT/usr/lib/hotspot-bypass" \
         "$PKGROOT/usr/bin" \
         "$PKGROOT/usr/share/applications" \
         "$PKGROOT/usr/share/icons/hicolor/256x256/apps" \
         "$PKGROOT/usr/share/polkit-1/actions"

cp -a "$BUNDLE/." "$PKGROOT/usr/lib/hotspot-bypass/"
install -m 0755 "$ROOT/linux_helper.py" \
    "$PKGROOT/usr/lib/hotspot-bypass/hotspot-bypass-net"
install -m 0644 "$HERE/hotspot-bypass.desktop" \
    "$PKGROOT/usr/share/applications/hotspot-bypass.desktop"
install -m 0644 "$HERE/hotspot-bypass.png" \
    "$PKGROOT/usr/share/icons/hicolor/256x256/apps/hotspot-bypass.png"
install -m 0644 "$HERE/com.hotspotbypass.vpn.policy" \
    "$PKGROOT/usr/share/polkit-1/actions/com.hotspotbypass.vpn.policy"
ln -s "/usr/lib/hotspot-bypass/$APP_NAME" "$PKGROOT/usr/bin/hotspot-bypass"

INSTALLED_KB="$(du -sk "$PKGROOT" | cut -f1)"
cat > "$PKGROOT/DEBIAN/control" <<CONTROL
Package: hotspot-bypass-vpn
Version: $VERSION
Section: net
Priority: optional
Architecture: $DEB_ARCH
Maintainer: Hotspot Bypass VPN <nestchao@users.noreply.github.com>
Installed-Size: $INSTALLED_KB
Depends: libc6 (>= 2.35), iproute2, python3, pkexec | policykit-1
Recommends: systemd-resolved
Description: Route this PC's traffic through an Android phone's SOCKS5 proxy
 Hotspot Bypass VPN creates a TUN device on this computer and sends all
 traffic through the phone's SOCKS5 proxy over Wi-Fi Direct.
CONTROL

DEB="$ROOT/dist/Hotspot_Bypass_VPN_Linux_$DEB_ARCH.deb"
rm -f "$DEB"
dpkg-deb --build --root-owner-group "$PKGROOT" "$DEB"

echo
echo "Built:"
ls -lh "$APPIMAGE" "$DEB"
