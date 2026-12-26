#!/usr/bin/env bash
# Builds what Windows users download: build/windows/ with two portable packages and the installer.
#   VERSION=6.2.0 packaging/build-windows.sh       needs go, and Inno Setup 6 for the installer
# "programs" or "packages" after it does only that half, so that the programs can be signed in between.
set -euo pipefail
cd "$(dirname "$0")/.."
export VERSION=${VERSION:-6.2.0}; VERSION=${VERSION#v}
part=${1:-all}
case $part in all | programs | packages) ;; *) echo "programs, packages or nothing, not $part" >&2; exit 1 ;; esac
[ $part = packages ] || ./build.sh amd64 arm64
[ $part != programs ] || exit 0
out=build/windows
rm -rf $out; mkdir -p $out
for kind in amd64: arm64:_ARM64; do
  arch=${kind%%:*}; name=Hotspot_Bypass_VPN_Windows${kind#*:}
  # The folder inside has the same name in both, as in earlier releases.
  folder=$out/$arch/Hotspot_Bypass_VPN_Windows
  mkdir -p $folder
  cp "build/$arch/Hotspot Bypass VPN.exe" build/$arch/wintun.dll $folder/
  powershell -NoProfile -Command "Compress-Archive -Path '$folder' -DestinationPath '$out/$name.zip'"
  rm -r "${out:?}/$arch"
done
for iscc in "$(command -v iscc || true)" "$PROGRAMFILES (x86)/Inno Setup 6/ISCC.exe" "$PROGRAMFILES/Inno Setup 6/ISCC.exe" "$LOCALAPPDATA/Programs/Inno Setup 6/ISCC.exe"; do
  [ -x "$iscc" ] && break
done
[ -x "$iscc" ] || { echo "Inno Setup 6 is needed for the installer: https://jrsoftware.org/isdl.php" >&2; exit 1; }
MSYS_NO_PATHCONV=1 "$iscc" /Q "/DVersion=$VERSION" packaging/windows.iss
ls -l $out
