package com.spitech.abbie

import android.content.Intent
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.telecom.Call
import android.telecom.InCallService

/**
 * Telecom's in-call bridge. Android only binds this service when Abbie is selected
 * as the default phone app; the user makes that choice in Android's role dialog.
 */
class AbbieInCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        AbbieCallSession.attach(this, call)
        if (call.state == Call.STATE_RINGING) AbbieCallActivityLog.record(this, "Incoming call", "Abbie announced an incoming call and offered call controls.")
        val callback = object : Call.Callback() {
            override fun onStateChanged(changedCall: Call, state: Int) {
                if (state == Call.STATE_ACTIVE) AbbieIncomingCallActivity.showOngoingCallScreen(this@AbbieInCallService)
            }
        }
        call.registerCallback(callback)
        AbbieCallSession.registerCallback(call, callback)
        if (call.state == Call.STATE_RINGING || call.state == Call.STATE_ACTIVE) {
            val screen = Intent(this, AbbieIncomingCallActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            try { startActivity(screen) } catch (_: Exception) { }
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        AbbieCallSession.unregisterCallback(call)
        AbbieCallSession.detach(call)
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        super.onBringToForeground(showDialpad)
        AbbieIncomingCallActivity.showOngoingCallScreen(this)
    }

    override fun onDestroy() {
        AbbieCallSession.detachService(this)
        super.onDestroy()
    }
}

internal object AbbieCallActivityLog {
    fun record(context: Context, title: String, detail: String) {
        try {
            val prefs = context.getSharedPreferences("MainActivity_preferences", Context.MODE_PRIVATE)
            val old = org.json.JSONArray(prefs.getString("abbie_activity_events", "[]"))
            val updated = org.json.JSONArray().put(org.json.JSONObject()
                .put("title", title)
                .put("detail", detail)
                .put("category", "call")
                .put("at", System.currentTimeMillis()))
            for (index in 0 until minOf(old.length(), 39)) {
                old.optJSONObject(index)?.let { updated.put(it) }
            }
            prefs.edit().putString("abbie_activity_events", updated.toString()).apply()
        } catch (_: Exception) { }
    }
}

internal object AbbieCallSession {
    @Volatile var service: AbbieInCallService? = null
        private set
    @Volatile var call: Call? = null
        private set
    private val callbacks = java.util.WeakHashMap<Call, Call.Callback>()

    @Synchronized fun registerCallback(activeCall: Call, callback: Call.Callback) {
        callbacks[activeCall] = callback
    }

    @Synchronized fun unregisterCallback(activeCall: Call) {
        callbacks.remove(activeCall)?.let { try { activeCall.unregisterCallback(it) } catch (_: Exception) { } }
    }

    @Synchronized fun attach(owner: AbbieInCallService, activeCall: Call) {
        service = owner
        call = activeCall
    }

    @Synchronized fun detach(removed: Call) {
        if (call === removed) {
            restoreRingerVolume()
            call = null
            try { AbbieIncomingCallActivity.closeIfOpen() } catch (_: Exception) { }
        }
    }

    @Synchronized fun detachService(owner: AbbieInCallService) {
        if (service === owner) service = null
    }

    @Volatile private var previousRingVolume: Int? = null

    fun silenceRinger(): Boolean = try {
        val owner = service ?: return false
        val audio = owner.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val currentVolume = audio.getStreamVolume(AudioManager.STREAM_RING)
        if (currentVolume > 0) {
            synchronized(this) {
                if (previousRingVolume == null) previousRingVolume = currentVolume
            }
            // TelecomManager.silenceRinger() requires the signature-only MODIFY_PHONE_STATE
            // permission. Temporarily mute only the ring stream instead, then restore it
            // when this call ends so the user's normal ringtone level is preserved.
            audio.setStreamVolume(AudioManager.STREAM_RING, 0, 0)
        }
        true
    } catch (_: Exception) { false }

    fun restoreRingerVolume() {
        val owner = service ?: return
        val volume = synchronized(this) {
            val saved = previousRingVolume
            previousRingVolume = null
            saved
        } ?: return
        try {
            val audio = owner.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audio.setStreamVolume(AudioManager.STREAM_RING, volume, 0)
        } catch (_: Exception) { }
    }

    fun setMicrophoneMuted(muted: Boolean): Boolean = try {
        val owner = service ?: return false
        owner.setMuted(muted)
        true
    } catch (_: Exception) { false }
}

/** Spoken prompt plus large, explicit controls; voice responses are optional when mic access exists. */
class AbbieIncomingCallActivity : android.app.Activity() {
    private var speech: android.speech.tts.TextToSpeech? = null
    private var recognizer: android.speech.SpeechRecognizer? = null
    private var statusText: android.widget.TextView? = null
    private var finished = false

