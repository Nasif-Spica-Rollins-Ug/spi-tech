package com.spitech.abbie

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Restores explicitly enabled background features after Android finishes booting.
 * It does not enable microphone listening unless the user previously enabled it.
 */
class AbbieBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences("MainActivity_preferences", Context.MODE_PRIVATE)
        if (prefs.getBoolean("wake_word_enabled", false) &&
            context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            val voice = Intent(context, WakeWordService::class.java).setAction(WakeWordService.ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(voice) else context.startService(voice)
        }
        val deviceId = prefs.getString("paired_device_id", null)
            ?: context.getSharedPreferences("abbie_device_gateway", Context.MODE_PRIVATE).getString("paired_device_id", null)
        if (!deviceId.isNullOrBlank()) {
            val remote = Intent(context, RemoteCommandService::class.java).setAction(RemoteCommandService.ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(remote) else context.startService(remote)
        }
    }
}
