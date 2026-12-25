<div align="center">

<img src="website/public/images/app_logo.png" alt="Hotspot Bypass VPN logo" width="112">

# Hotspot Bypass VPN

### 🔥 Turn your phone into an unlimited hotspot. No caps. No throttling. No root.

**Your plan has unlimited data. Now your hotspot does too.**

Share your phone's mobile data with phones, laptops, PS5, Xbox, Switch and smart TVs over Wi-Fi Direct.<br>
Your carrier sees normal phone traffic, not tethering. 100% free and open source.

[![Latest release](https://img.shields.io/github/v/release/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot?style=flat-square&color=3ad8b2&label=release)](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/total?style=flat-square&color=8d72ff)](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases)
[![Stars](https://img.shields.io/github/stars/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot?style=flat-square&color=f2b84b)](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/stargazers)
[![License: MIT](https://img.shields.io/badge/license-MIT-2a1a40?style=flat-square)](LICENSE)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
![Windows 10/11](https://img.shields.io/badge/Windows-10%20%7C%2011-0078D4?style=flat-square&logo=windows&logoColor=white)
![Linux](https://img.shields.io/badge/Linux-x86__64%20%7C%20ARM64-FCC624?style=flat-square&logo=linux&logoColor=black)

### [🌐 Website](https://nestchao.github.io/Hotspot-Bypass-VPN-Unlimited-Hotspot/) · [⬇️ Download](https://nestchao.github.io/Hotspot-Bypass-VPN-Unlimited-Hotspot/download/) · [📖 Setup guide](https://nestchao.github.io/Hotspot-Bypass-VPN-Unlimited-Hotspot/guide/) · [❓ FAQ](https://nestchao.github.io/Hotspot-Bypass-VPN-Unlimited-Hotspot/faq/) · [🇨🇳 中文](https://nestchao.github.io/Hotspot-Bypass-VPN-Unlimited-Hotspot/zh/)

<br>

<img src="website/public/images/screenshot-host.jpg" alt="Share (Host) mode with the Wi-Fi details and the live delay" width="240">
&nbsp;&nbsp;&nbsp;
<img src="website/public/images/screenshot-client.jpg" alt="Connect (Client) mode with the live delay, speed and time" width="240">

<sub>Share mode on the phone with data (left) · Connect mode on another phone (right)</sub>

</div>

---

## Why Hotspot Bypass VPN?

Your plan says "unlimited data", but the hotspot is capped at a few GB, throttled to a crawl, or blocked. **Hotspot Bypass VPN gives you an unlimited hotspot from the data you already pay for.** It skips Android's built-in tethering. The host phone opens a **Wi-Fi Direct** network and a local **SOCKS5 proxy**, so traffic from other devices leaves the phone as if the phone made it.

|  | Normal hotspot | Hotspot Bypass VPN |
|---|:---:|:---:|
| Hotspot data limit | Capped (often 5–50 GB) | **Unlimited*** |
| Hotspot speed throttling | Common | **None*** |
| Root needed | No | No |
| Works for phones, laptops, consoles and TVs | Yes | Yes |
| Full VPN on Windows and Linux (games, every app) | n/a | Yes |
| UDP for games and voice chat | Yes | Yes |
| Price | Carrier add-on | **Free** |

<sub>*Shared traffic uses your normal phone data, so it follows your phone plan's limits, not the hotspot allowance. Results depend on how your carrier detects tethering. It works for most people, but no app can promise every carrier in every country.</sub>

## ✨ Features

- ♾️ **Unlimited hotspot.** No hotspot data cap and no tethering throttle. Use your full mobile data plan on every device.
- 📡 **Wi-Fi Direct sharing.** A direct phone-to-device link instead of Android's hotspot.
- 🎮 **Built for gaming.** UDP support for Roblox, Discord voice and other real-time traffic, with MTU tuned to 1350.
- 👥 **Many devices at once.** Up to 256 connections in total and 128 per device, so one busy client can't hog the host.
- 🔒 **Stays on when locked.** A foreground service and wake lock keep sharing alive with the screen off or the app swiped away.
- 💻 **Full VPN on Windows and Linux.** A virtual adapter (TUN) sends every app and game through the phone. No proxy settings needed.
- 📺 **Consoles and TVs.** The Windows app shares its connection with a PS5, Xbox, Switch or smart TV over Mobile Hotspot or an Ethernet cable.
- 🩺 **Self-healing.** The laptop app keeps checking the connection and recovers on its own.
- 🚫 **No root, no account, no ads.**

## 🧭 How it works

```mermaid
flowchart LR
    A["📶 Mobile data<br/>4G / 5G"] --> B["📱 Host phone<br/>Share mode"]
    B -- "Wi-Fi Direct" --> C["📱 Android phone<br/>Connect mode · VPN"]
    B -- "Wi-Fi Direct" --> D["💻 Windows / Linux laptop<br/>Full VPN"]
    D -- "Hotspot or Ethernet" --> E["🎮 PS5 · Xbox · Switch · TV"]
```

## 🚀 Quick start

> Full step-by-step instructions with troubleshooting: **[Setup guide](https://nestchao.github.io/Hotspot-Bypass-VPN-Unlimited-Hotspot/guide/)**

**1. Host phone (the phone with data)**
Install the APK, open **Share (Host)**, pick **5 GHz** for gaming, and tap **START SERVICE**. Allow battery optimization to be ignored so it keeps running.

| Wi-Fi name | Password | Proxy IP | Port |
|---|---|---|---|
| `DIRECT-HotspotBypass` | Shown in the app | `192.168.49.1` | `8080` |

Each phone creates its own random password. You can change it in **Settings**.

**2. Connect a device**

| Device | What to do |
|---|---|
| 📱 **Android phone** | Join the Wi-Fi above (tap **Show QR code** on the host phone and scan it, or type the password), open **Connect (Client)**, enter `192.168.49.1` and `8080`, then tap **START VPN**. |
| 💻 **Windows laptop** | Open **Hotspot Bypass VPN**, type the Wi-Fi name and password from the phone, then click **Connect**. The app joins the Wi-Fi by itself and remembers it. |
| 🐧 **Linux laptop** | The same. Enter your password when the administrator prompt appears. |
| 🎮 **Console or TV** | Connect the laptop first. Under **Share**, pick Wi-Fi hotspot or Network cable, then click **Start sharing**. On the console, leave IP and DNS automatic and the proxy off. |

## ⬇️ Download

| Platform | File | Requirements |
|---|---|---|
| **Android** (host and client) | [Hotspot-Bypass-VPN.apk](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest/download/Hotspot-Bypass-VPN.apk) | Android 7.0+, Wi-Fi Direct |
| **Windows** installer | [HotspotBypassVPNSetup.exe](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest/download/HotspotBypassVPNSetup.exe) | Windows 10/11 64-bit, admin rights |
| **Windows** portable | [Hotspot_Bypass_VPN_Windows.zip](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest/download/Hotspot_Bypass_VPN_Windows.zip) | Extract fully before running |
| **Windows ARM64** portable | [Hotspot_Bypass_VPN_Windows_ARM64.zip](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest/download/Hotspot_Bypass_VPN_Windows_ARM64.zip) | Windows 11 on ARM (Snapdragon X etc.). Extract fully before running |
| **Linux** AppImage (x86_64) | [Hotspot_Bypass_VPN_Linux-x86_64.AppImage](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest/download/Hotspot_Bypass_VPN_Linux-x86_64.AppImage) | Ubuntu 22.04+ / Debian 12+, WebKitGTK 4.1 and pkexec. `chmod +x` before running |
| **Linux** AppImage (ARM64) | [Hotspot_Bypass_VPN_Linux-aarch64.AppImage](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest/download/Hotspot_Bypass_VPN_Linux-aarch64.AppImage) | Ubuntu 22.04+ / Debian 12+, WebKitGTK 4.1 and pkexec. `chmod +x` before running |
| **Linux** .deb (x86_64) | [Hotspot_Bypass_VPN_Linux_amd64.deb](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest/download/Hotspot_Bypass_VPN_Linux_amd64.deb) | Debian 12+ / Ubuntu 22.04+, amd64 |
| **Linux** .deb (ARM64) | [Hotspot_Bypass_VPN_Linux_arm64.deb](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest/download/Hotspot_Bypass_VPN_Linux_arm64.deb) | Debian 12+ / Ubuntu 22.04+, arm64 (Raspberry Pi 4/5 etc.) |

SHA-256 hashes and the changelog are on the **[download page](https://nestchao.github.io/Hotspot-Bypass-VPN-Unlimited-Hotspot/download/)**.

> [!NOTE]
> Windows Defender may flag the Windows client as `Trojan:Win32/Wacatac.H!ml`. This is a machine-learning false positive: the app changes routes and DNS, which looks like VPN hijacking. Verify the SHA-256 hash or run it from source. See [issue #11](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/issues/11).
>
> The Linux app needs `iproute2`, WebKitGTK 4.1 and, to join the Wi-Fi by itself, NetworkManager. The .deb installs what is missing; for the AppImage, install `libwebkit2gtk-4.1-0` yourself if it is not there. The .deb installs a polkit policy, so the administrator password is remembered for a few minutes. The AppImage asks every time it changes the network configuration. Joining the phone's Wi-Fi Direct network depends on the Wi-Fi card and driver; if your adapter cannot join a `DIRECT-…` group, use the Android client instead.
>
> On Ubuntu 24.04 and newer the AppImage may need FUSE 2: install `libfuse2`, or run it with `--appimage-extract-and-run`.

## ❓ FAQ

<details>
<summary><b>Do I need root?</b></summary>

No. The app uses only the standard Android VpnService and Wi-Fi Direct APIs.
</details>

<details>
<summary><b>How fast is it? Is it good for gaming?</b></summary>

Usually 10–40 Mbps, depending on signal, distance and band. UDP is supported, and it typically adds 30–60 ms on top of the phone's own ping. Use 5 GHz and keep the devices close.
</details>

<details>
<summary><b>Can my PS5 connect straight to the phone?</b></summary>

No. Consoles can't run the app or use a SOCKS5 proxy, so they go through the Windows client's sharing. That adds about 5–15 ms.
</details>

<details>
<summary><b>Connected, but pages won't load?</b></summary>

Set **Private DNS** on the client phone to Off or Automatic, then reconnect the VPN.
</details>

More answers: **[full FAQ](https://nestchao.github.io/Hotspot-Bypass-VPN-Unlimited-Hotspot/faq/)**

## 🛠️ Build from source

**Android app**
```bash
git clone https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot.git
cd Hotspot-Bypass-VPN-Unlimited-Hotspot
./gradlew assembleRelease
```

**Windows app** (Go, in Git Bash)
```bash
cd desktop
./build.sh                    # build/amd64/ with the program and wintun.dll
packaging/build-windows.sh    # optional: installer + ZIPs, needs Inno Setup 6 (VERSION=x.y.z to set the version)
```

**Linux app** (Go, with `libgtk-3-dev` and `libwebkit2gtk-4.1-dev`)
```bash
cd desktop
packaging/build-linux.sh      # build/linux/ with the AppImage and .deb
```

**Tests**
```bash
./gradlew testDebugUnitTest                         # Android unit tests (JDK 17+)
cd desktop && go test ./...                         # laptop app tests (on Linux with -tags webkit2_41)
node desktop/dev/check.mjs                          # opens the window with test data and tries every screen (Windows)
```
Every pull request runs both on GitHub Actions in `release-desktop.yml`: the Android tests and APK, and the laptop app's tests and packages for Windows and Linux (x64 and ARM64). Pushing a tag like `v6.1.2` also publishes a release, with the notes from `.github/release-notes/<tag>.md`. A release needs the `ANDROID_DEBUG_KEYSTORE_BASE64` secret: the APK must be signed with the same key as earlier releases so it installs over the old app, and the build fails otherwise.

**Website** (Astro)
```bash
cd website
npm install
npm run dev
```

<details>
<summary><b>Technical details</b></summary>

| Area | Implementation |
|---|---|
| Bypass method | SOCKS5 proxy on the host, reached over Wi-Fi Direct |
| Android client | `VpnService` + tun2socks, MTU 1350 |
| Persistence | Foreground service, WakeLock, AlarmManager restart |
| Connection limits | 256 total, 128 per client IP; 10-minute TCP and 5-minute UDP idle cleanup; 64 KB pipe buffers |
| Windows app | Go and Wails (one program), Wintun + tun2socks virtual adapter, checks the connection every 1–10 s |
| Linux app | The same program, kernel TUN device (`hbvpn0`) + tun2socks, root setup through a pkexec helper; systemd-resolved for DNS |
| Console sharing | Windows Internet Connection Sharing to Mobile Hotspot or a chosen Ethernet adapter; previous sharing settings are restored on stop |

</details>

## 🤝 Contributing

Bug reports, ideas and pull requests are welcome. When reporting a problem, include your phone model, Android, Windows or Linux version, and the app's activity log.

- 🐛 [Report a bug](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/issues/new)
- 💬 [Browse issues](https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/issues)

If this app gave you an unlimited hotspot, consider giving it a ⭐. It helps other people find it.

## ⚖️ Disclaimer

Sharing your connection is legal in most countries, but your carrier's terms may forbid tethering. You're responsible for how you use this app.

## 📄 License

[MIT](LICENSE) © 2026 nestchao