    private var microphoneMuted = false

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
        buildCallScreen()
        announceAndListen()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        buildCallScreen()
        announceAndListen()
    }

    private fun buildCallScreen() {
        val call = AbbieCallSession.call
        val number = call?.details?.handle?.schemeSpecificPart.orEmpty()
        val caller = resolveCaller(number)
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(28, 36, 28, 36)
            setBackgroundColor(android.graphics.Color.rgb(18, 24, 38))
        }
        root.addView(android.widget.TextView(this).apply {
            text = "Abbie"
            textSize = 18f
            setTextColor(android.graphics.Color.rgb(180, 195, 225))
            gravity = android.view.Gravity.CENTER
        }, android.widget.LinearLayout.LayoutParams(-1, -2))
        val isRinging = call?.state == Call.STATE_RINGING
        val isActive = call?.state == Call.STATE_ACTIVE
        root.addView(android.widget.TextView(this).apply {
            text = if (isActive) "CALL IN PROGRESS" else "INCOMING CALL"
            textSize = 13f
            setTextColor(android.graphics.Color.rgb(130, 190, 255))
            gravity = android.view.Gravity.CENTER
            setPadding(0, 28, 0, 8)
        }, android.widget.LinearLayout.LayoutParams(-1, -2))
        root.addView(android.widget.TextView(this).apply {
            text = caller
            textSize = 30f
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setPadding(0, 8, 0, 8)
        }, android.widget.LinearLayout.LayoutParams(-1, -2))
        root.addView(android.widget.TextView(this).apply {
            text = number
            textSize = 16f
            setTextColor(android.graphics.Color.LTGRAY)
            gravity = android.view.Gravity.CENTER
        }, android.widget.LinearLayout.LayoutParams(-1, -2))
        statusText = android.widget.TextView(this).apply {
            text = if (isActive) "You're connected. I can hang up or mute your microphone."
                else "Would you like me to pick up, hang up, or mute the ringtone?"
            textSize = 16f
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setPadding(0, 28, 0, 22)
        }
        root.addView(statusText, android.widget.LinearLayout.LayoutParams(-1, -2))
        if (isRinging) {
            addActionButton(root, "Pick up", android.graphics.Color.rgb(35, 155, 95)) { answerCall() }
            addActionButton(root, "Hang up", android.graphics.Color.rgb(190, 55, 65)) { rejectCall() }
            addActionButton(root, "Mute ringtone", android.graphics.Color.rgb(80, 95, 120)) { muteRinger() }
        } else if (isActive) {
            addActionButton(root, "Hang up", android.graphics.Color.rgb(190, 55, 65)) { endActiveCall() }
            addActionButton(root, if (microphoneMuted) "Unmute microphone" else "Mute microphone", android.graphics.Color.rgb(80, 95, 120)) { toggleMicrophone() }
        }
        setContentView(root)
    }

    private fun addActionButton(parent: android.widget.LinearLayout, label: String, color: Int, action: () -> Unit) {
        val button = android.widget.Button(this).apply {
            text = label
            textSize = 17f
            isAllCaps = false
            setTextColor(android.graphics.Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(color)
                cornerRadius = 28f
            }
            setOnClickListener { action() }
        }
        val params = android.widget.LinearLayout.LayoutParams(-1, 58).apply {
            topMargin = 10
        }
        parent.addView(button, params)
    }

    private fun resolveCaller(number: String): String {
        if (number.isBlank()) return "Unknown caller"
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return android.telephony.PhoneNumberUtils.formatNumber(number, resources.configuration.locales[0]?.country) ?: number
        }
        return try {
            val uri = android.net.Uri.withAppendedPath(
                android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                android.net.Uri.encode(number)
            )
            contentResolver.query(uri, arrayOf(android.provider.ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            } ?: (android.telephony.PhoneNumberUtils.formatNumber(number, resources.configuration.locales[0]?.country) ?: number)
        } catch (_: Exception) { number }
    }

    private fun announceAndListen() {
        val call = AbbieCallSession.call ?: return finish()
        if (call.state != Call.STATE_RINGING) return
        val number = call.details?.handle?.schemeSpecificPart.orEmpty()
        val caller = resolveCaller(number)
        val prompt = if (caller == "Unknown caller") {
            "You have an incoming call from an unknown caller. Would you like me to pick up, hang up, or mute the ringtone? You can say your choice."
        } else {
            "You have an incoming call from $caller. Would you like me to pick up, hang up, or mute the ringtone? You can say your choice."
        }
        try {
            speech?.shutdown()
            speech = android.speech.tts.TextToSpeech(this) { result ->
                if (result != android.speech.tts.TextToSpeech.SUCCESS) return@TextToSpeech
                val engine = speech ?: return@TextToSpeech
                engine.setLanguage(java.util.Locale.getDefault())
                val savedVoice = getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
                    .getString("abbie_tts_voice_name", null)
                engine.voices?.firstOrNull { it.name == savedVoice }?.let { engine.voice = it }
                engine.setPitch(1.18f)
                engine.setSpeechRate(0.98f)
                engine.setAudioAttributes(AbbieAudio.attributes())
                engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        runOnUiThread { startVoiceChoiceIfAvailable() }
                    }
                    @Deprecated("Deprecated by Android")
                    override fun onError(utteranceId: String?) { }
                    override fun onError(utteranceId: String?, errorCode: Int) { }
                })
                engine.speak(prompt, android.speech.tts.TextToSpeech.QUEUE_FLUSH, AbbieAudio.volumeBundle(this, notification = true), "abbie_incoming_call_prompt")
            }
        } catch (_: Exception) { }
    }

    private fun startVoiceChoiceIfAvailable() {
        if (finished || AbbieCallSession.call?.state != Call.STATE_RINGING) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED ||
            !android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            statusText?.text = "Choose Pick up, Hang up, or Mute ringtone."
            return
        }
        try {
            recognizer?.destroy()
            recognizer = android.speech.SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : android.speech.RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) { statusText?.text = "I'm listening. Say pick up, hang up, or mute." }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) { statusText?.text = "Please tap one of the three choices." }
                    override fun onResults(results: android.os.Bundle?) {
                        val words = results?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().lowercase()
                        when {
                            words.contains("pick up") || words.contains("answer") || words.contains("accept") -> answerCall()
                            words.contains("hang up") || words.contains("reject") || words.contains("decline") -> rejectCall()
                            words.contains("mute") || words.contains("silence") -> muteRinger()
                            else -> {
                                statusText?.text = "I didn't catch that. Say pick up, hang up, or mute."
                                startVoiceChoiceIfAvailable()
                            }
                        }
                    }
                    override fun onPartialResults(partialResults: android.os.Bundle?) {}
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                })
                val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault())
                    putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }
                startListening(intent)
            }
        } catch (_: Exception) {
            statusText?.text = "Please tap one of the three choices."
        }
    }

    private fun answerCall() {
        val active = AbbieCallSession.call ?: return finish()
        try {
            try { recognizer?.cancel() } catch (_: Exception) { }
            active.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY)
            AbbieCallActivityLog.record(this, "Call answered", "You chose to pick up an incoming call.")
            statusText?.text = "Answering your call."
        } catch (_: Exception) { statusText?.text = "Android couldn't answer this call. Please use the phone controls." }
    }

    private fun endActiveCall() {
        val active = AbbieCallSession.call ?: return finish()
        try {
            active.disconnect()
            AbbieCallActivityLog.record(this, "Call ended", "You chose to end the active call.")
            statusText?.text = "Ending the call."
        } catch (_: Exception) { statusText?.text = "Android couldn't end this call." }
    }

    private fun toggleMicrophone() {
        val next = !microphoneMuted
        if (AbbieCallSession.setMicrophoneMuted(next)) {
            microphoneMuted = next
            statusText?.text = if (next) "Your microphone is muted. The other person cannot hear you."
                else "Your microphone is on again."
            buildCallScreen()
        } else {
            statusText?.text = "Android couldn't change microphone mute."
        }
    }

    private fun rejectCall() {
        val active = AbbieCallSession.call ?: return finish()
        try {
            active.reject(false, null)
            AbbieCallActivityLog.record(this, "Call declined", "You chose to hang up an incoming call.")
            statusText?.text = "Call declined."
            finish()
        } catch (_: Exception) { statusText?.text = "Android couldn't decline this call." }
    }

    private fun muteRinger() {
        try { recognizer?.cancel() } catch (_: Exception) { }
        if (AbbieCallSession.silenceRinger()) {
            AbbieCallActivityLog.record(this, "Call ringtone muted", "The incoming call continued ringing silently.")
            statusText?.text = "Ringtone muted. The call is still ringing; you can still pick up or hang up."
        } else {
            statusText?.text = "Android couldn't silence the ringtone. You can still pick up or hang up."
        }
        android.os.Handler(mainLooper).postDelayed({ startVoiceChoiceIfAvailable() }, 500L)
    }

    override fun onDestroy() {
        finished = true
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) { }
        recognizer = null
        try { speech?.stop(); speech?.shutdown() } catch (_: Exception) { }
        speech = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var instance: AbbieIncomingCallActivity? = null
        fun closeIfOpen() { instance?.let { activity -> activity.runOnUiThread { if (!activity.isFinishing) activity.finish() } } }
        fun showOngoingCallScreen(context: Context) {
            val current = instance
            if (current != null) {
                current.runOnUiThread { current.buildCallScreen() }
            } else {
                val screen = Intent(context, AbbieIncomingCallActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                try { context.startActivity(screen) } catch (_: Exception) { }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        instance = this
    }

    override fun onPause() {
        if (instance === this) instance = null
        super.onPause()
    }
}
