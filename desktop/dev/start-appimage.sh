#!/bin/sh
# Starts the AppImage in a container that has a screen but no WebKitGTK, and checks that the window shows something:
#   docker run --rm -v "$PWD:/desktop:ro" ubuntu:24.04 sh /desktop/dev/start-appimage.sh
set -e
# What every Linux desktop has: a display, fonts and a graphics driver.
if command -v apt-get >/dev/null; then
  { apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends xvfb procps dbus fontconfig fonts-dejavu-core \
    libgl1 libegl1 libgl1-mesa-dri libgbm1 libx11-xcb1 libharfbuzz0b libfribidi0 libwayland-client0 libasound2-data; } >/tmp/install.log 2>&1 || { tail /tmp/install.log; exit 1; }
else
  dnf install -y -q xorg-x11-server-Xvfb procps-ng dbus-daemon fontconfig dejavu-sans-fonts mesa-libGL mesa-libEGL mesa-dri-drivers mesa-libgbm \
    libX11-xcb harfbuzz fribidi libwayland-client >/tmp/install.log 2>&1 || { tail /tmp/install.log; exit 1; }
fi
if ldconfig -p | grep webkit2gtk; then echo "this system has WebKitGTK, so it proves nothing"; exit 1; fi
mkdir /tmp/screen
Xvfb :7 -screen 0 1100x800x24 -fbdir /tmp/screen >/dev/null 2>&1 &
sleep 2
start() {
  DISPLAY=:7 /desktop/build/linux/Hotspot_Bypass_VPN_Linux-"$(uname -m)".AppImage --appimage-extract-and-run >/tmp/app.log 2>&1 &
  app=$!
  for second in $(seq 20); do
    sleep 1
    size=$(gzip -c /tmp/screen/Xvfb_screen0 | wc -c) # an empty window packs to a few kB
    if [ "$size" -gt 20000 ] && pgrep -f WebKitWebProcess.bin >/dev/null; then
      echo "$1: the window is there after $second s"
      pkill -f Hotspot_Bypass_VPN_Linux; sleep 2
      return
    fi
    kill -0 $app 2>/dev/null || break
  done
  echo "$1: the window did not appear (picture: $size bytes)"; head -40 /tmp/app.log; exit 1
}
if ldconfig -p | grep -q 'libGLESv2\.so\.2 '; then echo "this system has libGLESv2 already"; else start "without libGLESv2"; fi
if command -v apt-get >/dev/null; then apt-get install -y --no-install-recommends libgles2 >/dev/null 2>&1; else dnf install -y -q libglvnd-gles >/dev/null 2>&1; fi
start "with libGLESv2"
