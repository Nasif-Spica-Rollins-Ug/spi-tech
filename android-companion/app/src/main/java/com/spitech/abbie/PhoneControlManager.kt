package com.spitech.abbie

import android.app.Activity
import android.app.KeyguardManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.util.concurrent.TimeUnit

/**
 * Android-supported phone controls and read-only device monitoring.
 * Actions that Android reserves for privileged/system apps intentionally open
 * the appropriate system UI instead of pretending that they succeeded.
 */
object PhoneControlManager {
    data class BatterySnapshot(
        val percent: Int,
        val charging: Boolean,
        val pluggedIn: Boolean,
        val temperatureC: Double?,
        val voltageMv: Int?,
        val currentMicroA: Int?,
        val chargingPowerW: Double?,
        val health: String,
        val thermalStatus: String
    )

    data class AppUsage(
        val label: String,
        val packageName: String,
        val foregroundMinutes: Long,
        val mobileBytes: Long,
        val wifiBytes: Long,
        val mobileForegroundBytes: Long,
        val wifiForegroundBytes: Long
    )

    data class MonthlyUsage(val label: String, val mobileBytes: Long?, val wifiBytes: Long?)

    data class NetworkSnapshot(
        val periodLabel: String,
        val mobileTotalBytes: Long?,
        val wifiTotalBytes: Long?,
        val apps: List<AppUsage>
    )

    private data class UidTraffic(
        var mobile: Long = 0L,
        var wifi: Long = 0L,
        var mobileForeground: Long = 0L,
        var wifiForeground: Long = 0L
    )

