package com.example.hotspot_bypass_vpn

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Shows one screen with made-up data, to look at it and to take pictures. Only in the debug build.
 *   adb shell am start -n <app id>/com.example.hotspot_bypass_vpn.ScreensActivity --es scene sharing --ez dark true --ez wide true --ef font 1.5 --ez notices true
 */
class ScreensActivity : ComponentActivity() {
    private val details = HostInfo("DIRECT-HotspotBypass", "k7mp4x9t", "192.168.49.1", "8080")

    private val devicesHere = listOf(
        Joined("Redmi Pad", "192.168.49.71", 2_340_000_000), Joined("Mia's laptop", "192.168.49.159", 1_068_000_000), Joined(null, "192.168.49.20", 4_100_000), Joined(null, null, 0)
    )

    private fun live(devices: Int = 0, seconds: Long = 4_320, count: Int = 150, last: Int = 0) = Live(
        now = 300_000, seconds = seconds, down = 24.3, up = 6.2, used = 3_412_000_000, month = 41_870_000_000,
        joined = devicesHere.take(devices),
        delays = List(count) { i -> Delay(300_000L - (count - 1 - i) * 2_000, if (i >= count - last) -1 else 46 + (i * 7 % 11) + if (i % 37 == 5) 58 else 0) }
    )

    private val scenes = mapOf(
        "share" to Ui(band = 2),
        "share-coach" to Ui(band = 2, coach = CoachPath.SHARE),
        "ask" to Ui(coach = CoachPath.ASK),
        "starting" to Ui(sharing = true),
        "sharing" to Ui(sharing = true, details = details, live = live(2), band = 2),
        "qr" to Ui(sharing = true, details = details, live = live(2), band = 2, showCode = true),
        "devices" to Ui(sharing = true, details = details, live = live(4), band = 2),
        "sharing-coach" to Ui(sharing = true, details = details, live = live(0, 9, 4), band = 2, ownBand = 1, coach = CoachPath.SHARE),
        "sharing-offline" to Ui(sharing = true, details = details, live = live(1, last = 4), band = 2),
        "connect" to Ui(tab = 1, onHostWifi = true),
        "connect-wifi" to Ui(tab = 1, coach = CoachPath.CONNECT, autostartOff = true),
        "connect-coach" to Ui(tab = 1, onHostWifi = true, coach = CoachPath.CONNECT),
        "connect-problem" to Ui(tab = 1, problem = VpnProblem.BATTERY_LIMITED),
        "connect-busy" to Ui(tab = 1, sharing = true, details = details),
        "vpn-starting" to Ui(tab = 1, vpn = true, onHostWifi = true),
        "vpn" to Ui(tab = 1, vpn = true, vpnReady = true, onHostWifi = true, live = live()),
        "vpn-offline" to Ui(tab = 1, vpn = true, vpnReady = true, onHostWifi = true, live = live(last = 4)),
        "vpn-left" to Ui(tab = 1, vpn = true, vpnReady = true, live = live(last = 4)),
        "settings" to Ui(page = Page.SETTINGS, sharing = true, version = BuildConfig.VERSION_NAME, log = listOf("Starting Host Service...", "Host Service Stopped.", "VPN connected to 192.168.49.1:8080 over the host's Wi-Fi")),
        "update" to Ui(band = 2, version = "6.1.3", newer = "6.2.0"),
        "update-vpn" to Ui(tab = 1, vpn = true, vpnReady = true, onHostWifi = true, live = live(), version = "6.1.3", newer = "6.2.0"),
        "update-settings" to Ui(page = Page.SETTINGS, version = "6.1.3", newer = "6.2.0"),
        "guide" to Ui(page = Page.GUIDE)
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scene = intent.getStringExtra("scene") ?: "share"
        val ui = scenes[scene] ?: error("No scene called $scene")
        if (intent.getBooleanExtra("notices", false)) {
            Notice.SHARING.show(this, "Sharing is on", "DIRECT-HotspotBypass · 2 devices joined", System.currentTimeMillis() - 754_000)
            Notice.VPN.show(this, "The VPN is on", "This device uses the other phone's internet.", System.currentTimeMillis() - 65_000)
        }
        requestedOrientation =
            if (intent.getBooleanExtra("wide", false)) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setContent {
            val real = LocalDensity.current
            val font = intent.getFloatExtra("font", real.fontScale)
            CompositionLocalProvider(LocalDensity provides Density(real.density, font), LocalConfiguration provides Configuration(LocalConfiguration.current).apply { fontScale = font }) {
                BypassVPNTheme(dark = intent.getBooleanExtra("dark", false)) { App(ui, object : Actions {}) }
            }
        }
    }
}
