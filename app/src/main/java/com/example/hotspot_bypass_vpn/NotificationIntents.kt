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

private const val ERROR_CHANNEL_ID = "service_errors"

/**
 * Posts a dismissible notification that says why a service stopped. The service's own
 * foreground notification disappears when it stops, so without this the reason was lost.
 */
fun postServiceErrorNotification(context: Context, notificationId: Int, title: String, text: String) {
    val manager = context.getSystemService(android.app.NotificationManager::class.java) ?: return
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        manager.createNotificationChannel(
            android.app.NotificationChannel(
                ERROR_CHANNEL_ID,
                "Service errors",
                android.app.NotificationManager.IMPORTANCE_DEFAULT
            )
        )
    }
    val notification = androidx.core.app.NotificationCompat.Builder(context, ERROR_CHANNEL_ID)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
        .setSmallIcon(android.R.drawable.stat_notify_error)
        .setContentIntent(openAppPendingIntent(context))
        .setAutoCancel(true)
        .build()
    try {
        manager.notify(notificationId, notification)
    } catch (e: SecurityException) {
        // POST_NOTIFICATIONS was denied; nothing else to do.
    }
}
