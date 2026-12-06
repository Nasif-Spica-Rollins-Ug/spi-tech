package com.spitech.abbie

import android.content.Context
import android.media.MediaPlayer
import java.io.File
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.ArrayDeque
import java.util.Locale

/**
 * One process-wide speech engine and queue for Abbie's foreground and background features.
 * Every announcement uses the same saved voice, rate, pitch, audio focus and volume policy.
 */
internal object AbbieSpeechCoordinator {
    private data class Request(
        val id: String,
        val message: String,
        val notification: Boolean,
        val category: String,
        val playCue: Boolean,
        val onStart: (() -> Unit)?,
        val onComplete: (() -> Unit)?,
        val batteryTickCount: Int = 0,
        val batteryCharging: Boolean = false
    )

    private val handler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Request>()
    private var appContext: Context? = null
    private var engine: TextToSpeech? = null
    private var initializing = false
    private var current: Request? = null
    private var activeFocus: AbbieAudio.SpeechFocus? = null
    private var restoreDnd: (() -> Unit)? = null
    private var cueDelay: Runnable? = null
    private var timeout: Runnable? = null
    private var onlinePlayer: MediaPlayer? = null
    private var sequence = 0L

    @Volatile private var speaking = false

    fun isSpeaking(): Boolean = speaking

