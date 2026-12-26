#!/bin/sh
# Builds the VPN engine from its source code into app/libs/engine.aar. F-Droid's version of the app
# (-Pfdroid) uses it, because F-Droid takes no ready-made programs.
# Needs Go, a JDK, ANDROID_HOME and ANDROID_NDK_HOME.
set -eu
cd "$(dirname "$0")"
tools="$PWD/build/bin"
mkdir -p "$tools"
GOBIN="$tools" go install golang.org/x/mobile/cmd/gomobile golang.org/x/mobile/cmd/gobind
# Newer phones load memory in pages of 16 KB.
PATH="$tools:$PATH" gomobile bind -target=android -androidapi 24 -trimpath \
    -ldflags='-s -w -buildid= -extldflags=-Wl,-z,max-page-size=16384' \
    -o ../app/libs/engine.aar github.com/xjasonlyu/tun2socks/v2/engine
