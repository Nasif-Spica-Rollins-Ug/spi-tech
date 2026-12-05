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
            .getInt(key, 100).coerceIn(0, 150)
        return android.os.Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (percent / 100f).coerceAtMost(1.5f))
        }
    }

    /** Request transient focus so other players duck only while Abbie speaks. */
    data class SpeechFocus(val manager: AudioManager, val request: android.media.AudioFocusRequest)

    fun requestDuckingFocus(context: Context): SpeechFocus? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return null
        return try {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val request = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes())
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener { }
                .build()
            if (manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) SpeechFocus(manager, request) else null
        } catch (_: Exception) { null }
    }

    fun abandonDuckingFocus(focus: SpeechFocus?) {
        try { focus?.manager?.abandonAudioFocusRequest(focus.request) } catch (_: Exception) { }
    }

    /** A quiet clock-like tick for each observed battery percentage point. */
    fun playBatteryTicks(context: Context, charging: Boolean, count: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("battery_percent_tick_enabled", true)) return
        val volume = prefs.getInt("battery_tick_volume", 24).coerceIn(0, 100)
        val ticks = count.coerceIn(0, 3)
        if (volume == 0 || ticks == 0) return
        try {
            val generator = ToneGenerator(AudioManager.STREAM_ACCESSIBILITY, volume)
            val tone = if (charging) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP
            val handler = Handler(Looper.getMainLooper())
            repeat(ticks) { index ->
                handler.postDelayed({ try { generator.startTone(tone, 55) } catch (_: Exception) { } }, index * 95L)
            }
            handler.postDelayed({ try { generator.release() } catch (_: Exception) { } }, ticks * 95L + 100L)
        } catch (_: Exception) {
            // The spoken milestone remains available if the device cannot play a short tick.
        }
    }

    /** A short event cue follows the same independent voice/notification volume policy. */
    fun playCue(context: Context, category: String, notification: Boolean = true) {
        val key = if (notification) NOTIFICATION_VOLUME else VOICE_VOLUME
        val percent = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(key, 100).coerceIn(0, 150)
        val volume = (percent * 65 / 100).coerceIn(0, 100)
        if (volume == 0) return
        val tone = when {
            category == "charger_unplugged" -> ToneGenerator.TONE_PROP_NACK
            category == "charger_plugged" -> ToneGenerator.TONE_PROP_ACK
            category.contains("critical") || category.contains("health") -> ToneGenerator.TONE_SUP_ERROR
            category.contains("call") || category.contains("alarm") -> ToneGenerator.TONE_SUP_RINGTONE
            category.contains("charger") || category.contains("charge") || category.contains("full") -> ToneGenerator.TONE_PROP_ACK
            category.contains("network") || category.contains("wifi") || category.contains("bluetooth") -> ToneGenerator.TONE_PROP_BEEP
            category.contains("flashlight") -> ToneGenerator.TONE_PROP_PROMPT
            category.contains("message") || category.contains("email") || category.contains("social") -> ToneGenerator.TONE_PROP_BEEP2
            else -> ToneGenerator.TONE_PROP_BEEP2
        }
        try {
            val generator = ToneGenerator(AudioManager.STREAM_ACCESSIBILITY, volume)
            generator.startTone(tone, 150)
            Handler(Looper.getMainLooper()).postDelayed({ generator.release() }, 220L)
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

    /** Legacy compatibility only: never alter the user's accessibility or media volume. */
    @Deprecated("Use transient ducking audio focus instead")
    fun applyMaximumSpeechStream(context: Context) = Unit
}
