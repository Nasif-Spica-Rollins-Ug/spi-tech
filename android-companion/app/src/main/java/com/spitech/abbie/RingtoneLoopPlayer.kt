package com.spitech.abbie

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build

/**
 * Plays the system alarm tone continuously on every supported Android version.
 * Android 8.0–8.1 use MediaPlayer looping; Android 9+ use the platform Ringtone loop API.
 */
class RingtoneLoopPlayer(context: Context) {
    private val appContext = context.applicationContext
    private var ringtone: Ringtone? = null
    private var fallbackPlayer: MediaPlayer? = null

    val isPlaying: Boolean
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ringtone?.isPlaying == true
        } else {
            fallbackPlayer?.isPlaying == true
        }

    fun play(uri: Uri?) {
        stop()
        if (uri == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ringtone = RingtoneManager.getRingtone(appContext, uri)?.apply {
                isLooping = true
                play()
            }
        } else {
            fallbackPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(appContext, uri)
                isLooping = true
                prepare()
                start()
            }
        }
    }

    fun stop() {
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
        try {
            fallbackPlayer?.stop()
        } catch (_: Exception) {
        }
        fallbackPlayer?.release()
        fallbackPlayer = null
    }
}
