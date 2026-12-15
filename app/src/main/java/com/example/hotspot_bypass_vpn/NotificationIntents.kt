package com.example.hotspot_bypass_vpn

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * PendingIntent that brings the app to the front when a service notification is tapped.
 *
 * SINGLE_TOP | CLEAR_TOP together with launchMode="singleTop" in the manifest reuse the
 * MainActivity that is already open instead of stacking a second copy on top of it.
 */
fun openAppPendingIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    return PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}
