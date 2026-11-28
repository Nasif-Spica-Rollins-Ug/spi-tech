package com.spitech.abbie

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Handler
import android.os.Looper
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Fully local voice pipeline:
 * AudioRecord -> sherpa-onnx keyword spotting -> sherpa-onnx streaming ASR -> local phone actions.
 * No microphone audio or transcripts are uploaded by this service.
 */
class WakeWordService : Service() {
    private var keywordSpotter: KeywordSpotter? = null
    private var kwsStream: OnlineStream? = null
    private var recognizer: OnlineRecognizer? = null
    private var commandStream: OnlineStream? = null
    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var active = false
    @Volatile private var awaitingCommand = false
    @Volatile private var speechOutputActive = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                val languageResult = tts?.setLanguage(Locale.ENGLISH) ?: TextToSpeech.LANG_NOT_SUPPORTED
                ttsReady = languageResult >= TextToSpeech.LANG_AVAILABLE
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        handler.post { speechOutputActive = false }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        handler.post { speechOutputActive = false }
                    }
                })
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!active) {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                getSharedPreferences("MainActivity", MODE_PRIVATE).edit().putBoolean("wake_word_enabled", false).apply()
                stopSelf()
                return START_NOT_STICKY
            }
            active = true
            getSharedPreferences("MainActivity", MODE_PRIVATE).edit().putBoolean("wake_word_enabled", true).apply()
            startForeground(NOTIFICATION_ID, buildNotification("Loading offline voice models…"))
            audioThread = thread(name = "AbbieOfflineVoice", start = true) { initializeAndListen() }
        }
        return START_STICKY
    }

    private fun initializeAndListen() {
        try {
            updateNotification("Loading offline wake-word model…")
            val kwsDir = "abbie-kws"
            val kwsModel = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = "$kwsDir/encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                    decoder = "$kwsDir/decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                    joiner = "$kwsDir/joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
                ),
                tokens = "$kwsDir/tokens.txt",
                numThreads = 1,
                provider = "cpu",
                modelType = "zipformer2"
            )
            keywordSpotter = KeywordSpotter(
                assetManager = assets,
                config = KeywordSpotterConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = kwsModel,
                    keywordsFile = "$kwsDir/keywords.txt",
                    keywordsScore = 1.5f,
                    keywordsThreshold = 0.25f,
                    numTrailingBlanks = 1
                )
            )
            kwsStream = keywordSpotter!!.createStream()

            updateNotification("Loading offline command model…")
            val asrDir = "abbie-asr"
            val asrModel = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = "$asrDir/encoder-epoch-99-avg-1.int8.onnx",
                    decoder = "$asrDir/decoder-epoch-99-avg-1.onnx",
                    joiner = "$asrDir/joiner-epoch-99-avg-1.int8.onnx"
                ),
                tokens = "$asrDir/tokens.txt",
                numThreads = 2,
                provider = "cpu",
                modelType = "zipformer"
            )
            recognizer = OnlineRecognizer(
                assetManager = assets,
                config = OnlineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = asrModel,
                    endpointConfig = EndpointConfig(
                        rule1 = EndpointRule(false, 1.8f, 0.0f),
                        rule2 = EndpointRule(true, 0.65f, 0.0f),
                        rule3 = EndpointRule(false, 0.0f, 12.0f)
                    ),
                    enableEndpoint = true
                )
            )

            if (!active) return
            val minBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            check(minBytes > 0) { "This device cannot open a 16 kHz microphone stream." }
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBytes * 2, SAMPLE_RATE * 2)
            )
            check(record.state == AudioRecord.STATE_INITIALIZED) { "Android could not initialize the microphone." }
            audioRecord = record
            record.startRecording()
            updateNotification("Offline voice ready · say “Hey Abbie”")
            processAudio(record)
        } catch (error: Exception) {
            updateNotification("Offline voice couldn't start: ${error.message ?: "model or microphone error"}")
            getSharedPreferences("MainActivity", MODE_PRIVATE).edit().putBoolean("wake_word_enabled", false).apply()
            active = false
            stopSelf()
        }
    }

    private fun processAudio(record: AudioRecord) {
        val kws = keywordSpotter ?: return
        val wakeStream = kwsStream ?: return
        val buffer = ShortArray(1600) // 100 ms at 16 kHz
        try {
            while (active) {
                val count = record.read(buffer, 0, buffer.size)
                if (count <= 0) {
                    if (count == AudioRecord.ERROR_DEAD_OBJECT) break
                    continue
                }
                if (speechOutputActive) continue
                val samples = FloatArray(count) { buffer[it] / 32768.0f }

                if (!awaitingCommand) {
                    wakeStream.acceptWaveform(samples, SAMPLE_RATE)
                    while (kws.isReady(wakeStream)) kws.decode(wakeStream)
                    val keyword = kws.getResult(wakeStream).keyword
                    if (keyword.isNotBlank()) {
                        kws.reset(wakeStream)
                        commandStream?.release()
                        commandStream = recognizer?.createStream()
                        awaitingCommand = commandStream != null
                        if (awaitingCommand) {
                            updateNotification("Abbie heard you · say your command")
                            speak("I'm listening.")
                        }
                    }
                } else {
                    val asr = recognizer ?: continue
                    val stream = commandStream ?: continue
                    stream.acceptWaveform(samples, SAMPLE_RATE)
                    while (asr.isReady(stream)) asr.decode(stream)
                    if (asr.isEndpoint(stream)) {
                        val phrase = asr.getResult(stream).text.trim()
                        asr.reset(stream)
                        if (phrase.isNotBlank()) {
                            awaitingCommand = false
                            updateNotification("Command heard · returning to wake-word mode")
                            runCommand(phrase)
                        }
                    }
                }
            }
        } finally {
            try { wakeStream.release() } catch (_: Exception) {}
            kwsStream = null
            try { commandStream?.release() } catch (_: Exception) {}
            commandStream = null
            try { record.stop() } catch (_: Exception) {}
            try { record.release() } catch (_: Exception) {}
            if (audioRecord === record) audioRecord = null
        }
    }

    private fun runCommand(raw: String) {
        val command = raw.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        when {
            command.contains("where is my phone") || command.contains("find my phone") ||
                command.contains("ring my phone") || command == "phone" || command.contains("where s my phone") -> {
                startPhoneFinder()
                speak("I'm right here. Your phone is ringing.")
            }
            command == "stop" || command.contains("stop ringing") || command.contains("i found it") ||
                command.contains("quiet") || command.contains("be quiet") -> {
                stopPhoneFinder()
                speak("Okay, I've stopped.")
            }
            (command.contains("lock phone") || command.contains("lock my phone") || command.contains("lock the phone") ||
                command == "lock" || command.contains("lock the screen")) && !command.contains("unlock") -> {
                if (LockScreenAccessibilityService.lockNow()) speak("Phone locked.")
                else speak("I couldn't lock it. Please enable Abbie's Accessibility service in Android settings first.")
            }
            command.contains("unlock phone") || command.contains("unlock my phone") || command == "unlock" -> {
                when {
                    !LockCredentialStore.hasCredential(this) -> speak("I need you to save your phone PIN or password in Abbie first.")
                    !LockCredentialStore.isAccessibilityEnabled(this) -> speak("Please enable Abbie's lock-screen Accessibility service first.")
                    else -> {
                        LockCredentialStore.requestUnlock(this)
                        try {
                            val power = getSystemService(POWER_SERVICE) as PowerManager
                            power.newWakeLock(
                                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                                "Abbie:OneShotUnlock"
                            ).acquire(5000L)
                            speak("I'll try to unlock your phone now.")
                        } catch (_: Exception) {
                            speak("I prepared the unlock request, but Android would not wake the screen. Please wake it manually.")
                        }
                    }
                }
            }
            command.contains("volume up") || command.contains("increase volume") || command.contains("turn it up") ||
                command.contains("raise the volume") -> {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_RAISE, android.media.AudioManager.FLAG_SHOW_UI)
                speak("Volume up.")
            }
            command.contains("volume down") || command.contains("lower volume") || command.contains("turn it down") ||
                command.contains("decrease volume") -> {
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
            else -> speak("I didn't catch that command. Try volume up, volume down, find my phone, lock phone, unlock phone, mute, or open settings.")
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
        if (!ttsReady || tts == null) return
        speechOutputActive = true
        val result = tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "abbie_reply_${System.currentTimeMillis()}")
        if (result == TextToSpeech.ERROR) speechOutputActive = false
    }

    private fun updateNotification(message: String) {
        if (!active) return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun buildNotification(status: String = "Say “Hey Abbie” to start"): Notification {
        val stopIntent = Intent(this, WakeWordService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val content = launch?.let { PendingIntent.getActivity(this, 2, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Abbie · Offline voice")
            .setContentText(status)
            .setOngoing(true)
            .setContentIntent(content)
            .addAction(android.R.drawable.ic_media_pause, "Stop listening", pending)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Abbie offline voice", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        active = false
        awaitingCommand = false
        speechOutputActive = false
        getSharedPreferences("MainActivity", MODE_PRIVATE).edit().putBoolean("wake_word_enabled", false).apply()
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioThread?.join(700) } catch (_: Exception) {}
        // The audio thread owns and releases its streams in its finally block.
        // Wait for AudioRecord.read() to unblock before releasing model handles.
        if (audioThread?.isAlive != true) {
            try { keywordSpotter?.release() } catch (_: Exception) {}
            try { recognizer?.release() } catch (_: Exception) {}
        }
        kwsStream = null
        commandStream = null
        keywordSpotter = null
        recognizer = null
        stopPhoneFinder()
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
        private const val SAMPLE_RATE = 16000
    }
}
