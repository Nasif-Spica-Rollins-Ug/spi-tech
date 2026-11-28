package com.spitech.abbie

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.os.Handler
import android.os.Looper
import java.util.Locale

class WakeWordService : Service(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private var awaitingCommand = false
    private var listeningSession = false
    private var restartPending = false
    private var consecutiveErrors = 0

    private val restartTask = Runnable {
        restartPending = false
        if (active) beginListening()
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) tts?.language = Locale.getDefault()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_START || !active) {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                getSharedPreferences("MainActivity", MODE_PRIVATE).edit().putBoolean("wake_word_enabled", false).apply()
                stopSelf()
                return START_NOT_STICKY
            }
            if (!active) {
                active = true
                getSharedPreferences("MainActivity", MODE_PRIVATE).edit().putBoolean("wake_word_enabled", true).apply()
                startForeground(NOTIFICATION_ID, buildNotification())
                beginListening()
            }
        }
        return START_STICKY
    }

    private fun beginListening() {
        if (!active || listeningSession || restartPending) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("Speech recognition is unavailable on this phone")
            stopSelf()
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(this) }
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                // Android's configured speech provider is used here. This is not
                // guaranteed offline; a local sherpa-onnx engine is not bundled yet.
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            listeningSession = true
            recognizer?.startListening(request)
            updateNotification("Listening · say “Abbie”")
        } catch (_: Exception) {
            listeningSession = false
            releaseRecognizer()
            scheduleRestart(2500L)
        }
    }

    override fun onResults(results: android.os.Bundle?) {
        if (!active) return
        val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        consecutiveErrors = 0
        listeningSession = false
        releaseRecognizer()
        processSpeech(heard)
        scheduleRestart(if (awaitingCommand) 2200L else 1400L)
    }

    override fun onError(error: Int) {
        if (!active) return
        listeningSession = false
        releaseRecognizer()
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            getSharedPreferences("MainActivity", MODE_PRIVATE).edit().putBoolean("wake_word_enabled", false).apply()
            updateNotification("Microphone permission is required")
            stopSelf()
            return
        }
        consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(6)
        val delay = when (error) {
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 5000L
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> 12000L
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 7000L
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 2500L
            else -> (2500L * consecutiveErrors).coerceAtMost(15000L)
        }
        updateNotification("Speech service paused · retrying")
        scheduleRestart(delay)
    }

    override fun onPartialResults(partialResults: android.os.Bundle?) {}
    override fun onReadyForSpeech(params: android.os.Bundle?) { if (active) updateNotification("Listening · say “Abbie”") }
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}

    private fun releaseRecognizer() {
        try { recognizer?.cancel() } catch (_: Exception) {}
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
    }

    private fun processSpeech(raw: String) {
        if (raw.isBlank()) return
        val text = raw.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        val hasWake = Regex("\\b(hey )?abbie\\b").containsMatchIn(text)
        val command = if (hasWake) text.replace(Regex("^.*?\\babbie\\b"), "").trim() else text
        if (awaitingCommand && !hasWake) {
            awaitingCommand = false
            runCommand(command)
        } else if (hasWake && command.isNotBlank()) {
            awaitingCommand = false
            runCommand(command)
        } else if (hasWake) {
            awaitingCommand = true
            speak("I'm listening.")
        }
    }

    private fun runCommand(command: String) {
        when {
            command.contains("where is my phone") || command.contains("find my phone") ||
                command.contains("ring my phone") || command == "phone" || command.contains("where's my phone") -> {
                startPhoneFinder()
                speak("I'm right here. Your phone is ringing.")
            }
            command == "stop" || command.contains("stop ringing") || command.contains("i found it") ||
                command.contains("quiet") || command.contains("be quiet") -> {
                stopPhoneFinder()
                speak("Okay, I've stopped.")
            }
            (command.contains("lock phone") || command.contains("lock my phone") || command.contains("lock the phone") || command == "lock" || command.contains("lock the screen")) && !command.contains("unlock") -> {
                val locked = LockScreenAccessibilityService.lockNow()
                if (locked) speak("Phone locked.")
                else speak("I couldn't lock it. Please enable Abbie's Accessibility service in Android settings first.")
            }
            command.contains("unlock phone") || command.contains("unlock my phone") || command == "unlock" -> {
                when {
                    !LockCredentialStore.hasCredential(this) ->
                        speak("I need you to save your phone PIN or password in Abbie first.")
                    !LockCredentialStore.isAccessibilityEnabled(this) ->
                        speak("Please enable Abbie's lock-screen Accessibility service first.")
                    else -> {
                        LockCredentialStore.requestUnlock(this)
                        val power = getSystemService(POWER_SERVICE) as PowerManager
                        try {
                            val wakeLock = power.newWakeLock(
                                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                                "Abbie:OneShotUnlock"
                            )
                            wakeLock.acquire(5000L)
                            speak("I'll try to unlock your phone now.")
                        } catch (_: Exception) {
                            speak("I prepared the unlock request, but Android would not wake the screen. Please wake it manually.")
                        }
                    }
                }
            }
            command.contains("volume up") || command.contains("increase volume") || command.contains("turn it up") -> {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_RAISE, android.media.AudioManager.FLAG_SHOW_UI)
                speak("Volume up.")
            }
            command.contains("volume down") || command.contains("lower volume") || command.contains("turn it down") -> {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_LOWER, android.media.AudioManager.FLAG_SHOW_UI)
                speak("Volume down.")
            }
            command.contains("unmute") || command.contains("restore sound") -> {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_UNMUTE, android.media.AudioManager.FLAG_SHOW_UI)
                speak("Sound restored.")
            }
            command.contains("mute") -> {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_MUTE, android.media.AudioManager.FLAG_SHOW_UI)
                speak("Muted.")
            }
            command.contains("open settings") || command == "settings" -> {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                speak("Opening settings.")
            }
            command.contains("open music") || command == "music" -> {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                speak("Opening music.")
            }
            else -> speak("I didn't recognize that command. Try find my phone, stop, volume up or down, mute, open settings, or open music.")
        }
    }

    private fun startPhoneFinder() {
        try {
            if (ringtone?.isPlaying != true) {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ringtone = RingtoneManager.getRingtone(this, uri)?.apply { isLooping = true; play() }
            }
            vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
            if (vibrator?.hasVibrator() == true) vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 350), 0))
        } catch (_: Exception) {}
    }

    private fun stopPhoneFinder() {
        try { ringtone?.stop() } catch (_: Exception) {}
        ringtone = null
        try { vibrator?.cancel() } catch (_: Exception) {}
    }

    private fun speak(message: String) {
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "abbie_handsfree_reply")
    }

    private fun scheduleRestart(delay: Long) {
        if (!active || restartPending) return
        restartPending = true
        handler.removeCallbacks(restartTask)
        handler.postDelayed(restartTask, delay)
    }

    private fun updateNotification(message: String) {
        if (!active) return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun buildNotification(status: String = "Say “Abbie” to start"): Notification {
        val stopIntent = Intent(this, WakeWordService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val content = launch?.let { PendingIntent.getActivity(this, 2, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Abbie is listening")
            .setContentText(status)
            .setOngoing(true)
            .setContentIntent(content)
            .addAction(android.R.drawable.ic_media_pause, "Stop listening", pending)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Abbie hands-free listening", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        active = false
        listeningSession = false
        restartPending = false
        getSharedPreferences("MainActivity", MODE_PRIVATE).edit().putBoolean("wake_word_enabled", false).apply()
        handler.removeCallbacksAndMessages(null)
        stopPhoneFinder()
        releaseRecognizer()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.spitech.abbie.action.START_WAKE_LISTENING"
        const val ACTION_STOP = "com.spitech.abbie.action.STOP_WAKE_LISTENING"
        private const val CHANNEL_ID = "abbie_handsfree"
        private const val NOTIFICATION_ID = 2409
    }
}
