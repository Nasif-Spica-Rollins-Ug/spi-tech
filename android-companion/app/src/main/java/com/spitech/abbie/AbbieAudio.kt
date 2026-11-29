package com.spitech.abbie

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech

/** Shared loudness policy for every Abbie speech path. */
internal object AbbieAudio {
    const val PREFS = "MainActivity_preferences"
    const val VOICE_VOLUME = "abbie_voice_volume"
    const val NOTIFICATION_VOLUME = "abbie_notification_volume"
    const val BOOT_WELCOME_ENABLED = "boot_welcome_enabled"

    fun attributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun volumeBundle(context: Context, notification: Boolean = false): Bundle {
        val key = if (notification) NOTIFICATION_VOLUME else VOICE_VOLUME
        val percent = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(key, 200).coerceIn(0, 300)
        return Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (percent / 100f).coerceAtMost(3f))
        }
    }

    /**
     * TTS uses the accessibility-assistance usage. Raise that stream to its
     * device maximum; the per-feature slider remains the independent speech gain.
     * Android/OEM policy can still limit protected call/alarm audio.
     */
    fun applyMaximumSpeechStream(context: Context) {
        try {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val stream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                AudioManager.STREAM_ACCESSIBILITY else AudioManager.STREAM_MUSIC
            val maximum = manager.getStreamMaxVolume(stream)
            if (maximum > 0 && manager.getStreamVolume(stream) < maximum) {
                manager.setStreamVolume(stream, maximum, 0)
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }
}
