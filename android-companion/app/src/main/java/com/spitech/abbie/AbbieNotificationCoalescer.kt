package com.spitech.abbie

import java.util.LinkedHashMap

/**
 * Suppresses notification row updates and bursts from the same app/category without
 * reading message previews. A removed notification can be announced again if reposted.
 */
internal class AbbieNotificationCoalescer(
    private val repeatWindowMs: Long = 15_000L,
    private val sameNotificationWindowMs: Long = 60_000L
) {
    private val notificationTimes = LinkedHashMap<String, Long>()
    private val appCategoryTimes = LinkedHashMap<String, Long>()

    @Synchronized
    fun shouldAnnounce(
        notificationKey: String,
        appCategoryKey: String,
        now: Long,
        configuredRepeatWindowMs: Long = repeatWindowMs
    ): Boolean {
        val activeWindow = configuredRepeatWindowMs.coerceIn(3_000L, 30_000L)
        prune(now, activeWindow)
        val previousNotification = notificationTimes[notificationKey]
        if (previousNotification != null && now - previousNotification < sameNotificationWindowMs) {
            return false
        }
        notificationTimes[notificationKey] = now

        val previousCategory = appCategoryTimes[appCategoryKey]
        if (previousCategory != null && now - previousCategory < activeWindow) {
            return false
        }
        appCategoryTimes[appCategoryKey] = now
        return true
    }

    @Synchronized
    fun remove(notificationKey: String) {
        notificationTimes.remove(notificationKey)
    }

    private fun prune(now: Long, activeWindow: Long) {
        notificationTimes.entries.removeAll { now - it.value >= sameNotificationWindowMs }
        appCategoryTimes.entries.removeAll { now - it.value >= activeWindow }
        while (notificationTimes.size > 180) notificationTimes.remove(notificationTimes.keys.first())
        while (appCategoryTimes.size > 120) appCategoryTimes.remove(appCategoryTimes.keys.first())
    }
}