    fun requestUnlock(activity: Activity, onResult: (String) -> Unit) {
        val manager = activity.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!manager.isKeyguardLocked) {
            onResult("The phone is already unlocked.")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = onResult("Phone unlocked using the phone's normal security settings.")
                override fun onDismissCancelled() = onResult("Unlock cancelled. Your PIN, password or biometrics remain in control.")
                override fun onDismissError() = onResult("Android could not dismiss the lock screen. Unlock normally.")
            })
        } else {
            onResult("Android requires you to unlock the phone normally.")
        }
    }

    fun openWifiControls(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try { context.startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (_: Exception) { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        } else {
            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openMobileDataControls(context: Context) {
        context.startActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun requestBluetoothOn(context: Context): Boolean {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { context.startActivity(intent); true } catch (_: Exception) { false }
    }

    fun openBluetoothControls(context: Context) {
        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openMusic(context: Context) {
        // Prefer the user's requested Phoenix player by its installed app label,
        // avoiding a hard-coded package name that varies between Phoenix releases.
        val phoenixPackage = try {
            context.packageManager.getInstalledApplications(0)
                .firstOrNull { info ->
                    context.packageManager.getApplicationLabel(info).toString()
                        .contains("Phoenix", ignoreCase = true) &&
                        context.packageManager.getLaunchIntentForPackage(info.packageName) != null
                }?.packageName
        } catch (_: Exception) { null }

        val intent = phoenixPackage?.let { context.packageManager.getLaunchIntentForPackage(it) }
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC).let { musicIntent ->
                context.packageManager.resolveActivity(musicIntent, 0)?.let { musicIntent }
            }
            ?: throw IllegalStateException("Phoenix music player was not found. Install Phoenix or choose a music player.")

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun dial(context: Context, number: String?) {
        val uri = if (number.isNullOrBlank()) Uri.parse("tel:") else Uri.fromParts("tel", number, null)
        context.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun hangUpLimitation(): String =
        "Android does not let an ordinary assistant hang up calls directly. Abbie needs to become the default phone app and implement its in-call service, or use a supported manufacturer/telecom integration."

    fun batterySnapshot(context: Context): BatterySnapshot {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else -1
        val state = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val temp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val healthCode = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        val health = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheating"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over-voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Unspecified issue"
            else -> "Unknown"
        }
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (power.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Normal"
                PowerManager.THERMAL_STATUS_LIGHT -> "Light"
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
                PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
                PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown risk"
                else -> "Unknown"
            }
        } else "Not exposed by this Android version"
        val charging = state == BatteryManager.BATTERY_STATUS_CHARGING || state == BatteryManager.BATTERY_STATUS_FULL
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val current = try { batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) } catch (_: Exception) { Int.MIN_VALUE }
        val usableCurrent = if (current == Int.MIN_VALUE || current == 0) null else current
        val powerWatts = if (charging && usableCurrent != null && voltage > 0)
            kotlin.math.abs(usableCurrent.toLong()) * voltage / 1_000_000_000.0 else null
        return BatterySnapshot(
            percent, charging, plugged, if (temp >= 0) temp / 10.0 else null,
            if (voltage >= 0) voltage else null, usableCurrent, powerWatts, health, thermal
        )
    }

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        @Suppress("DEPRECATION")
        return appOps.checkOpNoThrow("android:get_usage_stats", android.os.Process.myUid(), context.packageName) == android.app.AppOpsManager.MODE_ALLOWED
    }

    fun openUsageSettings(context: Context) {
        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * Reads Android's network accounting for the selected rolling period.
     * Includes apps with background-only traffic, not just apps recently opened.
     * Android reports bucketed network-layer totals; this is not packet-by-packet
     * live inspection and refresh precision depends on Android's accounting bins.
     */
    fun networkSnapshot(context: Context, days: Int, limit: Int = 40): NetworkSnapshot {
        val safeDays = days.coerceIn(1, 30)
        val end = System.currentTimeMillis()
        val start = end - TimeUnit.DAYS.toMillis(safeDays.toLong())
        val network = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val byUid = mutableMapOf<Int, UidTraffic>()

        fun collect(type: Int, mobile: Boolean) {
            val stats = network.querySummary(type, null, start, end)
            val bucket = NetworkStats.Bucket()
            try {
                while (stats.hasNextBucket()) {
                    if (!stats.getNextBucket(bucket)) break
                    val uid = bucket.uid
                    if (uid < 0) continue
                    val bytes = bucket.rxBytes + bucket.txBytes
                    val traffic = byUid.getOrPut(uid) { UidTraffic() }
                    if (mobile) {
                        traffic.mobile += bytes
                        if (bucket.state == NetworkStats.Bucket.STATE_FOREGROUND) traffic.mobileForeground += bytes
                    } else {
                        traffic.wifi += bytes
                        if (bucket.state == NetworkStats.Bucket.STATE_FOREGROUND) traffic.wifiForeground += bytes
                    }
                }
            } finally {
                stats.close()
            }
        }

        try { collect(ConnectivityManager.TYPE_MOBILE, true) } catch (_: Exception) { }
        try { collect(ConnectivityManager.TYPE_WIFI, false) } catch (_: Exception) { }

        val foregroundByPackage = mutableMapOf<String, Long>()
        try {
            val usage = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            usage.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end).forEach {
                foregroundByPackage[it.packageName] = (foregroundByPackage[it.packageName] ?: 0L) + it.totalTimeInForeground
            }
        } catch (_: Exception) { }

        val rows = byUid.mapNotNull { (uid, traffic) ->
            val packages = try { context.packageManager.getPackagesForUid(uid)?.toList().orEmpty() } catch (_: Exception) { emptyList() }
            val packageName = packages.firstOrNull() ?: "uid:$uid"
            val appInfo = try { context.packageManager.getApplicationInfo(packageName, 0) } catch (_: Exception) { null }
            val label = appInfo?.let { context.packageManager.getApplicationLabel(it).toString() }
                ?: if (packages.isEmpty()) "Android / system (UID $uid)" else packageName
            val foreground = packages.sumOf { foregroundByPackage[it] ?: 0L }
            if (traffic.mobile == 0L && traffic.wifi == 0L && foreground == 0L) null
            else AppUsage(
                label = label,
                packageName = packageName,
                foregroundMinutes = TimeUnit.MILLISECONDS.toMinutes(foreground),
                mobileBytes = traffic.mobile,
                wifiBytes = traffic.wifi,
                mobileForegroundBytes = traffic.mobileForeground,
                wifiForegroundBytes = traffic.wifiForeground
            )
        }.sortedByDescending { it.mobileBytes + it.wifiBytes }.take(limit)

        fun deviceTotal(type: Int): Long? = try {
            val bucket = network.querySummaryForDevice(type, null, start, end)
            bucket.rxBytes + bucket.txBytes
        } catch (_: Exception) { null }

        return NetworkSnapshot(
            periodLabel = when (safeDays) { 1 -> "Last 24 hours"; 7 -> "Last 7 days"; else -> "Last 30 days" },
            mobileTotalBytes = deviceTotal(ConnectivityManager.TYPE_MOBILE),
            wifiTotalBytes = deviceTotal(ConnectivityManager.TYPE_WIFI),
            apps = rows
        )
    }


    fun monthlyNetworkUsage(context: Context, months: Int = 6): List<MonthlyUsage> {
        val network = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val calendar = java.util.Calendar.getInstance()
        calendar.set(java.util.Calendar.DAY_OF_MONTH, 1)
        calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
        calendar.set(java.util.Calendar.MINUTE, 0)
        calendar.set(java.util.Calendar.SECOND, 0)
        calendar.set(java.util.Calendar.MILLISECOND, 0)
        val currentMonth = calendar.clone() as java.util.Calendar
        val results = mutableListOf<MonthlyUsage>()
        for (offset in (months - 1 downTo 0)) {
            val startCal = currentMonth.clone() as java.util.Calendar
            startCal.add(java.util.Calendar.MONTH, -offset)
            val endCal = startCal.clone() as java.util.Calendar
            endCal.add(java.util.Calendar.MONTH, 1)
            val start = startCal.timeInMillis
            val end = minOf(endCal.timeInMillis, System.currentTimeMillis())
            fun total(type: Int): Long? = try {
                if (end <= start) 0L else network.querySummaryForDevice(type, null, start, end).let { it.rxBytes + it.txBytes }
            } catch (_: Exception) { null }
            results.add(MonthlyUsage(java.text.SimpleDateFormat("MMM", java.util.Locale.getDefault()).format(startCal.time),
                total(ConnectivityManager.TYPE_MOBILE), total(ConnectivityManager.TYPE_WIFI)))
        }
        return results
    }

    fun liveNetworkType(context: Context): String {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = connectivity.activeNetwork
        val caps = connectivity.getNetworkCapabilities(active) ?: return "Offline"
        if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi"
        if (!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) return "Connected"
        return try {
            val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as android.telephony.TelephonyManager
            when (telephony.dataNetworkType) {
                android.telephony.TelephonyManager.NETWORK_TYPE_LTE,
                android.telephony.TelephonyManager.NETWORK_TYPE_IWLAN -> "LTE / 4G"
                android.telephony.TelephonyManager.NETWORK_TYPE_NR -> "5G"
                android.telephony.TelephonyManager.NETWORK_TYPE_HSPAP,
                android.telephony.TelephonyManager.NETWORK_TYPE_HSPA,
                android.telephony.TelephonyManager.NETWORK_TYPE_HSUPA,
                android.telephony.TelephonyManager.NETWORK_TYPE_HSDPA,
                android.telephony.TelephonyManager.NETWORK_TYPE_UMTS,
                android.telephony.TelephonyManager.NETWORK_TYPE_EVDO_0,
                android.telephony.TelephonyManager.NETWORK_TYPE_EVDO_A,
                android.telephony.TelephonyManager.NETWORK_TYPE_EVDO_B,
                android.telephony.TelephonyManager.NETWORK_TYPE_EHRPD -> "3G"
                android.telephony.TelephonyManager.NETWORK_TYPE_EDGE,
                android.telephony.TelephonyManager.NETWORK_TYPE_GPRS,
                android.telephony.TelephonyManager.NETWORK_TYPE_CDMA,
                android.telephony.TelephonyManager.NETWORK_TYPE_1xRTT -> "2G"
                else -> "Mobile network (type unavailable)"
            }
        } catch (_: SecurityException) { "Mobile network (phone permission needed)" }
        catch (_: Exception) { "Mobile network (type unavailable)" }
    }

    fun formatSpeed(bytesPerSecond: Long): String {
        if (bytesPerSecond < 1024) return "$bytesPerSecond B/s"
        if (bytesPerSecond < 1024 * 1024) return "%.1f KB/s".format(bytesPerSecond / 1024.0)
        return "%.2f MB/s".format(bytesPerSecond / (1024.0 * 1024.0))
    }

    fun formatBytes(bytes: Long?): String = when {
        bytes == null -> "Unavailable"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    }
}
