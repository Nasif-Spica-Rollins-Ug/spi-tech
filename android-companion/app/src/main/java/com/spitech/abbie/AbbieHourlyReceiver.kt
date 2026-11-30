package com.spitech.abbie

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object AbbieHourlyScheduler {
    const val ACTION_HOURLY_AURA = "com.spitech.abbie.ACTION_HOURLY_AURA"
    private const val REQUEST_CODE = 7409
    private const val PREFS = "MainActivity_preferences"
    private const val ENABLED = "hourly_aura_enabled"

    fun scheduleNext(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, AbbieHourlyReceiver::class.java).setAction(ACTION_HOURLY_AURA)
        val pending = PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (!context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ENABLED, true)) {
            alarm.cancel(pending)
            return
        }
        val nextHour = Calendar.getInstance().apply {
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.HOUR_OF_DAY, 1)
        }.timeInMillis
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextHour, pending)
    }

    fun cancel(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, AbbieHourlyReceiver::class.java).setAction(ACTION_HOURLY_AURA)
        val pending = PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarm.cancel(pending)
        pending.cancel()
    }
}

class AbbieHourlyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != AbbieHourlyScheduler.ACTION_HOURLY_AURA) return
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("MainActivity_preferences", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("hourly_aura_enabled", true)) return

        AbbieHourlyScheduler.scheduleNext(app)
        val now = Calendar.getInstance()
        val hourKey = SimpleDateFormat("yyyyMMddHH", Locale.getDefault()).format(Date())
        if (prefs.getString("hourly_aura_last_delivered", null) == hourKey) return
        prefs.edit().putString("hourly_aura_last_delivered", hourKey).apply()

        val greeting = AbbieHourlyComposer.create(app, now)
        val personalised = AbbieAnnouncementVoice.compose(app, greeting, "hourly_greeting")
        speak(app, personalised, hourKey)
    }

    private fun speak(context: Context, message: String, hourKey: String) {
        val pending = goAsync()
        val finished = AtomicBoolean(false)
        var tts: TextToSpeech? = null
        var audioManager: AudioManager? = null
        var focusRequest: AudioFocusRequest? = null
        var restoreDnd: (() -> Unit)? = null

        fun finish() {
            if (!finished.compareAndSet(false, true)) return
            try { focusRequest?.let { request -> audioManager?.abandonAudioFocusRequest(request) } } catch (_: Exception) { }
            try { restoreDnd?.invoke() } catch (_: Exception) { }
            try { tts?.shutdown() } catch (_: Exception) { }
            pending.finish()
        }

        try {
            audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val attrs = AbbieAudio.attributes()
            AbbieAudio.applyMaximumSpeechStream(context)
            restoreDnd = AbbieAudio.temporarilyOverrideDoNotDisturb(context)
            AbbieAudio.playCue("hourly_greeting")
            val manager = audioManager
            if (manager != null) {
                focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener { }
                    .build()
                if (manager.requestAudioFocus(focusRequest!!) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    finish()
                    return
                }
            }

            tts = TextToSpeech(context) { status ->
                if (status != TextToSpeech.SUCCESS) {
                    finish()
                    return@TextToSpeech
                }
                try {
                    val engine = tts ?: run { finish(); return@TextToSpeech }
                    engine.setLanguage(Locale.getDefault())
                    engine.setAudioAttributes(attrs)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { finish() }
                        @Deprecated("Deprecated in Java")
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { finish() }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?, errorCode: Int) { finish() }
                        @Deprecated("Deprecated in Java")
                        override fun onStop(utteranceId: String?, interrupted: Boolean) { finish() }
                    })
                    val result = engine.speak(
                        normalizeAbbieSpeech(message),
                        TextToSpeech.QUEUE_FLUSH,
                        AbbieAudio.volumeBundle(context),
                        "abbie_hour_$hourKey"
                    )
                    if (result == TextToSpeech.ERROR) finish()
                } catch (_: Throwable) {
                    finish()
                }
            }
        } catch (_: Throwable) {
            finish()
        }
    }
}