    /** Apply voice-picker and speech-style changes to the active shared engine immediately. */
    fun refreshVoiceSettings(context: Context) {
        val app = context.applicationContext
        handler.post {
            appContext = app
            val tts = engine ?: return@post
            val prefs = app.getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)
            try {
                val savedVoice = prefs.getString("abbie_tts_voice_name", null)
                AbbieVoiceSelector.choose(tts, savedVoice)?.let { selectedVoice ->
                    tts.voice = selectedVoice
                    if (savedVoice != selectedVoice.name) {
                        prefs.edit().putString("abbie_tts_voice_name", selectedVoice.name).apply()
                    }
                }
                tts.setSpeechRate(prefs.getInt("abbie_tts_speech_rate_percent", 98).coerceIn(50, 150) / 100f)
                tts.setPitch(prefs.getInt("abbie_tts_pitch_percent", 118).coerceIn(50, 150) / 100f)
            } catch (_: Exception) { }
        }
    }

    fun speak(
        context: Context,
        message: String,
        notification: Boolean = false,
        category: String = "general",
        playCue: Boolean = true,
        onStart: (() -> Unit)? = null,
        onComplete: (() -> Unit)? = null
    ) {
        if (message.isBlank() || (notification && !AbbieNotificationQuietHours.isAllowed(context, category))) {
            handler.post { safely(onComplete) }
            return
        }
        val app = context.applicationContext
        handler.post {
            sequence += 1L
            queue.addLast(
                Request(
                    id = "abbie_shared_$sequence",
                    message = normalizeAbbieSpeech(message.trim()),
                    notification = notification,
                    category = category,
                    playCue = playCue,
                    onStart = onStart,
                    onComplete = onComplete
                )
            )
            ensureEngine(app)
        }
    }

    /** Queue battery ticks so they play immediately before any milestone speech. */
    fun enqueueBatteryTicks(context: Context, charging: Boolean, count: Int) {
        if (count <= 0 || !AbbieNotificationQuietHours.isAllowed(context, "battery_tick")) return
        val app = context.applicationContext
        handler.post {
            appContext = app
            sequence += 1L
            queue.addLast(
                Request(
                    id = "abbie_battery_tick_$sequence",
                    message = "",
                    notification = true,
                    category = "battery_tick",
                    playCue = false,
                    onStart = null,
                    onComplete = null,
                    batteryTickCount = count.coerceIn(0, 3),
                    batteryCharging = charging
                )
            )
            pump()
        }
    }

    fun stop() {
        handler.post {
            while (queue.isNotEmpty()) safely(queue.removeFirst().onComplete)
            cueDelay?.let(handler::removeCallbacks)
            cueDelay = null
            val active = current
            if (active != null) {
                try { engine?.stop() } catch (_: Exception) { }
                finish(active.id)
            }
        }
    }

    private fun ensureEngine(context: Context) {
        if (engine != null) {
            pump()
            return
        }
        if (initializing) return
        initializing = true
        appContext = context
        try {
            engine = TextToSpeech(context) { status ->
                handler.post {
                    initializing = false
                    val ready = engine
                    if (status == TextToSpeech.SUCCESS && ready != null) {
                        configure(ready, context)
                        pump()
                    } else {
                        try { ready?.shutdown() } catch (_: Exception) { }
                        engine = null
                        failQueuedRequests()
                    }
                }
            }
        } catch (_: Exception) {
            initializing = false
            engine = null
            failQueuedRequests()
        }
    }

    private fun configure(tts: TextToSpeech, context: Context) {
        val prefs = context.getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)
        try {
            tts.setLanguage(Locale.getDefault())
            val savedVoice = prefs.getString("abbie_tts_voice_name", null)
            AbbieVoiceSelector.choose(tts, savedVoice)?.let { selectedVoice ->
                tts.voice = selectedVoice
                if (savedVoice != selectedVoice.name) {
                    prefs.edit().putString("abbie_tts_voice_name", selectedVoice.name).apply()
                }
            }
            tts.setSpeechRate(prefs.getInt("abbie_tts_speech_rate_percent", 98).coerceIn(50, 150) / 100f)
            tts.setPitch(prefs.getInt("abbie_tts_pitch_percent", 118).coerceIn(50, 150) / 100f)
            tts.setAudioAttributes(AbbieAudio.attributes())
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { }

                override fun onDone(utteranceId: String?) {
                    handler.post { if (utteranceId != null) finish(utteranceId) }
                }

                @Deprecated("Deprecated by Android")
                override fun onError(utteranceId: String?) {
                    handler.post { if (utteranceId != null) finish(utteranceId) }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    handler.post { if (utteranceId != null) finish(utteranceId) }
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    handler.post { if (utteranceId != null) finish(utteranceId) }
                }
            })
        } catch (_: Exception) {
            try { tts.shutdown() } catch (_: Exception) { }
            engine = null
            failQueuedRequests()
        }
    }

    private fun pump() {
        if (current != null || queue.isEmpty()) return
        val request = queue.removeFirst()
        current = request
        speaking = true

        val context = appContext
        if (request.batteryTickCount > 0) {
            if (context != null) {
                AbbieAudio.playBatteryTicks(context, request.batteryCharging, request.batteryTickCount)
            }
            val tickCompletion = Runnable { finish(request.id) }
            timeout = tickCompletion
            handler.postDelayed(tickCompletion, request.batteryTickCount * 95L + 120L)
            return
        }

        val tts = engine ?: run {
            current = null
            speaking = false
            queue.addFirst(request)
            context?.let { ensureEngine(it) }
            return
        }

        val startSpeech = Runnable {
            if (current?.id != request.id) return@Runnable
            val activeContext = appContext
            if (activeContext == null) {
                finish(request.id)
                return@Runnable
            }
            try {
                activeFocus = AbbieAudio.requestDuckingFocus(activeContext)
                restoreDnd = AbbieAudio.temporarilyOverrideDoNotDisturb(activeContext)
                safely(request.onStart)
                val watchdog = Runnable { finish(request.id) }
                timeout = watchdog
                handler.postDelayed(watchdog, 60_000L)
                AbbieOnlineSpeech.synthesize(activeContext, request.message) { audioFile ->
                    if (current?.id != request.id) return@synthesize
                    if (audioFile != null && playOnlineAudio(audioFile, request, activeContext, tts)) {
                        return@synthesize
                    }
                    speakWithAndroidTts(tts, request, activeContext)
                }
            } catch (_: Exception) {
                finish(request.id)
            }
        }

        if (request.playCue) {
            context?.let { AbbieAudio.playCue(it, request.category, notification = request.notification) }
            cueDelay = startSpeech
            handler.postDelayed(startSpeech, 170L)
        } else {
            startSpeech.run()
        }
    }


    private fun speakWithAndroidTts(tts: TextToSpeech, request: Request, context: Context) {
        if (current?.id != request.id) return
        try {
            val result = tts.speak(
                request.message,
                TextToSpeech.QUEUE_FLUSH,
                AbbieAudio.volumeBundle(context, notification = request.notification),
                request.id
            )
            if (result == TextToSpeech.ERROR) finish(request.id)
        } catch (_: Exception) {
            finish(request.id)
        }
    }

    private fun playOnlineAudio(file: File, request: Request, context: Context, tts: TextToSpeech): Boolean {
        if (current?.id != request.id) return false
        return try {
            releaseOnlinePlayer()
            val player = MediaPlayer()
            player.setAudioAttributes(AbbieAudio.attributes())
            val volumeKey = if (request.notification) AbbieAudio.NOTIFICATION_VOLUME else AbbieAudio.VOICE_VOLUME
            val volume = context.getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)
                .getInt(volumeKey, 100).coerceIn(0, 100) / 100f
            player.setVolume(volume, volume)
            player.setOnPreparedListener { prepared ->
                if (current?.id == request.id) {
                    try { prepared.start() } catch (_: Exception) {
                        releaseOnlinePlayer()
                        speakWithAndroidTts(tts, request, context)
                    }
                } else {
                    releaseOnlinePlayer()
                }
            }
            player.setOnCompletionListener {
                handler.post { if (current?.id == request.id) finish(request.id) }
            }
            player.setOnErrorListener { _, _, _ ->
                handler.post {
                    if (current?.id == request.id) {
                        releaseOnlinePlayer()
                        speakWithAndroidTts(tts, request, context)
                    }
                }
                true
            }
            onlinePlayer = player
            player.setDataSource(file.absolutePath)
            player.prepareAsync()
            true
        } catch (_: Exception) {
            releaseOnlinePlayer()
            false
        }
    }

    private fun releaseOnlinePlayer() {
        val player = onlinePlayer
        onlinePlayer = null
        try { player?.setOnPreparedListener(null) } catch (_: Exception) { }
        try { player?.setOnCompletionListener(null) } catch (_: Exception) { }
        try { player?.setOnErrorListener(null) } catch (_: Exception) { }
        try { player?.stop() } catch (_: Exception) { }
        try { player?.release() } catch (_: Exception) { }
    }

    private fun finish(id: String) {
        val request = current ?: return
        if (request.id != id) return
        cueDelay?.let(handler::removeCallbacks)
        cueDelay = null
        releaseOnlinePlayer()
        timeout?.let(handler::removeCallbacks)
        timeout = null
        try { restoreDnd?.invoke() } catch (_: Exception) { }
        restoreDnd = null
        AbbieAudio.abandonDuckingFocus(activeFocus)
        activeFocus = null
        current = null
        speaking = false
        safely(request.onComplete)
        pump()
    }

    private fun failQueuedRequests() {
        while (queue.isNotEmpty()) safely(queue.removeFirst().onComplete)
        val active = current
        if (active != null) finish(active.id)
    }

    private fun safely(callback: (() -> Unit)?) {
        try { callback?.invoke() } catch (_: Exception) { }
    }
}
