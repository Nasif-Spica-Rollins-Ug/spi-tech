package com.spitech.abbie

import android.app.Activity
import android.app.KeyguardManager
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

/** Stable legacy radio-type values retained for older cellular networks. */
private object LegacyNetworkType {
    const val CDMA = 4
    const val EVDO_0 = 5
    const val EVDO_A = 6
    const val ONE_X_RTT = 7
    const val EVDO_B = 12
    const val EHRPD = 14
}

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
        val chargeCounterMah: Int?,
        val energyWh: Double?,
        val technology: String,
        val powerSource: String,
        val status: String,
        val health: String,
        val thermalStatus: String
    )

    fun requestUnlock(activity: Activity, onResult: (String) -> Unit) {
        val manager = activity.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!manager.isKeyguardLocked) {
            onResult("The phone is already unlocked.")
            return
        }
        manager.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = onResult("Phone unlocked using the phone's normal security settings.")
            override fun onDismissCancelled() = onResult("Unlock cancelled. Your PIN, password or biometrics remain in control.")
            override fun onDismissError() = onResult("Android could not dismiss the lock screen. Unlock normally.")
        })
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
        val chargeCounter = try { batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) } catch (_: Exception) { Int.MIN_VALUE }
        val energyCounter = try { batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER) } catch (_: Exception) { Long.MIN_VALUE }
        val powerWatts = if (charging && usableCurrent != null && voltage > 0)
            kotlin.math.abs(usableCurrent.toLong()) * voltage / 1_000_000_000.0 else null
        val powerSource = when (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC adapter"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> if (plugged) "External power" else "Battery"
        }
        val statusLabel = when (state) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            else -> "Unknown"
        }
        return BatterySnapshot(
            percent, charging, plugged, if (temp >= 0) temp / 10.0 else null,
            if (voltage >= 0) voltage else null, usableCurrent, powerWatts,
            if (chargeCounter == Int.MIN_VALUE || chargeCounter < 0) null else chargeCounter / 1000,
            if (energyCounter == Long.MIN_VALUE || energyCounter < 0L) null else energyCounter / 1_000_000_000.0,
            intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() } ?: "Unavailable",
            powerSource, statusLabel, health, thermal
        )
    }

    fun liveNetworkType(context: Context): String {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = connectivity.activeNetwork
        val caps = connectivity.getNetworkCapabilities(active) ?: return "Offline"
        if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi"
        if (!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) return "Connected"
        return try {
            val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as android.telephony.TelephonyManager
            when (telephony.dataNetworkType.toLong()) {
                android.telephony.TelephonyManager.NETWORK_TYPE_LTE.toLong(),
                android.telephony.TelephonyManager.NETWORK_TYPE_IWLAN.toLong() -> "LTE / 4G"
                android.telephony.TelephonyManager.NETWORK_TYPE_NR.toLong() -> "5G"
                android.telephony.TelephonyManager.NETWORK_TYPE_HSPAP.toLong(),
                android.telephony.TelephonyManager.NETWORK_TYPE_HSPA.toLong(),
                android.telephony.TelephonyManager.NETWORK_TYPE_HSUPA.toLong(),
                android.telephony.TelephonyManager.NETWORK_TYPE_HSDPA.toLong(),
                android.telephony.TelephonyManager.NETWORK_TYPE_UMTS.toLong(),
                LegacyNetworkType.EVDO_0.toLong(),
                LegacyNetworkType.EVDO_A.toLong(),
                LegacyNetworkType.EVDO_B.toLong(),
                LegacyNetworkType.EHRPD.toLong() -> "3G"
                android.telephony.TelephonyManager.NETWORK_TYPE_EDGE.toLong(),
                android.telephony.TelephonyManager.NETWORK_TYPE_GPRS.toLong(),
                LegacyNetworkType.CDMA.toLong(),
                LegacyNetworkType.ONE_X_RTT.toLong() -> "2G"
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


}
