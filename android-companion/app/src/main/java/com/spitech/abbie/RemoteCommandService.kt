package com.spitech.abbie

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.BatteryManager
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import java.net.HttpURLConnection
import java.net.URL
import java.io.IOException
import java.security.KeyStore
import java.security.Signature
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executors

class RemoteCommandService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var polling = false
    private var ringtone: Ringtone? = null
    private val poll = object : Runnable {
        override fun run() {
            if (!polling) return
            executor.execute { fetchAndRun() }
            handler.postDelayed(this, 8000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Abbie remote control", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            polling = false
            handler.removeCallbacks(poll)
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!polling) {
            polling = true
            startForeground(NOTIFICATION_ID, buildNotification())
            handler.post(poll)
        }
        return START_STICKY
    }

    private fun fetchAndRun() {
        if (!polling) return
        val deviceId = getSharedPreferences("abbie_device_gateway", MODE_PRIVATE)
            .getString("paired_device_id", null)
            ?: getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
                .getString("paired_device_id", null)
            ?: return
        try {
            val response = signedRequest("GET", "/api/device/commands/next", null, deviceId)
            val command = response.optJSONObject("command") ?: return
            val id = command.optString("id")
            val kind = command.optString("command")
            if (!id.startsWith("abbiecmd_")) return
            if (kind == "phone_status") {
                val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else 0
                val state = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = state == BatteryManager.BATTERY_STATUS_CHARGING || state == BatteryManager.BATTERY_STATUS_FULL
                val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
                val caps = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
                val connected = caps != null
                val type = when {
                    caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "wifi"
                    caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "mobile"
                    connected -> "other"
                    else -> "none"
                }
                val body = org.json.JSONObject().put("commandId", id).put("batteryPercent", percent)
                    .put("charging", charging).put("connected", connected).put("networkType", type)
                signedRequest("POST", "/api/device/commands/result", body, deviceId)
            } else if (kind == "phone_action") {
                val payload = command.optJSONObject("payload")
                val action = payload?.optString("action").orEmpty()
                val value = payload?.optString("value").orEmpty()
                val result = runAction(action, value)
                val body = org.json.JSONObject().put("commandId", id).put("success", result.first).put("message", result.second.take(240))
                signedRequest("POST", "/api/device/commands/result", body, deviceId)
            }
        } catch (_: Exception) {
            // Keep the service alive and retry on the next scheduled poll.
        }
    }

    private fun runAction(action: String, value: String = ""): Pair<Boolean, String> = try {
        when (action) {
            "lock_screen" -> {
                if (LockScreenAccessibilityService.lockNow()) true to "Phone locked."
                else false to "Enable Abbie's Accessibility service to allow screen locking."
            }
            "unlock_screen" -> {
                if (!LockCredentialStore.hasCredential(this)) false to "No unlock PIN/password is saved on this phone."
                else if (!LockCredentialStore.isAccessibilityEnabled(this)) false to "Enable Abbie's lock-screen Accessibility service first."
                else {
                    LockCredentialStore.requestUnlock(this)
                    val power = getSystemService(POWER_SERVICE) as android.os.PowerManager
                    try {
                        val wakeLock = power.newWakeLock(
                            android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP,
                            "Abbie:RemoteUnlock"
                        )
                        wakeLock.acquire(5000L)
                        true to "One-shot unlock requested. Android still validates the saved credential."
                    } catch (_: Exception) {
                        false to "Unlock request prepared, but Android would not wake the screen."
                    }
                }
            }
            "ring_phone" -> {
                if (ringtone?.isPlaying != true) {
                    val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    ringtone = RingtoneManager.getRingtone(this, uri)?.apply { isLooping = true; play() }
                }
                true to "Your phone should be ringing now. Send !phone stop to silence it."
            }
            "stop_ring" -> {
                try { ringtone?.stop() } catch (_: Exception) {}
                ringtone = null
                true to "Phone alarm stopped."
            }
            "volume_up", "volume_down", "volume_mute", "volume_unmute" -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                val direction = when (action) {
                    "volume_up" -> AudioManager.ADJUST_RAISE
                    "volume_down" -> AudioManager.ADJUST_LOWER
                    "volume_mute" -> AudioManager.ADJUST_MUTE
                    else -> AudioManager.ADJUST_UNMUTE
                }
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
                true to when (action) {
                    "volume_up" -> "Media volume increased."
                    "volume_down" -> "Media volume decreased."
                    "volume_mute" -> "Media muted."
                    else -> "Media unmuted."
                }
            }
            "open_settings" -> {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true to "Opening phone settings."
            }
            "open_music" -> {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val resolved = packageManager.resolveActivity(intent, 0)
                if (resolved == null) false to "No music app is available to open."
                else { startActivity(intent); true to "Opening your music app." }
            }
            "call_contact", "flashlight_on", "flashlight_off", "open_app", "set_alarm", "set_timer",
            "open_camera", "open_wifi_settings", "open_bluetooth_settings", "open_mobile_data_settings" ->
                PhoneActionExecutor.execute(this, action, value)
            else -> false to "That phone action is not supported."
        }
    } catch (error: Exception) {
        false to (error.message ?: "Android could not complete that action.")
    }

    private fun signedRequest(method: String, path: String, body: org.json.JSONObject?, deviceId: String): org.json.JSONObject {
        val bodyText = body?.toString() ?: ""
        val timestamp = System.currentTimeMillis().toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val hash = MessageDigest.getInstance("SHA-256").digest(bodyText.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val canonical = listOf(deviceId, timestamp, nonce, method, path, hash).joinToString("\n")
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = store.getKey("abbie_device_identity_v1", null) as java.security.PrivateKey
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(key)
        signer.update(canonical.toByteArray(Charsets.UTF_8))
        val signature = Base64.getEncoder().encodeToString(signer.sign())
        val connection = (URL("$GATEWAY_BASE_URL$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Device-Id", deviceId)
            setRequestProperty("X-Device-Timestamp", timestamp)
            setRequestProperty("X-Device-Nonce", nonce)
            setRequestProperty("X-Device-Signature", signature)
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(bodyText.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("HTTP $code")
            return org.json.JSONObject(raw)
        } finally { connection.disconnect() }
    }

    private fun buildNotification(): Notification {
        val stop = PendingIntent.getService(this, 10, Intent(this, RemoteCommandService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val open = launch?.let { PendingIntent.getActivity(this, 11, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_menu_send)
            .setContentTitle("Abbie remote control is active")
            .setContentText("Spi_tech can send approved commands to this phone")
            .setOngoing(true).setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, "Stop remote control", stop).build()
    }

    override fun onDestroy() {
        polling = false
        handler.removeCallbacksAndMessages(null)
        try { ringtone?.stop() } catch (_: Exception) {}
        ringtone = null
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.spitech.abbie.action.START_REMOTE_CONTROL"
        const val ACTION_STOP = "com.spitech.abbie.action.STOP_REMOTE_CONTROL"
        private const val CHANNEL_ID = "abbie_remote_control"
        private const val NOTIFICATION_ID = 2410
        private const val GATEWAY_BASE_URL = "https://spi-tech-5c59.onrender.com"
    }
}
