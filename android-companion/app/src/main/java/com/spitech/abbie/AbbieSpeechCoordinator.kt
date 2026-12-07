package com.spitech.abbie

import android.content.Context

/**
 * Compatibility bridge for existing event producers.
 * Abbie no longer creates speech, starts Android TTS, or requests speech audio focus.
 * Existing announcements become short local sound effects; notification text remains
 * available in Android's notification shade.
 */
internal object AbbieSpeechCoordinator {
    fun isSpeaking(): Boolean = false
    fun refreshVoiceSettings(context: Context) = Unit

    fun speak(
        context: Context,
        message: String,
        notification: Boolean = false,
        category: String = "general",
        playCue: Boolean = true,
        onStart: (() -> Unit)? = null,
        onComplete: (() -> Unit)? = null
    ) {
        if (notification && !AbbieNotificationQuietHours.isAllowed(context, category)) {
            onComplete?.invoke()
            return
        }
        onStart?.invoke()
        if (playCue) AbbieAudio.playCue(context, category, notification)
        onComplete?.invoke()
    }

    fun enqueueBatteryTicks(context: Context, charging: Boolean, count: Int) {
        if (AbbieNotificationQuietHours.isAllowed(context, "battery_tick")) {
            AbbieAudio.playBatteryTicks(context, charging, count)
        }
    }

    fun stop() = Unit
}
