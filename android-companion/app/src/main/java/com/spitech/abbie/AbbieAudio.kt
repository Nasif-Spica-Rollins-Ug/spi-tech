package com.spitech.abbie

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

/** Offline nonverbal event cues use Android's notification audio stream. No TTS service or microphone is used. */
internal object AbbieAudio {
    const val PREFS = "MainActivity_preferences"
    const val VOICE_VOLUME = "abbie_voice_volume"
    const val NOTIFICATION_VOLUME = "abbie_notification_volume"
    const val BOOT_WELCOME_ENABLED = "boot_welcome_enabled"

    fun attributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun playBatteryTicks(context: Context, charging: Boolean, count: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("battery_percent_tick_enabled", true)) return
        val volume = prefs.getInt("battery_tick_volume", 24).coerceIn(0, 100)
        val ticks = count.coerceIn(0, 3)
        if (volume == 0 || ticks == 0) return
        playTone(volume, if (charging) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, ticks, 70)
    }

    fun playCue(context: Context, category: String, notification: Boolean = true) {
        val key = if (notification) NOTIFICATION_VOLUME else VOICE_VOLUME
        val percent = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(key, 65).coerceIn(0, 100)
        if (percent == 0) return
        val tone = when {
            category.contains("critical") || category.contains("health") -> ToneGenerator.TONE_SUP_ERROR
            category.contains("call") || category.contains("alarm") -> ToneGenerator.TONE_SUP_RINGTONE
            category == "charger_unplugged" -> ToneGenerator.TONE_PROP_NACK
            category.contains("charger") || category.contains("charge") || category.contains("full") -> ToneGenerator.TONE_PROP_ACK
            category.contains("network") || category.contains("wifi") || category.contains("bluetooth") -> ToneGenerator.TONE_PROP_BEEP
            category.contains("flashlight") -> ToneGenerator.TONE_PROP_PROMPT
            category.contains("message") || category.contains("email") || category.contains("social") -> ToneGenerator.TONE_PROP_BEEP2
            else -> ToneGenerator.TONE_PROP_BEEP2
        }
        playTone(percent * 65 / 100, tone, 1, 150)
    }

    private fun playTone(volume: Int, tone: Int, count: Int, durationMs: Int) {
        if (volume <= 0) return
        try {
            val generator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, volume.coerceIn(0, 100))
            val handler = Handler(Looper.getMainLooper())
            repeat(count) { index ->
                handler.postDelayed({ try { generator.startTone(tone, durationMs) } catch (_: Exception) { } }, index * (durationMs + 55L))
            }
            handler.postDelayed({ try { generator.release() } catch (_: Exception) { } }, count * (durationMs + 55L) + 80L)
        } catch (_: Exception) { }
    }

    private var dndLeaseCount = 0
    private var dndPreviousFilter: Int? = null
    private var dndManager: android.app.NotificationManager? = null

    @Synchronized
    fun temporarilyOverrideDoNotDisturb(context: Context): (() -> Unit)? {
        if (!context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean("abbie_dnd_priority_enabled", false)) return null
        val manager = try { context.getSystemService(android.app.NotificationManager::class.java) ?: return null }
        catch (_: Exception) { return null }
        if (!runCatching { manager.isNotificationPolicyAccessGranted }.getOrDefault(false)) return null
        if (dndLeaseCount == 0) {
            val previous = try { manager.currentInterruptionFilter } catch (_: Exception) { return null }
            if (previous == android.app.NotificationManager.INTERRUPTION_FILTER_ALL) return null
            try { manager.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL) }
            catch (_: Exception) { return null }
            dndPreviousFilter = previous
            dndManager = manager
        }
        dndLeaseCount++
        var released = false
        return {
            synchronized(this) {
                if (!released) {
                    released = true
                    dndLeaseCount = (dndLeaseCount - 1).coerceAtLeast(0)
                    if (dndLeaseCount == 0) {
                        val previous = dndPreviousFilter
                        val active = dndManager
                        dndPreviousFilter = null
                        dndManager = null
                        try {
                            if (previous != null && active?.currentInterruptionFilter ==
                                android.app.NotificationManager.INTERRUPTION_FILTER_ALL) active.setInterruptionFilter(previous)
                        } catch (_: Exception) { }
                    }
                }
            }
        }
    }

    @Deprecated("No speech volume is used")
    fun applyMaximumSpeechStream(context: Context) = Unit
}
