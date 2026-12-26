#!/usr/bin/env bash
# Builds the Linux app on the system it is for: build/linux/ with the program, the root helper,
# an AppImage and a .deb. Needs go, gcc, pkg-config, libgtk-3-dev, libwebkit2gtk-4.1-dev
# libgles2, libopengl0, and gstreamer1.0-plugins-base and -good.
#   VERSION=6.2.0 packaging/build-linux.sh [--programs]      only the two programs
set -euo pipefail
cd "$(dirname "$0")/.."
version=${VERSION:-6.2.0}; version=${version#v}
files=packaging/linux
out=build/linux
program=Hotspot_Bypass_VPN_Linux
mkdir -p $out
# In the AppImage the libraries lie next to the program. DT_RPATH also covers what they need themselves.
CGO_LDFLAGS='-Wl,--disable-new-dtags,-rpath,$ORIGIN/lib' go build -trimpath -tags desktop,production,webkit2_41 -ldflags "-s -w -X main.version=$version" -o $out/$program .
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
packaging/linux/bundle.sh "$work/app/usr" $program
text $files/AppRun "$work/app/AppRun"
chmod 755 "$work/app/AppRun"
# The tool, and the part that starts the AppImage on the user's computer. Fixed versions, so
# that nobody can slip something into a release.
case $arch in
  x86_64) tool_sum=ed4ce84f0d9caff66f50bcca6ff6f35aae54ce8135408b3fa33abfc3cb384eb0 start_sum=2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d ;;
  aarch64) tool_sum=f0837e7448a0c1e4e650a93bb3e85802546e60654ef287576f46c71c126a9158 start_sum=00cbdfcf917cc6c0ff6d3347d59e0ca1f7f45a6df1a428a0d6d8a78664d87444 ;;
  *) echo "no AppImage for $arch" >&2; exit 1 ;;
esac
get() { # address, file, SHA-256
  [ -f "$2" ] || curl -fsSL "https://github.com/AppImage/$1" -o "$2"
  echo "$3 *$2" | sha256sum -c --quiet
}
tool=build/appimagetool-1.9.1-$arch.AppImage
start=build/appimage-runtime-20251108-$arch
get "appimagetool/releases/download/1.9.1/appimagetool-$arch.AppImage" $tool $tool_sum
get "type2-runtime/releases/download/20251108/runtime-$arch" $start $start_sum
chmod +x $tool
ARCH=$arch $tool --appimage-extract-and-run --runtime-file $start "$work/app" "$out/$program-$arch.AppImage"
