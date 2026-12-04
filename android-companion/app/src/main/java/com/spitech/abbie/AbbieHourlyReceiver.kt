package com.spitech.abbie

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import android.os.Build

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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextHour, pending)
        } else {
            // Keep the hourly greeting alive even if exact-alarm access has not been granted.
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextHour, pending)
        }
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
        val hourKey = java.text.SimpleDateFormat("yyyyMMddHH", java.util.Locale.getDefault()).format(java.util.Date())
        if (prefs.getString("hourly_aura_last_delivered", null) == hourKey) return
        prefs.edit().putString("hourly_aura_last_delivered", hourKey).apply()

        // Hourly updates are spoken by Abbie, not delivered as a generic notification.
        // Keep the receiver alive until TextToSpeech finishes, then release audio focus.
        val pending = goAsync()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val finished = AtomicBoolean(false)
        var engine: TextToSpeech? = null
        val focus = AbbieAudio.requestDuckingFocus(app)
        fun finish() {
            if (!finished.compareAndSet(false, true)) return
            handler.removeCallbacksAndMessages(null)
            AbbieAudio.abandonDuckingFocus(focus)
            try { engine?.stop(); engine?.shutdown() } catch (_: Exception) { }
            pending.finish()
        }
        handler.postDelayed({ finish() }, 25_000L)
        try {
            engine = TextToSpeech(app) { result ->
                if (finished.get()) return@TextToSpeech
                if (result != TextToSpeech.SUCCESS) {
                    finish()
                    return@TextToSpeech
                }
                try {
                    val tts = engine ?: run { finish(); return@TextToSpeech }
                    tts.setLanguage(Locale.getDefault())
                    val savedVoice = app.getSharedPreferences("MainActivity_preferences", Context.MODE_PRIVATE)
                        .getString("abbie_tts_voice_name", null)
                    tts.voices?.firstOrNull { it.name == savedVoice }?.let { tts.voice = it }
                    tts.setAudioAttributes(AbbieAudio.attributes())
                    tts.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { finish() }
                        @Deprecated("Deprecated by Android")
                        override fun onError(utteranceId: String?) { finish() }
                        override fun onError(utteranceId: String?, errorCode: Int) { finish() }
                    })
                    AbbieAudio.playCue("hourly_greeting")
                    val greeting = AbbieHourlyComposer.create(app)
                    val spoken = AbbieAnnouncementVoice.compose(app, greeting, "hourly_greeting")
                    val status = tts.speak(
                        spoken,
                        TextToSpeech.QUEUE_FLUSH,
                        AbbieAudio.volumeBundle(app, notification = true),
                        "abbie_hourly_greeting"
                    )
                    if (status == TextToSpeech.ERROR) finish()
                } catch (_: Exception) { finish() }
            }
        } catch (_: Exception) { finish() }
    }
}
