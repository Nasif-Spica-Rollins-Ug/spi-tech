package com.spitech.abbie

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech

/** Shared loudness policy and event cues for every Abbie speech path. */
internal object AbbieAudio {
    const val PREFS = "MainActivity_preferences"
    const val VOICE_VOLUME = "abbie_voice_volume"
    const val NOTIFICATION_VOLUME = "abbie_notification_volume"
    const val BOOT_WELCOME_ENABLED = "boot_welcome_enabled"

    fun attributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun volumeBundle(context: Context, notification: Boolean = false): android.os.Bundle {
        val key = if (notification) NOTIFICATION_VOLUME else VOICE_VOLUME
        val percent = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(key, 200).coerceIn(0, 500)
        return android.os.Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (percent / 100f).coerceAtMost(5f))
        }
    }

    /** A short, category-specific cue precedes the spoken event. */
    fun playCue(category: String) {
        val tone = when {
            category == "charger_unplugged" -> ToneGenerator.TONE_PROP_NACK
            category == "charger_plugged" -> ToneGenerator.TONE_PROP_ACK
            category.contains("critical") || category.contains("health") -> ToneGenerator.TONE_SUP_ERROR
            category.contains("call") || category.contains("alarm") -> ToneGenerator.TONE_SUP_RINGTONE
            category.contains("charger") || category.contains("charge") || category.contains("full") -> ToneGenerator.TONE_PROP_ACK
            category.contains("network") || category.contains("bluetooth") -> ToneGenerator.TONE_PROP_BEEP
            category.contains("flashlight") -> ToneGenerator.TONE_PROP_PROMPT
            category.contains("message") || category.contains("email") || category.contains("social") -> ToneGenerator.TONE_PROP_BEEP2
            else -> ToneGenerator.TONE_PROP_BEEP2
        }
        try {
            val stream = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                AudioManager.STREAM_ACCESSIBILITY
            } else {
                AudioManager.STREAM_NOTIFICATION
            }
            val generator = ToneGenerator(stream, 100)
            generator.startTone(tone, 190)
            Handler(Looper.getMainLooper()).postDelayed({ generator.release() }, 260L)
        } catch (_: Exception) {
            // TTS remains the primary announcement if an OEM does not expose tone playback.
        }
    }

    /**
     * Temporarily lift Do Not Disturb only after the user enables Abbie priority alerts
     * and grants Android's Notification Policy Access. The previous filter is restored
     * after speech, provided the user or system has not changed it in the meantime.
     */
    private var dndLeaseCount = 0
    private var dndPreviousFilter: Int? = null
    private var dndManager: android.app.NotificationManager? = null

    @Synchronized
    fun temporarilyOverrideDoNotDisturb(context: Context): (() -> Unit)? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M) return null
        if (!context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean("abbie_dnd_priority_enabled", false)) return null

        val manager = try {
            context.getSystemService(android.app.NotificationManager::class.java) ?: return null
        } catch (_: Exception) {
            return null
        }
        val hasAccess = try {
            manager.isNotificationPolicyAccessGranted
        } catch (_: Exception) {
            false
        }
        if (!hasAccess) return null

        if (dndLeaseCount == 0) {
            val previousFilter = try {
                manager.currentInterruptionFilter
            } catch (_: Exception) {
                return null
            }
            if (previousFilter == android.app.NotificationManager.INTERRUPTION_FILTER_ALL) return null
            try {
                manager.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
            } catch (_: Exception) {
                return null
            }
            dndPreviousFilter = previousFilter
            dndManager = manager
        }

        dndLeaseCount++
        var released = false
        val restore: () -> Unit = {
            synchronized(this) {
                if (!released) {
                    released = true
                    dndLeaseCount = (dndLeaseCount - 1).coerceAtLeast(0)
                    if (dndLeaseCount == 0) {
                        val previous = dndPreviousFilter
                        val activeManager = dndManager
                        dndPreviousFilter = null
                        dndManager = null
                        try {
                            if (previous != null && activeManager?.currentInterruptionFilter ==
                                android.app.NotificationManager.INTERRUPTION_FILTER_ALL) {
                                activeManager.setInterruptionFilter(previous)
                            }
                        } catch (_: SecurityException) {
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
        return restore
    }

    /**
     * Request the device's maximum accessibility stream level. Android/OEM policy and
     * speaker hardware remain authoritative; the app's gain request cannot exceed them.
     */
    fun applyMaximumSpeechStream(context: Context) {
        try {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val stream = AudioManager.STREAM_ACCESSIBILITY
            val maximum = manager.getStreamMaxVolume(stream)
            if (maximum > 0 && manager.getStreamVolume(stream) < maximum) {
                manager.setStreamVolume(stream, maximum, 0)
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }
}
