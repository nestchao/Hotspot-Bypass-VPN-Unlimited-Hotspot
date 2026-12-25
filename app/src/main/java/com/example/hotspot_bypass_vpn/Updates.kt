package com.example.hotspot_bypass_vpn

import android.content.Context
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

private const val RELEASES = "https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot/releases/latest"
internal const val NEWEST_APK = "$RELEASES/download/Hotspot-Bypass-VPN.apk"

private const val DAY_MS = 24 * 60 * 60 * 1000L
private const val LATER_MS = 3 * DAY_MS

/** Whether [found] is a higher version than [own], like 6.10.0 and v6.9. False when one is not a version. */
internal fun isNewer(found: String, own: String): Boolean {
    fun numbers(version: String) = Regex("""^v?(\d{1,6}(?:\.\d{1,6}){1,3})(?![\d.])""").find(version)?.groupValues?.get(1)?.split('.')?.map(String::toInt)
    val a = numbers(found) ?: return false
    val b = numbers(own) ?: return false
    for (i in 0 until maxOf(a.size, b.size)) {
        val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}

/**
 * The newest release, like "6.2.0". GitHub answers this address with the way to that release, so
 * its name is known without loading a page. The request says nothing about this phone.
 */
@Throws(IOException::class)
internal fun newestVersion(proxy: Proxy, address: String = RELEASES): String {
    val connection = URL(address).openConnection(proxy) as HttpURLConnection
    try {
        connection.requestMethod = "HEAD"
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("User-Agent", "HotspotBypassVPN") // the usual one names the phone's model
        val release = connection.getHeaderField("Location")?.substringAfter("/releases/tag/", "").orEmpty()
        if (!Regex("""v?\d[\w.-]{0,30}""").matches(release)) throw IOException("No release in the answer (${connection.responseCode})")
        return release.removePrefix("v")
    } finally {
        connection.disconnect()
    }
}

/** What is known about new versions. Kept, so that the message is there without asking GitHub each time. */
internal class Updates(context: Context) {
    // Not in bypass_vpn_prefs: the VPN's process also writes that file and can put back old values.
    private val kept = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    val own: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    /** The newer version, or null. */
    val newer: String? get() = kept.getString("newest", null)?.takeIf { isNewer(it, own) }

    /** The user does not want to see the message about this version for now. */
    val later: Boolean get() = kept.getString("later", null) == newer && recent("laterAt", LATER_MS)

    val isDue: Boolean get() = !recent("askedAt", DAY_MS)

    fun found(version: String) = kept.edit().putString("newest", version).putLong("askedAt", System.currentTimeMillis()).apply()

    fun notNow() = kept.edit().putString("later", newer).putLong("laterAt", System.currentTimeMillis()).apply()

    // A time in the future means that the clock was changed.
    private fun recent(key: String, time: Long) = System.currentTimeMillis() - kept.getLong(key, 0) in 0 until time
}
