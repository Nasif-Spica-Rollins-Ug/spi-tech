package com.spitech.abbie

import android.content.Context
import java.util.Calendar

/** Quiet-hours policy shared by speech, battery ticks and mirrored notification pop-ups. */
internal object AbbieNotificationQuietHours {
    fun isAllowed(context: Context, category: String, calendar: Calendar = Calendar.getInstance()): Boolean {
        val prefs = context.getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("notification_quiet_hours_enabled", false) || isCritical(category)) return true
        val now = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val start = prefs.getInt("notification_quiet_hours_start", 22 * 60).coerceIn(0, 1439)
        val end = prefs.getInt("notification_quiet_hours_end", 7 * 60).coerceIn(0, 1439)
        return !isQuiet(now, start, end)
    }

    internal fun isQuiet(nowMinutes: Int, startMinutes: Int, endMinutes: Int): Boolean {
        val now = nowMinutes.coerceIn(0, 1439)
        val start = startMinutes.coerceIn(0, 1439)
        val end = endMinutes.coerceIn(0, 1439)
        if (start == end) return false
        return if (start < end) now >= start && now < end
        else now >= start || now < end
    }

    internal fun isCritical(category: String): Boolean =
        category.contains("critical", ignoreCase = true) ||
            category.contains("health", ignoreCase = true) ||
            category.contains("call", ignoreCase = true) ||
            category.contains("alarm", ignoreCase = true)
}
