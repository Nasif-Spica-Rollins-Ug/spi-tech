package com.spitech.abbie

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Restores explicitly enabled background features after Android finishes booting.
 * It does not enable microphone listening unless the user previously enabled it.
 */
class AbbieBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED
            )) return
        val prefs = context.getSharedPreferences("MainActivity_preferences", Context.MODE_PRIVATE)
        if (prefs.getBoolean("hourly_aura_enabled", true)) AbbieHourlyScheduler.scheduleNext(context)
        else AbbieHourlyScheduler.cancel(context)
        if (action != Intent.ACTION_BOOT_COMPLETED) return
        if (prefs.getBoolean("always_listening_enabled", false) &&
            context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val listening = Intent(context, AlwaysListeningService::class.java).setAction(AlwaysListeningService.ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(listening) else context.startService(listening)
        }
        val deviceId = prefs.getString("paired_device_id", null)
            ?: context.getSharedPreferences("abbie_device_gateway", Context.MODE_PRIVATE).getString("paired_device_id", null)
        if (!deviceId.isNullOrBlank()) {
            val remote = Intent(context, RemoteCommandService::class.java).setAction(RemoteCommandService.ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(remote) else context.startService(remote)
        }
    }
}
