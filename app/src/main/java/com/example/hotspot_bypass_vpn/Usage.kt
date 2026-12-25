package com.example.hotspot_bypass_vpn

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.Closeable
import java.util.Calendar
import java.util.Locale

/** The data of one month, as mobile plans count it. [month] is for example "2026-12". */
internal class MonthTotal(private var month: String, private var bytes: Long) {
    private var counted = 0L

    /** [now] is all that the service has counted since it started. Returns the bytes of [thisMonth]. */
    fun update(thisMonth: String, now: Long): Long {
        if (thisMonth != month) {
            month = thisMonth
            bytes = 0
        }
        bytes += maxOf(0, now - counted)
        counted = now
        return bytes
    }
}

/** Keeps the data used this month, also when the service ends. Each service has a file of its own. */
internal class Usage(context: Context, notice: Notice, private val traffic: Traffic) : Closeable {
    private val prefs = context.getSharedPreferences("usage_${notice.name.lowercase(Locale.ROOT)}", Context.MODE_PRIVATE)
    private val total = MonthTotal(prefs.getString("month", null) ?: month(), prefs.getLong("bytes", 0))
    private var saved = prefs.getLong("bytes", 0)
    private val handler = Handler(Looper.getMainLooper())
    private val save = object : Runnable {
        override fun run() {
            save()
            handler.postDelayed(this, 60_000)
        }
    }

    init {
        handler.postDelayed(save, 60_000)
    }

    @Synchronized
    fun thisMonth(): Long = total.update(month(), traffic.sum())

    private fun save() {
        val bytes = thisMonth()
        if (bytes == saved) return
        saved = bytes
        prefs.edit().putString("month", month()).putLong("bytes", bytes).apply()
    }

    override fun close() {
        handler.removeCallbacks(save)
        save()
    }

    private fun month() = Calendar.getInstance().let { String.format(Locale.ROOT, "%d-%02d", it[Calendar.YEAR], it[Calendar.MONTH] + 1) }
}

/** A number and its unit, counted as mobile plans do: 1 GB is 1,000 MB. */
internal fun dataText(bytes: Long?): Pair<String, String> {
    fun short(value: Double, digits: Int) = String.format(Locale.US, "%.${digits}f", value)
    val mb = (bytes ?: return "–" to "GB") / 1e6
    return when {
        mb < 9.95 -> short(mb, 1) to "MB"
        mb < 999.5 -> short(mb, 0) to "MB"
        mb < 9_995 -> short(mb / 1000, 2) to "GB"
        mb < 99_950 -> short(mb / 1000, 1) to "GB"
        else -> short(mb / 1000, 0) to "GB"
    }
}
