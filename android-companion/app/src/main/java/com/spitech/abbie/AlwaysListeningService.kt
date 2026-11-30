package com.spitech.abbie

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.IntentFilter
import android.media.Ringtone
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Screen-off listener using Android's speech service, without bundling a large model. */
class AlwaysListeningService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var speechOutput: TextToSpeech? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var active = false
    private var listening = false
    private var consecutiveServiceFailures = 0
    private var pausedForSpeechFailure = false
    private var listeningStatus = "Speak to Abbie"
    private val restartListening = Runnable { startListening() }
    private val renewWakeLock = object : Runnable {
        override fun run() {
            if (!active) return
            try {
                if (wakeLock?.isHeld != true) {
                    val power = getSystemService(POWER_SERVICE) as PowerManager
                    wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:AbbieVoice").apply {
                        setReferenceCounted(false)
                        acquire(10 * 60 * 1000L)
                    }
                } else wakeLock?.acquire(10 * 60 * 1000L)
            } catch (_: Exception) { }
            handler.postDelayed(this, 9 * 60 * 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        speechOutput = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                speechOutput?.language = Locale.getDefault()
                speechOutput?.setAudioAttributes(AbbieAudio.attributes())
                speechOutput?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { }
                    override fun onDone(utteranceId: String?) { resumeAfterSpeech() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { resumeAfterSpeech() }
                })
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences(AbbieAudio.PREFS, MODE_PRIVATE).edit().putBoolean("always_listening_enabled", false).apply()
            active = false
            handler.removeCallbacksAndMessages(null)
            stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!active) {
            active = true
            pausedForSpeechFailure = false
            consecutiveServiceFailures = 0
            startForeground(NOTIFICATION_ID, buildNotification())
            renewWakeLock.run()
            createRecognizer()
            startListening()
        }
        return START_STICKY
    }

    private fun createNotificationChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Abbie hands-free voice", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, AlwaysListeningService::class.java).setAction(ACTION_STOP)
        val stop = PendingIntent.getService(this, 701, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 702,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, CHANNEL_ID)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(if (pausedForSpeechFailure) "Abbie listening is paused" else "Abbie is listening")
            .setContentText(if (pausedForSpeechFailure) "Tap to open Abbie and restart hands-free listening." else listeningStatus)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "X  Dismiss", stop).build())
            .build()
    }

    private fun updateListeningStatus(message: String) {
        listeningStatus = message
        if (!active) return
        try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, buildNotification()) } catch (_: Exception) { }
    }

    private fun createRecognizer() {
        if (!active || pausedForSpeechFailure || recognizer != null) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            handleSpeechServiceFailure()
            return
        }
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { updateListeningStatus("Speak to Abbie. I'm ready.") }
                    override fun onBeginningOfSpeech() { updateListeningStatus("I'm listening…") }
                    override fun onRmsChanged(rmsdB: Float) { }
                    override fun onBufferReceived(buffer: ByteArray?) { }
                    override fun onEndOfSpeech() { updateListeningStatus("I heard you. Processing…") }
                    override fun onError(error: Int) {
                        listening = false
                        releaseRecognizer()
                        if (!active || pausedForSpeechFailure) return
                        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            updateListeningStatus("I can't hear you clearly. Try speaking again.")
                            consecutiveServiceFailures = 0
                            scheduleListening(1800L)
                        } else {
                            handleSpeechServiceFailure(error)
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        listening = false
                        consecutiveServiceFailures = 0
                        releaseRecognizer()
                        val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        updateListeningStatus(if (phrase.isBlank()) "I couldn't hear any words. Try again." else "I heard you. Processing…")
                        handleRecognizedPhrase(phrase)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (partial.isNotBlank()) updateListeningStatus("I'm listening: " + partial.take(90))
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) { }
                })
            }
        } catch (_: Exception) {
            releaseRecognizer()
            handleSpeechServiceFailure()
        }
    }

    private fun releaseRecognizer() {
        val old = recognizer
        recognizer = null
        try { old?.cancel() } catch (_: Exception) { }
        try { old?.destroy() } catch (_: Exception) { }
    }

    private fun handleSpeechServiceFailure(error: Int? = null) {
        if (!active || pausedForSpeechFailure) return
        consecutiveServiceFailures++
        updateListeningStatus("Speech recognition interrupted. Trying again…")
        listening = false
        releaseRecognizer()
        if (consecutiveServiceFailures >= MAX_SERVICE_FAILURES) {
            pausedForSpeechFailure = true
            listeningStatus = "Listening paused. Open Abbie to restart."
            handler.removeCallbacks(restartListening)
            try {
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                    .notify(NOTIFICATION_ID, buildNotification())
            } catch (_: Exception) { }
            return
        }
        val delay = when (consecutiveServiceFailures) {
            1 -> 5000L
            2 -> 10000L
            3 -> 20000L
            4 -> 40000L
            else -> 60000L
        }
        scheduleListening(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) maxOf(delay, 10000L) else delay)
    }

    private fun startListening() {
        if (!active || listening || pausedForSpeechFailure) return
        if (recognizer == null) createRecognizer()
        val engine = recognizer ?: return
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            listening = true
            engine.startListening(request)
        } catch (_: Exception) {
            listening = false
            handleSpeechServiceFailure()
        }
    }

    private fun scheduleListening(delayMs: Long) {
        if (!active || pausedForSpeechFailure) return
        handler.removeCallbacks(restartListening)
        handler.postDelayed(restartListening, delayMs)
    }

    private fun handleRecognizedPhrase(raw: String) {
        val spoken = raw.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        val command = when {
            spoken.startsWith("hey abbie ") -> spoken.removePrefix("hey abbie ").trim()
            spoken == "hey abbie" -> ""
            spoken.startsWith("abbie ") -> spoken.removePrefix("abbie ").trim()
            spoken == "abbie" -> ""
            else -> { scheduleListening(350L); return }
        }
        reply(if (command.isBlank()) "I'm here. What do you need?" else executeVoiceCommand(command))
    }

    private fun executeVoiceCommand(command: String): String {
        return try {
            when {
                command.contains("where is my phone") || command.contains("where s my phone") ||
                    command.contains("find my phone") || command.contains("ring my phone") ||
                    command.contains("locate my phone") || command == "phone" -> {
                    startPhoneFinder()
                    "I'm right here. Your phone is ringing."
                }
                command == "stop" || command.contains("stop ringing") || command.contains("i found it") || command.contains("quiet") -> {
                    stopPhoneFinder()
                    "Okay, I've stopped the phone finder."
                }
                command.contains("flashlight on") || command.contains("torch on") || command.contains("turn on the light") ->
                    PhoneActionExecutor.execute(this, "flashlight_on").second
                command.contains("flashlight off") || command.contains("torch off") || command.contains("turn off the light") ->
                    PhoneActionExecutor.execute(this, "flashlight_off").second
                command.contains("lock my phone") || command == "lock phone" || command == "lock" ->
                    if (LockScreenAccessibilityService.lockNow()) "Phone locked." else "I need Abbie's Accessibility permission to lock the phone."
                command.contains("battery") -> {
                    val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                    if (level >= 0 && scale > 0) "Battery is at ${(level * 100 / scale).coerceIn(0, 100)} percent."
                    else "I can't read the battery level right now."
                }
                command == "time" || command.contains("what time") -> "It's " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()) + "."
                command == "date" || command.contains("what is the date") || command.contains("what day") ->
                    SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date())
                command.contains("volume up") || command.contains("increase volume") -> {
                    (getSystemService(AUDIO_SERVICE) as AudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                    "Volume increased."
                }
                command.contains("volume down") || command.contains("decrease volume") -> {
                    (getSystemService(AUDIO_SERVICE) as AudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
                    "Volume decreased."
                }
                command.contains("unmute") -> {
                    (getSystemService(AUDIO_SERVICE) as AudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                    "Media sound restored."
                }
                command.contains("mute") -> {
                    (getSystemService(AUDIO_SERVICE) as AudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                    "Media muted."
                }
                else -> "I heard you, but that phone action isn't available hands-free yet."
            }
        } catch (error: Exception) {
            "I couldn't complete that action: ${error.message ?: "Android restriction"}."
        }
    }

    private fun startPhoneFinder() {
        if (ringtone?.isPlaying != true) {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
                setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
                play()
            }
        }
        vibrator = getSystemService(Vibrator::class.java)
        if (vibrator?.hasVibrator() == true) {
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 300), 0))
        }
    }

    private fun stopPhoneFinder() {
        try { ringtone?.stop() } catch (_: Exception) { }
        ringtone = null
        try { vibrator?.cancel() } catch (_: Exception) { }
    }

    private fun reply(message: String) {
        val engine = speechOutput
        if (engine == null) { scheduleListening(5000L); return }
        try {
            AbbieAudio.applyMaximumSpeechStream(this)
            val result = engine.speak(normalizeAbbieSpeech(message), TextToSpeech.QUEUE_FLUSH, AbbieAudio.volumeBundle(this), "abbie_handsfree_reply")
            if (result == TextToSpeech.ERROR) scheduleListening(5000L)
        } catch (_: Exception) { scheduleListening(5000L) }
    }

    private fun resumeAfterSpeech() { if (active && !pausedForSpeechFailure) scheduleListening(1200L) }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        releaseRecognizer()
        try { ringtone?.stop() } catch (_: Exception) { }
        try { vibrator?.cancel() } catch (_: Exception) { }
        try { wakeLock?.release() } catch (_: Exception) { }
        wakeLock = null
        speechOutput?.shutdown()
        speechOutput = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.spitech.abbie.action.START_ALWAYS_LISTENING"
        const val ACTION_STOP = "com.spitech.abbie.action.STOP_ALWAYS_LISTENING"
        private const val CHANNEL_ID = "abbie_always_listening"
        private const val NOTIFICATION_ID = 2411
        private const val MAX_SERVICE_FAILURES = 6
    }
}
