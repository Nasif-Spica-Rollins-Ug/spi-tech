package com.spitech.abbie

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.os.Process
import java.text.DecimalFormat

/**
 * Best-effort per-app mobile-data monitoring using Android's public usage-statistics API.
 * STATE_DEFAULT is described by Android as usage not accounted for in another state, so
 * alerts deliberately describe it as non-foreground/other usage rather than asserting
 * that every byte was definitely transferred while the app was backgrounded.
 */
internal object AbbieAppUsageMonitor {
    const val PREFERENCE_ENABLED = "background_data_alerts_enabled"
    const val MIN_BACKGROUND_MOBILE_BYTES = 75L * 1024L * 1024L
    const val WINDOW_MILLIS = 6L * 60L * 60L * 1000L
    const val ALERT_COOLDOWN_MILLIS = 6L * 60L * 60L * 1000L

    data class Alert(
        val uid: Int,
        val packageName: String,
        val appName: String,
        val bytes: Long
    )

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        return try {
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            ) == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    fun isHighBackgroundUsage(bytes: Long): Boolean =
        bytes >= MIN_BACKGROUND_MOBILE_BYTES

    fun shouldAnnounce(lastAnnouncedAt: Long, now: Long): Boolean =
        lastAnnouncedAt <= 0L || now - lastAnnouncedAt >= ALERT_COOLDOWN_MILLIS

    /**
     * Queries a six-hour mobile-data summary. Android 10 permits a null subscriber ID
     * for mobile usage when the caller does not have subscriber-ID access.
     * This method may take several seconds and must only run on a worker thread.
     */
    fun findHighNonForegroundMobileUsage(
        context: Context,
        now: Long = System.currentTimeMillis()
    ): List<Alert> {
        if (!hasUsageAccess(context)) return emptyList()
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return emptyList()
        val stats = manager.querySummary(
            ConnectivityManager.TYPE_MOBILE,
            null,
            (now - WINDOW_MILLIS).coerceAtLeast(0L),
            now
        ) ?: return emptyList()

        val bytesByUid = LinkedHashMap<Int, Long>()
        try {
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                if (!stats.getNextBucket(bucket)) break
                if (bucket.uid < 10_000 || bucket.state != NetworkStats.Bucket.STATE_DEFAULT) continue
                val received = bucket.rxBytes.coerceAtLeast(0L)
                val sent = bucket.txBytes.coerceAtLeast(0L)
                val total = if (Long.MAX_VALUE - received < sent) Long.MAX_VALUE else received + sent
                bytesByUid[bucket.uid] = (bytesByUid[bucket.uid] ?: 0L).let {
                    if (Long.MAX_VALUE - it < total) Long.MAX_VALUE else it + total
                }
            }
        } finally {
            stats.close()
        }

        val packageManager = context.packageManager
        return bytesByUid.mapNotNull { (uid, bytes) ->
            if (!isHighBackgroundUsage(bytes)) return@mapNotNull null
            val packageName = packageManager.getPackagesForUid(uid)
                ?.firstOrNull { it != context.packageName } ?: return@mapNotNull null
            val application = try {
                packageManager.getApplicationInfo(packageName, 0)
            } catch (_: Exception) {
                return@mapNotNull null
            }
            if ((application.flags and ApplicationInfo.FLAG_SYSTEM) != 0) return@mapNotNull null
            val label = packageManager.getApplicationLabel(application).toString()
                .trim().ifBlank { packageName.substringAfterLast('.') }
            Alert(uid, packageName, label, bytes)
        }.sortedByDescending { it.bytes }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = -1
        do {
            value /= 1024.0
            index++
        } while (value >= 1024.0 && index < units.lastIndex)
        return DecimalFormat("0.0").format(value) + " " + units[index]
    }
}
