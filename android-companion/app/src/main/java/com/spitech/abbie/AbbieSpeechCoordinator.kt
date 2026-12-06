package com.spitech.abbie

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.ArrayDeque
import java.util.Locale

/**
 * One process-wide speech engine and queue for Abbie's foreground and background features.
 * Every announcement uses the same selected Android TTS engine, voice, audio focus and volume policy.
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
    private var engineGeneration = 0L
    private var activeEnginePackage: String? = null
    private var current: Request? = null
    private var activeFocus: AbbieAudio.SpeechFocus? = null
    private var restoreDnd: (() -> Unit)? = null
    private var cueDelay: Runnable? = null
    private var timeout: Runnable? = null
    private var offlineFallbackAttemptedFor: String? = null
    private var sequence = 0L

    @Volatile private var speaking = false

    fun isSpeaking(): Boolean = speaking

    /** Apply engine, voice and speech-style changes immediately, including changes made in Android Settings. */
    fun refreshVoiceSettings(context: Context) {
        val app = context.applicationContext
        handler.post {
            appContext = app
            val prefs = app.getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)
            val requestedEngine = prefs.getString("abbie_tts_engine_package", null)?.takeIf { it.isNotBlank() }
            val desiredEngine = requestedEngine ?: runCatching { engine?.defaultEngine }.getOrNull()

            val active = engine
            if (active != null && desiredEngine != activeEnginePackage) {
                engine = null
                initializing = false
                engineGeneration += 1L
                activeEnginePackage = null
                try { active.stop() } catch (_: Exception) { }
                try { active.shutdown() } catch (_: Exception) { }
                val activeRequest = current
                if (activeRequest != null) finish(activeRequest.id) else ensureEngine(app)
                return@post
            }

            val tts = engine ?: run {
                ensureEngine(app)
                return@post
            }
            try {
                val savedVoice = prefs.getString("abbie_tts_voice_name", null)
                val allowOnline = prefs.getBoolean("abbie_allow_online_tts", true)
                AbbieVoiceSelector.choose(tts, savedVoice, allowOnline)?.let { selectedVoice ->
                    tts.voice = selectedVoice
                    if (savedVoice.isNullOrBlank() || tts.voices.orEmpty().none { it.name == savedVoice }) {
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
        val prefs = context.getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)
        val requestedEngine = prefs.getString("abbie_tts_engine_package", null)?.takeIf { it.isNotBlank() }
        val generation = ++engineGeneration
        try {
            val listener = TextToSpeech.OnInitListener { status ->
                handler.post {
                    if (generation != engineGeneration) return@post
                    initializing = false
                    val ready = engine
                    if (status == TextToSpeech.SUCCESS && ready != null) {
                        activeEnginePackage = requestedEngine ?: ready.defaultEngine
                        configure(ready, context)
                        pump()
                    } else {
                        try { ready?.shutdown() } catch (_: Exception) { }
                        engine = null
                        activeEnginePackage = null
                        if (requestedEngine != null) {
                            // A removed or broken optional engine must never leave Abbie silent.
                            prefs.edit().remove("abbie_tts_engine_package").apply()
                            ensureEngine(context)
                        } else {
                            failQueuedRequests()
                        }
                    }
                }
            }
            engine = if (requestedEngine == null) {
                TextToSpeech(context, listener)
            } else {
                TextToSpeech(context, listener, requestedEngine)
            }
        } catch (_: Exception) {
            initializing = false
            engine = null
            activeEnginePackage = null
            if (requestedEngine != null) {
                prefs.edit().remove("abbie_tts_engine_package").apply()
                ensureEngine(context)
            } else {
                failQueuedRequests()
            }
        }
    }

    private fun configure(tts: TextToSpeech, context: Context) {
        val prefs = context.getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)
        try {
            tts.setLanguage(Locale.getDefault())
            val savedVoice = prefs.getString("abbie_tts_voice_name", null)
            val allowOnline = prefs.getBoolean("abbie_allow_online_tts", true)
            AbbieVoiceSelector.choose(tts, savedVoice, allowOnline)?.let { selectedVoice ->
                tts.voice = selectedVoice
                if (savedVoice.isNullOrBlank() || tts.voices.orEmpty().none { it.name == savedVoice }) {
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
                    handleTtsError(utteranceId)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    handleTtsError(utteranceId)
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    handler.post { if (utteranceId != null) finish(utteranceId) }
                }
            })
        } catch (_: Exception) {
            try { tts.shutdown() } catch (_: Exception) { }
            engine = null
            activeEnginePackage = null
            failQueuedRequests()
        }
    }

    private fun handleTtsError(utteranceId: String?) {
        if (utteranceId == null) return
        handler.post {
            val request = current ?: return@post
            if (request.id != utteranceId) return@post
            val tts = engine
            val context = appContext
            if (tts != null && context != null && tryOfflineFallback(request, tts, context)) return@post
            finish(utteranceId)
        }
    }

    private fun tryOfflineFallback(request: Request, tts: TextToSpeech, context: Context): Boolean {
        if (offlineFallbackAttemptedFor == request.id) return false
        if (tts.voice?.isNetworkConnectionRequired != true) return false
        val offlineVoice = AbbieVoiceSelector.chooseOffline(tts) ?: return false
        return try {
            if (tts.setVoice(offlineVoice) != TextToSpeech.SUCCESS) return false
            offlineFallbackAttemptedFor = request.id
            val result = tts.speak(
                request.message,
                TextToSpeech.QUEUE_FLUSH,
                AbbieAudio.volumeBundle(context, notification = request.notification),
                request.id
            )
            if (result == TextToSpeech.ERROR) false else {
                scheduleWatchdog(request)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun scheduleWatchdog(request: Request) {
        timeout?.let(handler::removeCallbacks)
        val watchdog = Runnable { finish(request.id) }
        timeout = watchdog
        handler.postDelayed(watchdog, 60_000L)
    }

    private fun pump() {
        if (current != null || queue.isEmpty()) return
        val request = queue.removeFirst()
        current = request
        offlineFallbackAttemptedFor = null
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
                val result = tts.speak(
                    request.message,
                    TextToSpeech.QUEUE_FLUSH,
                    AbbieAudio.volumeBundle(activeContext, notification = request.notification),
                    request.id
                )
                if (result == TextToSpeech.ERROR) {
                    if (!tryOfflineFallback(request, tts, activeContext)) finish(request.id)
                } else {
                    scheduleWatchdog(request)
                }
            } catch (_: Exception) {
                if (!tryOfflineFallback(request, tts, activeContext)) finish(request.id)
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

    private fun finish(id: String) {
        val request = current ?: return
        if (request.id != id) return
        cueDelay?.let(handler::removeCallbacks)
        cueDelay = null
        timeout?.let(handler::removeCallbacks)
        timeout = null
        if (offlineFallbackAttemptedFor == id) offlineFallbackAttemptedFor = null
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
