package com.example.hotspot_bypass_vpn

import android.provider.Settings

/** Why the VPN did not start, what the user can do about it, and the settings page that helps. */
internal enum class VpnProblem(
    val message: String,
    val settingsLabel: String? = null,
    val settingsAction: String? = null,
    val title: String = "VPN not started"
) {
    BATTERY_LIMITED(
        "Android may cut the VPN off to save battery. Open battery settings, choose \"Allow\" or \"No restrictions\" " +
            "for this app, then come back and tap START VPN again.",
        "OPEN BATTERY SETTINGS",
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
    ),
    NOT_ALLOWED(
        "Android did not allow the VPN. If you saw no question from Android, another VPN app is probably set to " +
            "\"Always-on VPN\". Open VPN settings, tap the gear next to that app, turn \"Always-on VPN\" off, then try again.",
        "OPEN VPN SETTINGS",
        Settings.ACTION_VPN_SETTINGS
    ),
    RESTRICTED(
        "This phone does not allow new VPNs. A work profile, a parental control app or whoever manages the phone has turned them off."
    ),
    NOT_ON_HOST_WIFI(
        "This phone is not on the host's Wi-Fi. Join it in Wi-Fi settings, check that the IP address matches the host, then try again.",
        "OPEN WI-FI SETTINGS",
        Settings.ACTION_WIFI_SETTINGS
    ),
    HOST_SILENT(
        "This phone is on the host's Wi-Fi, but the host does not answer. On the host phone, check that sharing is on " +
            "and that its IP and port match the ones above."
    ),
    STOPPED(
        "It stopped without being asked to. Android may have closed it to free memory for another app. Tap START VPN to connect again.",
        title = "VPN stopped"
    ),
    FAILED("Something went wrong while starting the VPN. Try again. If it keeps happening, restart this phone.")
}
