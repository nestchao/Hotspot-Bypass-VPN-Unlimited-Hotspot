#!/usr/bin/env bash
# Puts WebKitGTK and everything it needs into the AppImage, so that it starts without installing anything.
#   bundle.sh <usr folder of the AppImage> <program>
set -euo pipefail
usr=$1
own=$usr/lib/hotspot-bypass
triplet=$(gcc -dumpmachine)
system=/usr/lib/$triplet

# These belong to the computer: its C library, graphics driver, display and fonts.
# From https://github.com/AppImage/AppImages/blob/master/excludelist
leave=' ld-linux-x86-64.so.2 ld-linux-aarch64.so.1 libc.so.6 libdl.so.2 libm.so.6 libmvec.so.1 libpthread.so.0 libresolv.so.2 librt.so.1 libutil.so.1
 libstdc++.so.6 libgcc_s.so.1 libGL.so.1 libEGL.so.1 libGLdispatch.so.0 libGLX.so.0 libOpenGL.so.0 libdrm.so.2 libglapi.so.0 libgbm.so.1
 libxcb.so.1 libX11.so.6 libX11-xcb.so.1 libxcb-dri2.so.0 libxcb-dri3.so.0 libwayland-client.so.0 libasound.so.2 libfontconfig.so.1 libfreetype.so.6
 libharfbuzz.so.0 libfribidi.so.0 libcom_err.so.2 libexpat.so.1 libICE.so.6 libSM.so.6 libuuid.so.1 libz.so.1 libgmp.so.10 '
leave=${leave//$'\n'/}

# WebKit's own programs, and the GStreamer parts that play the video guide (WebM).
mkdir -p "$own/lib" "$usr/lib/$triplet/gstreamer-1.0" "$usr/share/doc"
cp -r "$system/webkit2gtk-4.1" "$usr/lib/$triplet/"
rm -f "$usr/lib/$triplet/webkit2gtk-4.1/MiniBrowser"
for part in app audioconvert audiofx audioresample autodetect coreelements matroska playback typefindfunctions videoconvert videoconvertscale videoscale volume vpx; do
  file=$system/gstreamer-1.0/libgst$part.so
  if [ -f "$file" ]; then cp "$file" "$usr/lib/$triplet/gstreamer-1.0/"; fi # their names differ between versions
done

# GTK opens libGLESv2 only while running, and not every computer has it. AppRun uses these only then.
# They have to be of one version, so the whole set comes along. The driver is always the computer's.
mkdir "$own/gl"
cp -L "$system"/{libGLESv2.so.2,libGLdispatch.so.0,libEGL.so.1,libGL.so.1,libGLX.so.0,libOpenGL.so.0} "$own/gl/"
mkdir -p "$usr/share/doc/libglvnd0"; cp -L /usr/share/doc/libglvnd0/copyright "$usr/share/doc/libglvnd0/"

find "$own/$2" "$usr/lib/$triplet" -type f -exec ldd {} + | awk '$2 == "=>" { print $1, $3 }' | sort -u | while read -r name file; do
  case $leave in *" $name "*) continue ;; esac
  [ -f "$file" ] || { echo "missing: $name" >&2; exit 1; }
  cp -L "$file" "$own/lib/$name"
  # Each library's licence.
  package=$(dpkg -S "$(readlink -f "$file")" 2>/dev/null || dpkg -S "$file" 2>/dev/null || dpkg -S "${file#/usr}" 2>/dev/null || true)
  package=${package%%:*}
  if [ -n "$package" ] && [ -f "/usr/share/doc/$package/copyright" ]; then
    mkdir -p "$usr/share/doc/$package"; cp -L "/usr/share/doc/$package/copyright" "$usr/share/doc/$package/"
  fi
done
chmod -R u+w "$usr"
strip --strip-unneeded "$own/lib"/* "$usr/lib/$triplet/gstreamer-1.0"/*

# The libraries have the folders of their parts built in. Same length, but from the current folder (see AppRun).
LC_ALL=C sed -i "s|/usr/lib/$triplet|././/lib/$triplet|g" "$own/lib"/*
grep -q "././/lib/$triplet/webkit2gtk-4.1" "$own/lib/libwebkit2gtk-4.1.so.0"

# WebKit starts these programs itself. They have to find the libraries too.
for name in WebKitNetworkProcess WebKitWebProcess; do
  program=$usr/lib/$triplet/webkit2gtk-4.1/$name
  mv "$program" "$program.bin"
  # The list of video parts gets a file of its own: the usual one belongs to the computer's GStreamer.
  cat > "$program" <<PROGRAM
#!/bin/sh
export LD_LIBRARY_PATH="\$PWD/lib/hotspot-bypass/lib\${LD_LIBRARY_PATH:+:\$LD_LIBRARY_PATH}"
export GST_PLUGIN_SYSTEM_PATH_1_0="\$PWD/lib/$triplet/gstreamer-1.0"
export GST_REGISTRY_1_0="\${XDG_CACHE_HOME:-\$HOME/.cache}/hotspot-bypass-gstreamer.bin"
exec "\$0.bin" "\$@"
PROGRAM
  chmod 755 "$program"
done
du -sh "$usr" >&2
