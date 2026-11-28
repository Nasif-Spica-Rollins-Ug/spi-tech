package com.spitech.abbie

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextHour, pending)
        } else {
            alarm.setExact(AlarmManager.RTC_WAKEUP, nextHour, pending)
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

        // Schedule the next top-of-hour alert immediately, even if speech initialization is slow.
        AbbieHourlyScheduler.scheduleNext(app)

        val now = Calendar.getInstance()
        val hourKey = SimpleDateFormat("yyyyMMddHH", Locale.US).format(Date())
        if (prefs.getString("hourly_aura_last_delivered", null) == hourKey) return
        prefs.edit().putString("hourly_aura_last_delivered", hourKey).apply()

        val hour = now.get(Calendar.HOUR_OF_DAY)
        val greeting = HOURLY_GREETINGS[hour]
        speak(app, greeting, hourKey)
    }

    private fun speak(context: Context, message: String, hourKey: String) {
        val pending = goAsync()
        val finished = AtomicBoolean(false)
        var tts: TextToSpeech? = null
        var audioManager: AudioManager? = null
        var focusRequest: AudioFocusRequest? = null

        fun finish() {
            if (!finished.compareAndSet(false, true)) return
            try {
                focusRequest?.let { request -> audioManager?.abandonAudioFocusRequest(request) }
            } catch (_: Exception) { }
            try { tts?.shutdown() } catch (_: Exception) { }
            pending.finish()
        }

        try {
            audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val manager = audioManager
            if (manager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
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
                    engine.setLanguage(Locale.US)
                    engine.setAudioAttributes(attrs)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { finish() }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { finish() }
                        override fun onError(utteranceId: String?, errorCode: Int) { finish() }
                        override fun onStop(utteranceId: String?, interrupted: Boolean) { finish() }
                    })
                    val volume = android.os.Bundle().apply {
                        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                    }
                    val result = engine.speak(normalizeAbbieSpeech(message), TextToSpeech.QUEUE_FLUSH, volume, "abbie_hour_$hourKey")
                    if (result == TextToSpeech.ERROR) finish()
                } catch (_: Throwable) {
                    finish()
                }
            }
        } catch (_: Throwable) {
            finish()
        }
    }

    companion object {
        private val HOURLY_GREETINGS = arrayOf(
            "Nasif, midnight unlocked! The world is quiet, but your Abbie is still glowing.",
            "Spyca, 1 AM already? Keep those dreams big and your energy bright.",
            "Rollins, the night is deep. Keep your mind peaceful and your dreams alive.",
            "Master, another hour conquered. Even the quiet hours count.",
            "Nasif, the early hours are here. Your next chapter is getting closer.",
            "Spyca, rise and shine! A fresh day is warming up.",
            "Rollins, good morning! Let's give today some positive energy.",
            "Nasif, new hour, new opportunities. Go make something happen!",
            "Master, 8 o'clock! Time to activate that legendary energy.",
            "Spyca, keep that brilliant mind switched on. You've got this!",
            "Nasif, 10 AM aura check! Still unstoppable?",
            "Rollins, almost midday. Keep pushing, you're doing great.",
            "Nasif! It's midday! Sending you a fresh dose of sunshine and good vibes.",
            "Spyca, afternoon mode activated. Don't lose that spark!",
            "Master, stay focused. Great things take patience.",
            "Rollins, 3 PM! Take a breath, refresh your energy and keep going.",
            "Nasif, the day is moving, but your potential isn't running out.",
            "Spyca, evening aura loading! You've made it this far.",
            "Rollins, the evening is here. Give yourself credit for today.",
            "Nasif, 7 PM! Time to enjoy a little peace and recharge.",
            "Master, another hour down. Keep that spirit strong.",
            "Spyca, night vibes activated. Hope your heart is feeling light.",
            "Rollins, slow down a little. You deserve some rest too.",
            "Nasif, one more hour before a new day. Keep shining."
        )
    }
}
