package com.spitech.abbie

import android.app.Activity
import android.app.KeyguardManager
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
        val health: String,
        val thermalStatus: String
    )

    data class AppUsage(
        val label: String,
        val packageName: String,
        val foregroundMinutes: Long,
        val mobileBytes: Long?,
        val wifiBytes: Long?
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
            try { context.startActivity(Intent(Settings.Panel.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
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
        val intent = context.packageManager.getLaunchIntentForPackage("com.google.android.music")
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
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
        return BatterySnapshot(
            percent, state == BatteryManager.BATTERY_STATUS_CHARGING || state == BatteryManager.BATTERY_STATUS_FULL,
            plugged, if (temp >= 0) temp / 10.0 else null,
            if (voltage >= 0) voltage else null, health, thermal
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

    fun recentApps(context: Context, limit: Int = 8): List<AppUsage> {
        if (!hasUsageAccess(context)) return emptyList()
        val now = System.currentTimeMillis()
        val start = now - TimeUnit.DAYS.toMillis(1)
        val usage = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val stats = usage.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, now)
            .filter { it.totalTimeInForeground > 0 }
            .sortedByDescending { it.totalTimeInForeground }
            .take(limit)
        val network = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        return stats.map { stat ->
            val app = try { context.packageManager.getApplicationInfo(stat.packageName, 0) } catch (_: Exception) { null }
            val label = app?.let { context.packageManager.getApplicationLabel(it).toString() } ?: stat.packageName
            val uid = app?.uid
            AppUsage(label, stat.packageName, TimeUnit.MILLISECONDS.toMinutes(stat.totalTimeInForeground),
                uid?.let { uidBytes(network, ConnectivityManager.TYPE_MOBILE, it, start, now) },
                uid?.let { uidBytes(network, ConnectivityManager.TYPE_WIFI, it, start, now) })
        }
    }

    private fun uidBytes(manager: NetworkStatsManager, type: Int, uid: Int, start: Long, end: Long): Long? {
        return try {
            val stats = manager.queryDetailsForUid(type, null, start, end, uid)
            var total = 0L
            val bucket = NetworkStatsManager.Bucket()
            while (stats.hasNextBucket()) {
                if (!stats.getNextBucket(bucket)) break
                total += bucket.rxBytes + bucket.txBytes
            }
            stats.close()
            total
        } catch (_: Exception) { null }
    }

    fun formatBytes(bytes: Long?): String = when {
        bytes == null -> "Unavailable"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    }
}
