package com.example.hotspot_bypass_vpn

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log

/**
 * Schedules [restartIntent] to start its foreground service again about a second from now.
 * Used when the app is swiped away so sharing and the VPN come back on their own.
 * Prefers an exact alarm and falls back to an inexact one when exact alarms are not allowed.
 */
internal fun scheduleServiceRestart(
    context: Context,
    restartIntent: Intent,
    requestCode: Int,
    logTag: String
) {
    val appContext = context.applicationContext
    val flags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
    val pendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        PendingIntent.getForegroundService(appContext, requestCode, restartIntent, flags)
    } else {
        PendingIntent.getService(appContext, requestCode, restartIntent, flags)
    }

    val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val triggerTime = SystemClock.elapsedRealtime() + 1000L
    val type = AlarmManager.ELAPSED_REALTIME_WAKEUP

    fun setInexact() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setAndAllowWhileIdle(type, triggerTime, pendingIntent)
        } else {
            alarmManager.set(type, triggerTime, pendingIntent)
        }
    }

    try {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms() -> setInexact()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
                alarmManager.setExactAndAllowWhileIdle(type, triggerTime, pendingIntent)
            else -> alarmManager.set(type, triggerTime, pendingIntent)
        }
    } catch (e: SecurityException) {
        Log.e(logTag, "Exact alarm permission missing, using inexact fallback", e)
        setInexact()
    }
}
