package com.spitech.abbie

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.text.TextUtils

/**
 * Central inventory of Android capabilities. This is deliberately a capability
 * map, not a request-everything permission grabber: each feature is enabled only
 * when its Android permission/role is actually required and the owner chooses it.
 */
object CapabilityRegistry {
    enum class State { GRANTED, NEEDS_PERMISSION, SETTINGS_REQUIRED, NOT_IMPLEMENTED }

    data class Capability(
        val id: String,
        val title: String,
        val description: String,
        val state: State,
        val actionLabel: String,
        val intent: Intent? = null,
        val permission: String? = null
    )

    fun snapshot(context: Context): List<Capability> {
        fun runtime(id: String, title: String, description: String, permission: String) =
            Capability(
                id, title, description,
                if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) State.GRANTED else State.NEEDS_PERMISSION,
                "Allow", permission = permission
            )

        fun special(id: String, title: String, description: String, granted: Boolean, label: String, intent: Intent) =
            Capability(id, title, description, if (granted) State.GRANTED else State.SETTINGS_REQUIRED, label, intent)

        val notificationAccess = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?.let { it.split(":").any { item -> item.contains(context.packageName) } } == true
        val accessibilityAccess = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.let { it.split(":").any { item -> item.contains(context.packageName) } } == true
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val usageAllowed = appOps.checkOpNoThrow("android:get_usage_stats", Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
        val overlayAllowed = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)
        val batteryExempt = Build.VERSION.SDK_INT < 23 ||
            (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(context.packageName)

        return listOf(
            runtime("microphone", "Microphone", "Voice input and hands-free listening. Android will show microphone use.", Manifest.permission.RECORD_AUDIO),
            runtime("location", "Location", "Use your location for location-aware commands and services when you choose.", Manifest.permission.ACCESS_FINE_LOCATION),
            runtime("contacts", "Contacts", "Look up people in your contacts when you ask Abbie to.", Manifest.permission.READ_CONTACTS),
            runtime("camera", "Camera", "Use the camera for features you request.", Manifest.permission.CAMERA),
            special("notifications", "Notification access", "Allow Abbie to announce app names and notification types without reading message previews.", notificationAccess, "Open settings", Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)),
            special("accessibility", "Accessibility", "Optional: enables Abbie's explicitly requested lock-screen workflow. It does not bypass your PIN, password or biometrics.", accessibilityAccess, "Open settings", Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
            special("usage", "App usage & data statistics", "Read Android's bucketed per-app network totals and usage information. This is not packet-level live monitoring.", usageAllowed, "Open settings", Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)),
            special("overlay", "Display over other apps", "Show Abbie's floating controls when requested.", overlayAllowed, "Open settings", Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))),
            special("battery", "Background operation", "Battery optimization may affect background availability; Android may still stop services.", batteryExempt, "Open settings", Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))),
            Capability("device_admin", "Device administrator", "Not enabled: requires a dedicated admin receiver and a clearly defined management policy.", State.NOT_IMPLEMENTED, "Not available yet"),
            Capability("device_owner", "Device owner management", "Provisioning is a special device setup process; an ordinary app cannot grant itself device-owner status.", State.NOT_IMPLEMENTED, "Not available"),
            Capability("root", "Root / system privileges", "Not available to an ordinary Android app. Abbie will not bypass Android security.", State.NOT_IMPLEMENTED, "Not available")
        )
    }
}
