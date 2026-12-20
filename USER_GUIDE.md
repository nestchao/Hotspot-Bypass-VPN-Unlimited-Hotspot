# Hotspot Bypass VPN - User Guide

This guide explains how to use the **Hotspot Bypass VPN** system to share your phone's internet with your PC without hitting "Hotspot Data" limits.

---

## 🚀 Quick Start (Personal Browsing)
Use this mode for web browsing, Netflix, and basic apps.

> The app has a short animated guide. It opens the first time you start the app, and you can open it again any time with the **?** button or **Settings → Show the guide again**.

1.  **On your Android phone (the one with mobile data):**
    *   Open **Hotspot Bypass VPN** and tap **Share my internet**.
    *   Work through the **Get ready** checklist. Each row shows a tick when it is done, or a **Fix** / **Allow** button that opens the right setting:
        *   **Wi-Fi is on** (you don't have to join a network).
        *   **Battery is unrestricted**, so Android doesn't pause the app when the screen is off.
        *   **Nearby devices permission** (Android 13+) or **Location permission** (older Android), needed to create the Wi-Fi Direct network.
        *   **Notifications** (recommended), so you get a notification with a **Stop sharing** button.
    *   Choose the Wi-Fi band: **2.4 GHz** reaches farther, **5 GHz** is faster when devices are close.
    *   Tap **Start sharing**. When the **Sharing is on** card appears, it shows the **Wi-Fi name**, **Password**, **Proxy IP** and **Port**, each with a copy button, plus **Copy all** and how many devices are connected.
    *   You do **not** need to enter a port on the phone. The **Use another phone's internet** screen is only for routing a second phone through this one.

2.  **On your Windows Laptop:**
    *   Join the Wi-Fi network shown on the **Sharing is on** card.
    *   Open `LaptopProxy.exe` (or run `main.py`).
    *   The **Phone IP** (`192.168.49.1`) and **Port** (`8080`) are already filled in. Only change them if the Sharing card shows different values.
    *   Click **START**.
    *   *The app will automatically set your Windows System Proxy.*

---

## 📱 Sharing to a second Android phone

1.  On the phone with data, start sharing as above.
2.  On the second phone, open **Hotspot Bypass VPN** and tap **Use another phone's internet**:
    *   **Join the host's Wi-Fi**: tap **Open Wi-Fi settings** and join the network whose name starts with `DIRECT-`.
    *   **Get ready**: set **Battery is unrestricted**, and make sure **Private DNS is Off or Automatic** (a Private DNS provider sends DNS around the VPN, so pages don't load).
    *   **Host address**: `192.168.49.1` and `8080` are filled in for you. The app tells you right away if a value is wrong.
    *   Tap **Connect**, then **OK** when Android asks to allow a VPN connection. A key icon appears in the status bar.
3.  If the host phone goes away for a moment, the app shows **Reconnecting** and reconnects by itself. After about 2 minutes without the host it stops and tells you why. Use **Reconnect** or **Disconnect** at any time. **Disconnect** is also in the notification.

---

## 🎮 Global VPN Mode (Gaming & Full System)
Use this mode for **Steam, Discord, Call of Duty, or any UDP/Game traffic**.

1.  **Perform the Android steps** from the Quick Start above.
2.  **On your Windows Laptop:**
    *   Right-click `LaptopProxy.exe` and select **Run as Administrator** (Required for network routing).
    *   Ensure **Routing Mode** is set to **GLOBAL VPN**.
    *   Click **START**.
    *   The app will download necessary drivers (first time only) and create a virtual network adapter called `LaptopProxyVPN`.
    *   Once the status says **Connected**, 100% of your laptop's traffic is now routed through your phone's cellular data.

---

## 🛠 Troubleshooting

### "No Internet" on Laptop after starting
*   **Check Admin Rights:** Global VPN mode **must** be run as Administrator.
*   **Check Firewall:** If prompted by Windows Firewall, click "Allow Access".
*   **Reconnect Wi-Fi:** Sometimes Windows gets confused; toggle your Wi-Fi off and on.

### "Unreachable" error in log
*   Ensure the Android app shows **Sharing is on** (you tapped **Start sharing**).
*   Check that your Laptop is connected to the **Phone's Hotspot**, not your home Wi-Fi.

### Closing the App
*   You can close the app at any time. It will automatically clean up your routes and restore your normal internet connection.

### Sharing doesn't start, or a phone can't connect
*   Read the message on the Share or Connect screen; it says what went wrong and what to try.
*   For more detail, open **Settings → Diagnostics log** (hidden by default) and include it when you report a problem.

---

## 💡 Pro-Tips
*   **Battery:** Using Global VPN mode on the phone uses significant battery. Keep your phone plugged in!
*   **Data Usage:** While this bypasses hotspot limits, it still uses your phone's **Primary Data**. Keep an eye on your monthly allowance.
