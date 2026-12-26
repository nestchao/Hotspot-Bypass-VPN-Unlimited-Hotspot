# Code signing policy

**Status: planned.** No Windows file is signed yet. When SignPath Foundation accepts the project, this applies to every new release:

> Free code signing provided by [SignPath.io](https://about.signpath.io), certificate by [SignPath Foundation](https://signpath.org).

Windows will then show **SignPath Foundation** as the publisher. Until then, compare the SHA-256 hash of your download with the one on the [release page](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest).

## What gets signed

- `Hotspot Bypass VPN.exe`, for x64 and ARM64
- `HotspotBypassVPNSetup.exe`, the installer

Only files that [GitHub Actions builds](.github/workflows/release-desktop.yml) from a version tag in this repository are signed. `wintun.dll`, the network driver, comes unchanged from [wintun.net](https://www.wintun.net). It has its own licence and is already signed by WireGuard LLC.

## Who does what

| Role | Who |
|---|---|
| Committer and reviewer | [nestchao](https://github.com/nestchao) |
| Approver of each signature | [nestchao](https://github.com/nestchao) |

Changes from anyone else are reviewed before they are merged. Every signature is approved by hand.

## Privacy

The apps have no accounts, ads or analytics, and nothing about you is sent to the developer. This is what they send:

- **Your own traffic**, while sharing or the VPN is on. It goes through your host phone to the addresses that you use.
- **DNS questions**, to the DNS server in the settings (at first Google's, `8.8.8.8`). The laptop app also sends it a small empty question to measure the delay.
- **A look for updates**, about once a day, to GitHub. It has no information about you or your device, but GitHub sees your IP address, as with any visit ([GitHub's privacy statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement)).
- **Names looked up in advance**: the Android app asks for the addresses of a few well-known sites, such as google.com and youtube.com, so that they open faster. It doesn't open them.

The Wi-Fi name, password and settings stay on your device.

The website counts visits with [GoatCounter](https://www.goatcounter.com/help/privacy), without cookies.

## What the Windows app changes

It asks for administrator rights, because a VPN needs them. While connected it adds a network adapter with its own routes and DNS server, and removes them when you disconnect. **Share** turns on Windows' own internet sharing when you click it. **Start with Windows** adds a scheduled task when you switch it on. To remove the app, use **Settings → Apps** in Windows; for the portable version, switch off **Start with Windows** and delete the folder.

## Report a problem

If a signed file does something it shouldn't, [open an issue](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/issues) or write to support@signpath.io.
