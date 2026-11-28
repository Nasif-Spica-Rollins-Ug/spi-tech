package com.spitech.abbie

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.content.ActivityNotFoundException
import android.speech.RecognizerIntent
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import java.util.Locale
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.MessageDigest
import java.util.UUID
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var pairingStatus: TextView
    private lateinit var pairButton: Button
    private lateinit var deviceCommandStatus: TextView
    private lateinit var voiceStatus: TextView
    private var speechOutput: TextToSpeech? = null
    private var findPhoneRingtone: Ringtone? = null
    private var phoneVibrator: Vibrator? = null
    @Volatile private var commandPollInProgress = false
    private val commandPoll = object : Runnable { override fun run() { pollForCommands(); mainHandler.postDelayed(this, 8000) } }
    @Volatile private var pairingInProgress = false
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speechOutput = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) speechOutput?.language = Locale.getDefault()
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) refreshStatus()
        if (getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) mainHandler.post(commandPoll)
        if (::pairingStatus.isInitialized && !pairingInProgress) {
            val deviceId = getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null)
            pairingStatus.text = if (deviceId == null) {
                "Phone pairing: not paired"
            } else {
                "Phone pairing: paired ($deviceId)"
            }
            pairButton.isEnabled = deviceId == null
        }
    }

    override fun onPause() {
        mainHandler.removeCallbacks(commandPoll)
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(commandPoll)
        worker.shutdownNow()
        stopFindMyPhone()
        speechOutput?.shutdown()
        speechOutput = null
        super.onDestroy()
    }

    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 32)
        }
        root.addView(TextView(this).apply {
            text = "Abbie Companion"
            textSize = 26f
        })
        root.addView(TextView(this).apply {
            text = "Your phone stays under your control. Enable only the capabilities you want Abbie to use."
            textSize = 15f
            setPadding(0, 16, 0, 24)
        })
        status = TextView(this).apply { textSize = 14f }
        root.addView(status)

        voiceStatus = TextView(this).apply {
            textSize = 14f
            text = "Voice: ready. Tap Talk to Abbie to speak."
            setPadding(0, 16, 0, 8)
        }
        root.addView(voiceStatus)
        root.addView(actionButton("Talk to Abbie") { startVoiceInput() })
        root.addView(actionButton("Start hands-free listening") { startWakeListening() })
        root.addView(actionButton("Stop hands-free listening") { stopWakeListening() })
        root.addView(actionButton("Stop phone-finder alarm") { stopFindMyPhone() })

        pairingStatus = TextView(this).apply {
            textSize = 14f
            setPadding(0, 20, 0, 8)
        }
        root.addView(pairingStatus)
        pairButton = actionButton("Pair this phone") { beginPairing() }
        root.addView(pairButton)
        deviceCommandStatus = TextView(this).apply { textSize = 14f; text = "Phone status requests: waiting for pairing"; setPadding(0, 16, 0, 8) }
        root.addView(deviceCommandStatus)
        root.addView(actionButton("Check for Abbie commands now") { pollForCommands() })

        root.addView(actionButton("Grant location access") {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION), REQUEST_LOCATION)
        })
        root.addView(actionButton("Grant contacts access") {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQUEST_CONTACTS)
        })
        root.addView(actionButton("Grant camera access") {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
        })
        root.addView(actionButton("Grant microphone access") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
        })
        root.addView(actionButton("Open notification access settings") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        root.addView(actionButton("Open accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(actionButton("Open app battery settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        root.addView(TextView(this).apply {
            text = "Hands-free mode keeps Android speech recognition active in a visible foreground service. Say \"Abbie, where is my phone?\" to ring this phone. Speech recognition may use the installed provider and is not guaranteed offline; check its offline language support. A persistent notification appears while listening. Keep this app open to receive WhatsApp device requests."
            textSize = 13f
            setPadding(0, 24, 0, 0)
        })
        setContentView(root)
        refreshStatus()
        val deviceId = getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null)
        pairingStatus.text = if (deviceId == null) "Phone pairing: not paired" else "Phone pairing: paired ($deviceId)"
        pairButton.isEnabled = deviceId == null
    }

    private fun startWakeListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_WAKE_MICROPHONE)
            voiceStatus.text = "Allow microphone access, then tap Start hands-free listening again."
            return
        }
        val intent = Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        voiceStatus.text = "Hands-free listening requested. Look for Abbie's listening notification."
    }

    private fun stopWakeListening() {
        stopService(Intent(this, WakeWordService::class.java))
        voiceStatus.text = "Hands-free listening stopped."
    }

    private fun startVoiceInput() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
            voiceStatus.text = "Microphone permission is needed before Abbie can listen."
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Abbie")
        }
        try {
            voiceStatus.text = "Listening…"
            startActivityForResult(intent, REQUEST_VOICE_INPUT)
        } catch (_: ActivityNotFoundException) {
            voiceStatus.text = "Speech recognition is not installed on this phone."
            speak("Speech recognition is not available on this phone yet.")
        } catch (error: Exception) {
            voiceStatus.text = "Could not start voice input: ${error.message ?: "unknown error"}"
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VOICE_INPUT) return
        if (resultCode != RESULT_OK) {
            voiceStatus.text = "I didn't catch that. Tap Talk to Abbie and try again."
            return
        }
        val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (spoken.isBlank()) {
            voiceStatus.text = "No speech was recognized. Try again."
            return
        }
        voiceStatus.text = "You said: $spoken"
        handleVoiceCommand(spoken)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MICROPHONE && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startVoiceInput()
        } else if (requestCode == REQUEST_MICROPHONE) {
            voiceStatus.text = "Microphone permission was not granted."
        }
    }

    private fun handleVoiceCommand(spoken: String) {
        val command = spoken.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            .removePrefix("abbie ").trim()
        when {
            command.contains("where is my phone") || command.contains("find my phone") || command.contains("ring my phone") || command == "phone" -> {
                voiceStatus.text = "Phone finder is ringing this phone."
                speak("I'm right here. Your phone is ringing.")
                startFindMyPhone()
            }
            command == "stop" || command.contains("stop ringing") || command.contains("i found it") || command.contains("quiet") -> {
                stopFindMyPhone()
                voiceStatus.text = "Phone-finder alarm stopped."
                speak("Okay, I've stopped.")
            }
            command.contains("hello") || command.contains("hi abbie") -> {
                voiceStatus.text = "Abbie heard you: $spoken"
                speak("Hey! I'm here. What do you need?")
            }
            else -> {
                voiceStatus.text = "Heard: $spoken. This first voice version handles local phone commands; online conversation is a later stage."
                speak("I heard you. I can handle phone commands locally so far. More voice conversation is coming next.")
            }
        }
    }

    private fun startFindMyPhone() {
        try {
            if (findPhoneRingtone?.isPlaying != true) {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                findPhoneRingtone = RingtoneManager.getRingtone(this, uri)?.apply {
                    isLooping = true
                    play()
                }
            }
            phoneVibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
            if (phoneVibrator?.hasVibrator() == true) {
                phoneVibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 350), 0))
            }
        } catch (error: Exception) {
            voiceStatus.text = "Could not start the phone finder: ${error.message ?: "device restriction"}"
        }
    }

    private fun stopFindMyPhone() {
        try { findPhoneRingtone?.stop() } catch (_: Exception) { }
        findPhoneRingtone = null
        try { phoneVibrator?.cancel() } catch (_: Exception) { }
    }

    private fun speak(message: String) {
        speechOutput?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "abbie_voice_reply")
    }

    private fun actionButton(label: String, action: () -> Unit) =
        Button(this).apply { text = label; setOnClickListener { action() } }

    private fun beginPairing() {
        if (getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) return
        pairingInProgress = true
        pairButton.isEnabled = false
        pairingStatus.text = "Preparing secure pairing…"
        worker.execute {
            try {
                val keyPair = getOrCreateDeviceKeyPair()
                val publicKey = Base64.getEncoder().encodeToString(keyPair.public.encoded)
                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
                val started = postJson(
                    "/api/device/pair/start",
                    JSONObject().put("publicKey", publicKey).put("deviceName", deviceName)
                )
                val requestId = started.getString("requestId")
                val code = started.getString("code")
                mainHandler.post {
                    pairingStatus.text = "Pairing code: $code\nSend this from your owner WhatsApp chat:\n!pair-device $code\nWaiting for confirmation…"
                }
                var paired = false
                var expired = false
                for (attempt in 0 until 60) {
                    Thread.sleep(5000)
                    val result = getJson("/api/device/pair/status?requestId=$requestId")
                    when (result.optString("status")) {
                        "paired" -> {
                            val deviceId = result.getString("deviceId")
                            getPreferences(MODE_PRIVATE).edit().putString(PAIRED_DEVICE_ID, deviceId).apply()
                            mainHandler.post {
                                pairingStatus.text = "Phone successfully paired. Device ID: $deviceId"
                                pairButton.isEnabled = false
                                mainHandler.post(commandPoll)
                            }
                            paired = true
                            pairingInProgress = false
                            break
                        }
                        "expired" -> {
                            expired = true
                            pairingInProgress = false
                            mainHandler.post {
                                pairingStatus.text = "Pairing code expired. Tap Pair this phone to generate a new code."
                                pairButton.isEnabled = true
                            }
                            break
                        }
                    }
                }
                if (!paired && !expired && !isFinishing) {
                    pairingInProgress = false
                    mainHandler.post {
                        if (!getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) {
                            pairingStatus.text = "Still waiting. Keep the app open and confirm the code in your owner WhatsApp chat."
                            pairButton.isEnabled = true
                        }
                    }
                }
            } catch (error: Exception) {
                pairingInProgress = false
                mainHandler.post {
                    pairingStatus.text = "Pairing failed: ${error.message ?: "network or security error"}"
                    pairButton.isEnabled = true
                }
            }
        }
    }

    private fun pollForCommands() {
        val deviceId = getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null) ?: return
        if (commandPollInProgress || isFinishing) return
        commandPollInProgress = true
        worker.execute {
            try {
                val response = signedRequest("GET", "/api/device/commands/next", null, deviceId)
                val command = response.optJSONObject("command")
                if (command != null && command.optString("command") == "phone_status") {
                    val commandId = command.getString("id")
                    val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                    val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else 0
                    val batteryStatus = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                    val charging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING || batteryStatus == BatteryManager.BATTERY_STATUS_FULL
                    val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
                    val network = connectivity.activeNetwork
                    val caps = network?.let { connectivity.getNetworkCapabilities(it) }
                    val connected = caps != null
                    val networkType = when {
                        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "wifi"
                        caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "mobile"
                        connected -> "other"
                        else -> "none"
                    }
                    val body = JSONObject().put("commandId", commandId).put("batteryPercent", percent).put("charging", charging).put("connected", connected).put("networkType", networkType)
                    signedRequest("POST", "/api/device/commands/result", body, deviceId)
                    mainHandler.post { deviceCommandStatus.text = "Phone status sent securely to Spi_tech." }
                }
            } catch (error: Exception) {
                mainHandler.post { deviceCommandStatus.text = "Phone status connection: " + (error.message ?: "waiting") }
            } finally {
                commandPollInProgress = false
            }
        }
    }

    private fun signedRequest(method: String, path: String, body: JSONObject?, deviceId: String): JSONObject {
        val bodyText = body?.toString() ?: ""
        val timestamp = System.currentTimeMillis().toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val bodyHash = MessageDigest.getInstance("SHA-256").digest(bodyText.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val canonical = listOf(deviceId, timestamp, nonce, method, path, bodyHash).joinToString("\n")
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val privateKey = keyStore.getKey(DEVICE_KEY_ALIAS, null) as java.security.PrivateKey
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(canonical.toByteArray(Charsets.UTF_8))
        val signature = Base64.getEncoder().encodeToString(signer.sign())
        val connection = (URL("$GATEWAY_BASE_URL$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 12000; readTimeout = 12000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Device-Id", deviceId)
            setRequestProperty("X-Device-Timestamp", timestamp)
            setRequestProperty("X-Device-Nonce", nonce)
            setRequestProperty("X-Device-Signature", signature)
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(bodyText.toByteArray(Charsets.UTF_8)) }
            return readResponse(connection)
        } finally { connection.disconnect() }
    }
    private fun getOrCreateDeviceKeyPair(): KeyPair {
        val alias = DEVICE_KEY_ALIAS
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(alias)) {
            val certificate = keyStore.getCertificate(alias)
            val privateKey = keyStore.getKey(alias, null) as java.security.PrivateKey
            return KeyPair(certificate.publicKey, privateKey)
        }
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        generator.initialize(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
        )
        return generator.generateKeyPair()
    }

    private fun postJson(path: String, body: JSONObject): JSONObject {
        val connection = (URL("$GATEWAY_BASE_URL$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            return readResponse(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun getJson(path: String): JSONObject {
        val connection = (URL("$GATEWAY_BASE_URL$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Accept", "application/json")
        }
        try {
            return readResponse(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun readResponse(connection: HttpURLConnection): JSONObject {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val message = try { JSONObject(response).optString("error") } catch (_: Exception) { "" }
            throw IOException(message.ifBlank { "Server returned HTTP $code" })
        }
        return JSONObject(response)
    }

    private fun refreshStatus() {
        fun granted(permission: String) =
            checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        status.text = listOf(
            "Location: " + if (granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) "granted" else "not granted",
            "Contacts: " + if (granted(Manifest.permission.READ_CONTACTS)) "granted" else "not granted",
            "Camera: " + if (granted(Manifest.permission.CAMERA)) "granted" else "not granted",
            "Microphone: " + if (granted(Manifest.permission.RECORD_AUDIO)) "granted" else "not granted",
            "Android version: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
        ).joinToString("\n")
    }

    companion object {
        private const val GATEWAY_BASE_URL = "https://spi-tech-5c59.onrender.com"
        private const val DEVICE_KEY_ALIAS = "abbie_device_identity_v1"
        private const val PAIRED_DEVICE_ID = "paired_device_id"
        private const val REQUEST_LOCATION = 100
        private const val REQUEST_CONTACTS = 101
        private const val REQUEST_CAMERA = 102
        private const val REQUEST_MICROPHONE = 103
        private const val REQUEST_VOICE_INPUT = 104\n        private const val REQUEST_WAKE_MICROPHONE = 105
    }
}
