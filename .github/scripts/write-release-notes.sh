#!/usr/bin/env bash
# Writes the GitHub release notes for a tag to stdout.
#   write-release-notes.sh <tag> <SHA256SUMS.txt> <same-key|new-key>
# new-key means the APK's key differs from the latest release's; the generic
# uninstall section is added unless the notes file has its own.
# The hand-written part comes from .github/release-notes/<tag>.md, so each
# release gets its own notes instead of repeating the previous release's.
set -euo pipefail
tag="$1"
sums="$2"
signing="$3"
notes_file="$(dirname "$0")/../release-notes/${tag}.md"

if [ ! -f "$notes_file" ]; then
  echo "Missing release notes: add .github/release-notes/${tag}.md before tagging ${tag}." >&2
  exit 1
fi

sha_of() {
  local value
  value="$(awk -v name="$1" '$2 == name { print $1 }' "$sums")"
  if [ -z "$value" ]; then
    echo "No checksum for $1 in $sums" >&2
    exit 1
  fi
  echo "$value"
}

cat "$notes_file"

# A release whose notes explain the Android update themselves (for example,
# one that goes back to an older key) keeps its own wording.
if [ "$signing" = "new-key" ] && ! grep -q '^## Updating the Android app' "$notes_file"; then
  cat <<'NOTES'

## Updating the Android app

This APK is signed with a different key from earlier releases, so Android cannot install it over the old app. Uninstall Hotspot Bypass VPN from the phone first, then install this APK. Your settings in the app start fresh.
NOTES
fi

cat <<NOTES

## Downloads

| File | Platform | SHA256 |
| :--- | :--- | :--- |
| \`Hotspot-Bypass-VPN.apk\` | Android 7.0+ (host) | \`$(sha_of Hotspot-Bypass-VPN.apk)\` |
| \`Hotspot-Bypass-VPN-arm64.apk\` | Android 7.0+, smaller, for 64-bit ARM phones | \`$(sha_of Hotspot-Bypass-VPN-arm64.apk)\` |
| \`HotspotBypassVPNSetup.exe\` | Windows 10/11, x64 and ARM64 (installer) | \`$(sha_of HotspotBypassVPNSetup.exe)\` |
| \`Hotspot_Bypass_VPN_Windows.zip\` | Windows 10/11 x64 (portable) | \`$(sha_of Hotspot_Bypass_VPN_Windows.zip)\` |
| \`Hotspot_Bypass_VPN_Windows_ARM64.zip\` | Windows 11 on ARM64 (portable) | \`$(sha_of Hotspot_Bypass_VPN_Windows_ARM64.zip)\` |
| \`Hotspot_Bypass_VPN_Linux-x86_64.AppImage\` | Linux x86_64 (portable) | \`$(sha_of Hotspot_Bypass_VPN_Linux-x86_64.AppImage)\` |
| \`Hotspot_Bypass_VPN_Linux-aarch64.AppImage\` | Linux ARM64 (portable) | \`$(sha_of Hotspot_Bypass_VPN_Linux-aarch64.AppImage)\` |
| \`Hotspot_Bypass_VPN_Linux_amd64.deb\` | Debian/Ubuntu x86_64 | \`$(sha_of Hotspot_Bypass_VPN_Linux_amd64.deb)\` |
| \`Hotspot_Bypass_VPN_Linux_arm64.deb\` | Debian/Ubuntu ARM64 | \`$(sha_of Hotspot_Bypass_VPN_Linux_arm64.deb)\` |

The portable ZIP must be **fully extracted** before running. The Windows files are unsigned, so SmartScreen or Windows Defender may warn on first run; see the antivirus note in the v6.0.2 release notes (#11). The AppImage needs \`libwebkit2gtk-4.1-0\`, which the .deb installs by itself. Linux packages are unsigned too: make the AppImage executable before running (\`chmod +x\`). On Ubuntu 24.04 and newer, install \`libfuse2\` if the AppImage refuses to start, or run it with \`--appimage-extract-and-run\`.

**License:** MIT
NOTES
