#!/usr/bin/env bash
# Builds the Linux app on the system it is for: build/linux/ with the program, the root helper,
# an AppImage and a .deb. Needs go, gcc, pkg-config, libgtk-3-dev and libwebkit2gtk-4.1-dev.
#   VERSION=6.2.0 packaging/build-linux.sh [--programs]      only the two programs
set -euo pipefail
cd "$(dirname "$0")/.."
version=${VERSION:-6.2.0}; version=${version#v}
files=packaging/linux
out=build/linux
program=Hotspot_Bypass_VPN_Linux
mkdir -p $out
go build -trimpath -tags desktop,production,webkit2_41 -ldflags "-s -w" -o $out/$program .
CGO_ENABLED=0 go build -trimpath -ldflags "-s -w" -o $out/hotspot-bypass-net ./helper
[ "${1:-}" != --programs ] || exit 0

text() { # a text file, without the line ends of a checkout on Windows
  mkdir -p "$(dirname "$2")"
  sed 's/\r$//' "$1" > "$2"
  chmod 644 "$2"
}
place() { # the same files in both packages
  install -Dm755 $out/$program "$1/usr/lib/hotspot-bypass/$program"
  install -Dm755 $out/hotspot-bypass-net "$1/usr/lib/hotspot-bypass/hotspot-bypass-net"
  text $files/hotspot-bypass.desktop "$1/usr/share/applications/hotspot-bypass.desktop"
  install -Dm644 $files/hotspot-bypass.png "$1/usr/share/icons/hicolor/256x256/apps/hotspot-bypass.png"
}
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT

deb=$(dpkg --print-architecture)
place "$work/deb"
text $files/com.hotspotbypass.vpn.policy "$work/deb/usr/share/polkit-1/actions/com.hotspotbypass.vpn.policy"
mkdir -p "$work/deb/usr/bin" "$work/deb/DEBIAN"
ln -s /usr/lib/hotspot-bypass/$program "$work/deb/usr/bin/hotspot-bypass"
cat > "$work/deb/DEBIAN/control" <<CONTROL
Package: hotspot-bypass-vpn
Version: $version
Section: net
Priority: optional
Architecture: $deb
Maintainer: Hotspot Bypass VPN <nestchao@users.noreply.github.com>
Installed-Size: $(du -sk "$work/deb" | cut -f1)
Depends: libgtk-3-0t64 | libgtk-3-0, libwebkit2gtk-4.1-0, iproute2, pkexec | policykit-1
Recommends: network-manager, systemd-resolved
Description: Route this PC's traffic through an Android phone
 Hotspot Bypass VPN creates a network device on this computer and sends all
 traffic through the phone's proxy over Wi-Fi Direct.
CONTROL
dpkg-deb --build --root-owner-group "$work/deb" "$out/${program}_$deb.deb"

[ -z "${SKIP_APPIMAGE:-}" ] || exit 0
arch=$(uname -m)
place "$work/app"
text $files/hotspot-bypass.desktop "$work/app/hotspot-bypass.desktop"
cp $files/hotspot-bypass.png "$work/app/"
printf '#!/bin/sh\nexec "$(dirname "$(readlink -f "$0")")/usr/lib/hotspot-bypass/%s" "$@"\n' $program > "$work/app/AppRun"
chmod 755 "$work/app/AppRun"
tool=build/appimagetool-$arch.AppImage
[ -x $tool ] || { curl -fsSL "https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-$arch.AppImage" -o $tool; chmod +x $tool; }
ARCH=$arch $tool --appimage-extract-and-run "$work/app" "$out/$program-$arch.AppImage"
