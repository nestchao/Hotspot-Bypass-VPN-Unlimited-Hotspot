# Builds the Windows app: build/<arch>/ with the program and wintun.dll      ./build.sh [amd64|arm64 ...]
set -e
cd "$(dirname "$0")"
version=${VERSION:-6.2.0}
wintun=build/wintun-0.14.1.zip # the driver behind the VPN's network adapter, signed by its makers
mkdir -p build
[ -f $wintun ] || curl -fsSL -o $wintun https://www.wintun.net/builds/wintun-0.14.1.zip
echo "07c256185d6ee3652e09fa55c0b673e2624b565e02c4b9091c79ca7d2f24ef51 *$wintun" | sha256sum -c --quiet
go run ./resources "$version"
for arch in "${@:-amd64}"; do
  GOOS=windows GOARCH=$arch go build -trimpath -tags desktop,production -ldflags "-s -w -H windowsgui -X main.version=${version#v}" -o "build/$arch/Hotspot Bypass VPN.exe" .
  if command -v unzip >/dev/null; then
    unzip -quoj $wintun "wintun/bin/$arch/wintun.dll" -d "build/$arch"
  else # Windows' own tar knows zip files
    "$SYSTEMROOT/System32/tar.exe" -xf $wintun -C "build/$arch" --strip-components 3 "wintun/bin/$arch/wintun.dll"
  fi
done
ls -l build/*/*.exe build/*/*.dll
