package com.example.hotspot_bypass_vpn.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** A row on a "Get ready" checklist. */
enum class CheckId {
    WIFI_ON,
    BATTERY_UNRESTRICTED,
    NEARBY_PERMISSION,
    NOTIFICATIONS,
    PRIVATE_DNS_OFF
}

data class CheckItem(val id: CheckId, val passed: Boolean, val required: Boolean)

/** What a checklist's Fix button does. */
sealed interface FixAction {
    data class OpenIntent(val intent: Intent, val fallback: Intent? = null) : FixAction
    data class RequestPermissions(val permissions: List<String>) : FixAction
}

/**
 * The checks both flows need before they can start, and the screens that fix them.
 * Every check is cheap, so the UI runs them again each time the app comes back to the front.
 */
object SystemChecks {

    fun isWifiOn(context: Context): Boolean {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        return wm.isWifiEnabled
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /** "off", "opportunistic" (Automatic) or "hostname" (a set provider). */
    fun privateDnsMode(context: Context): String = try {
        Settings.Global.getString(context.contentResolver, "private_dns_mode") ?: "off"
    } catch (e: Exception) {
        "unknown"
    }

    /** A set Private DNS provider sends DNS around the VPN, so pages do not load. */
    fun isPrivateDnsBlocking(context: Context): Boolean = privateDnsMode(context) == "hostname"

    /** Runtime permissions Wi-Fi Direct needs to create a group and read its details. */
    fun nearbyPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    /**
     * What to ask for to get [nearbyPermissions]. Android 12 ignores a request for precise
     * location on its own, so coarse location is asked for together with it before Android 13.
     */
    fun nearbyPermissionRequest(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            nearbyPermissions()
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }

    fun notificationPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            emptyList()
        }

    fun hasPermissions(context: Context, permissions: List<String>): Boolean =
        permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    fun shareChecks(context: Context): List<CheckItem> = buildList {
        add(CheckItem(CheckId.WIFI_ON, isWifiOn(context), required = true))
        add(CheckItem(CheckId.BATTERY_UNRESTRICTED, isIgnoringBatteryOptimizations(context), required = true))
        add(CheckItem(CheckId.NEARBY_PERMISSION, hasPermissions(context, nearbyPermissions()), required = true))
        if (notificationPermissions().isNotEmpty()) {
            add(CheckItem(CheckId.NOTIFICATIONS, hasPermissions(context, notificationPermissions()), required = false))
        }
    }

    fun connectChecks(context: Context): List<CheckItem> = buildList {
        add(CheckItem(CheckId.BATTERY_UNRESTRICTED, isIgnoringBatteryOptimizations(context), required = true))
        add(CheckItem(CheckId.PRIVATE_DNS_OFF, !isPrivateDnsBlocking(context), required = true))
        if (notificationPermissions().isNotEmpty()) {
            add(CheckItem(CheckId.NOTIFICATIONS, hasPermissions(context, notificationPermissions()), required = false))
        }
    }

    @SuppressLint("BatteryLife")
    fun fixFor(context: Context, id: CheckId): FixAction = when (id) {
        CheckId.WIFI_ON -> FixAction.OpenIntent(wifiSettingsIntent())
        CheckId.BATTERY_UNRESTRICTED -> FixAction.OpenIntent(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:${context.packageName}")),
            fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        )
        CheckId.NEARBY_PERMISSION -> FixAction.RequestPermissions(nearbyPermissionRequest())
        CheckId.NOTIFICATIONS -> FixAction.RequestPermissions(notificationPermissions())
        CheckId.PRIVATE_DNS_OFF -> FixAction.OpenIntent(
            Intent("android.settings.DNS_SETTINGS"),
            fallback = Intent(Settings.ACTION_WIRELESS_SETTINGS)
        )
    }

    fun wifiSettingsIntent(): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))

    /** Opens [intent]; tries [fallback], then the main Settings screen, if a phone lacks the screen. */
    fun launch(context: Context, intent: Intent, fallback: Intent? = null) {
        val candidates = listOfNotNull(intent, fallback, Intent(Settings.ACTION_SETTINGS))
        for (candidate in candidates) {
            try {
                if (context !is android.app.Activity) candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(candidate)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
    }

    /**
     * The name of the Wi-Fi network this phone is on, when Android lets the app see it.
     * Returns null when it is hidden (no location permission) or not connected.
     */
    @Suppress("DEPRECATION")
    fun currentWifiName(context: Context): String? {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val ssid = try {
            wm.connectionInfo?.ssid
        } catch (e: SecurityException) {
            null
        } ?: return null
        val clean = ssid.removeSurrounding("\"")
        return clean.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }
}
