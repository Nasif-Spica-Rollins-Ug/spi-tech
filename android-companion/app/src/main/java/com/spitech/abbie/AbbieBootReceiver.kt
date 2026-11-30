package com.spitech.abbie

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Restores explicitly enabled background features after boot.
 * The welcome greeting is independent of the hourly greeting scheduler.
 */
class AbbieBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED
            )) return
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean("hourly_aura_enabled", true)) AbbieHourlyScheduler.scheduleNext(app)
        else AbbieHourlyScheduler.cancel(app)
        if (action != Intent.ACTION_BOOT_COMPLETED) return

        if (prefs.getBoolean("always_listening_enabled", false) &&
            app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val listening = Intent(app, AlwaysListeningService::class.java).setAction(AlwaysListeningService.ACTION_START)
            app.startForegroundService(listening)
        }
        val auraPrefs = app.getSharedPreferences("floating_aura", Context.MODE_PRIVATE)
        if (auraPrefs.getBoolean("launch_on_boot", false) && Settings.canDrawOverlays(app)) {
            val aura = Intent(app, LiveMonitorOverlayService::class.java).setAction(LiveMonitorOverlayService.ACTION_SHOW)
            app.startForegroundService(aura)
        }
        val deviceId = prefs.getString("paired_device_id", null)
            ?: app.getSharedPreferences("abbie_device_gateway", Context.MODE_PRIVATE).getString("paired_device_id", null)
        if (prefs.getBoolean("remote_control_enabled", true) && !deviceId.isNullOrBlank()) {
            val remote = Intent(app, RemoteCommandService::class.java).setAction(RemoteCommandService.ACTION_START)
            app.startForegroundService(remote)
        }
        if (prefs.getBoolean(AbbieAudio.BOOT_WELCOME_ENABLED, true)) speakBootWelcome(app)
    }

    private fun speakBootWelcome(context: Context) {
        val pending = goAsync()
        val finished = AtomicBoolean(false)
        var engine: TextToSpeech? = null
        var restoreDnd: (() -> Unit)? = null
        val handler = Handler(Looper.getMainLooper())
        fun finish() {
            if (!finished.compareAndSet(false, true)) return
            handler.removeCallbacksAndMessages(null)
            try { restoreDnd?.invoke() } catch (_: Exception) { }
            try { engine?.stop(); engine?.shutdown() } catch (_: Exception) { }
            pending.finish()
        }
        handler.postDelayed({
            try {
                AbbieAudio.applyMaximumSpeechStream(context)
                engine = TextToSpeech(context) { status ->
                    if (finished.get()) return@TextToSpeech
                    if (status != TextToSpeech.SUCCESS) {
                        finish()
                        return@TextToSpeech
                    }
                    try {
                        val tts = engine ?: run { finish(); return@TextToSpeech }
                        tts.setLanguage(Locale.getDefault())
                        tts.setAudioAttributes(AbbieAudio.attributes())
                        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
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
                        restoreDnd = AbbieAudio.temporarilyOverrideDoNotDisturb(context)
                        val greeting = AbbieAnnouncementVoice.compose(
                            context,
                            "Welcome back. Abbie is awake and ready when you are.",
                            "boot_welcome"
                        )
                        AbbieAudio.applyMaximumSpeechStream(context)
                        AbbieAudio.playCue("boot_welcome")
                        val result = tts.speak(
                            greeting,
                            TextToSpeech.QUEUE_FLUSH,
                            AbbieAudio.volumeBundle(context),
                            "abbie_boot_welcome"
                        )
                        if (result == TextToSpeech.ERROR) finish()
                    } catch (_: Throwable) { finish() }
                }
            } catch (_: Throwable) { finish() }
        }, 7000L)
        handler.postDelayed({ finish() }, 35000L)
    }
}
