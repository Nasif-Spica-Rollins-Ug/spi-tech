package com.spitech.abbie

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executors

/** Optional online neural speech. It uses Wi-Fi only and falls back silently to Android TTS. */
internal object AbbieOnlineSpeech {
    private const val BASE_URL = "https://spi-tech-5c59.onrender.com"
    private const val PATH = "/api/device/speech/synthesize"
    private const val DEVICE_KEY_ALIAS = "abbie_device_identity_v1"
    private const val PAIRED_DEVICE_ID = "paired_device_id"
    private const val MAX_AUDIO_BYTES = 2 * 1024 * 1024
    private const val MAX_CACHE_BYTES = 8L * 1024 * 1024
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "abbie-online-speech").apply { isDaemon = true }
    }

    fun synthesize(context: Context, text: String, callback: (File?) -> Unit) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("abbie_online_voice_wifi_enabled", true) || text.isBlank()) {
            main.post { callback(null) }
            return
        }
        val deviceId = app.getSharedPreferences("abbie_device_gateway", Context.MODE_PRIVATE)
            .getString(PAIRED_DEVICE_ID, null)
        if (deviceId.isNullOrBlank()) {
            main.post { callback(null) }
            return
        }

        val rate = prefs.getInt("abbie_tts_speech_rate_percent", 98).coerceIn(50, 150)
        val pitch = prefs.getInt("abbie_tts_pitch_percent", 118).coerceIn(50, 150)
        val cacheKey = sha256("asili-v1|$rate|$pitch|$text")
        // filesDir survives ordinary APK updates and Android cache cleanup.
        val directory = File(app.filesDir, "abbie-online-voice")
        val cached = File(directory, "$cacheKey.ogg")
        if (cached.isFile && cached.length() > 100L) {
            cached.setLastModified(System.currentTimeMillis())
            main.post { callback(cached) }
            return
        }
        if (!isValidatedWifi(app)) {
            main.post { callback(null) }
            return
        }

        worker.execute {
            var result: File? = null
            try {
                if (!directory.exists() && !directory.mkdirs()) throw IllegalStateException("Cannot create speech cache.")
                val body = JSONObject()
                    .put("text", text.take(1200))
                    .put("ratePercent", rate)
                    .put("pitchPercent", pitch)
                    .toString()
                val audio = signedPost(body, deviceId)
                if (audio.size < 100 || audio.size > MAX_AUDIO_BYTES ||
                    String(audio, 0, 4, Charsets.US_ASCII) != "OggS") {
                    throw IllegalStateException("Invalid online speech audio.")
                }
                val temporary = File(directory, "$cacheKey.tmp")
                FileOutputStream(temporary).use { it.write(audio) }
                if (cached.exists()) cached.delete()
                if (!temporary.renameTo(cached)) {
                    temporary.copyTo(cached, overwrite = true)
                    temporary.delete()
                }
                cached.setLastModified(System.currentTimeMillis())
                trimCache(directory, cached)
                result = cached
            } catch (_: Exception) {
                result = null
            }
            val completed = result
            main.post { callback(completed) }
        }
    }

    private fun isValidatedWifi(context: Context): Boolean {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    private fun signedPost(body: String, deviceId: String): ByteArray {
        val timestamp = System.currentTimeMillis().toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val bodyHash = sha256(body)
        val canonical = listOf(deviceId, timestamp, nonce, "POST", PATH, bodyHash).joinToString("\n")
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val privateKey = keyStore.getKey(DEVICE_KEY_ALIAS, null) as java.security.PrivateKey
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(canonical.toByteArray(Charsets.UTF_8))
        val signature = Base64.getEncoder().encodeToString(signer.sign())
        val connection = (URL(BASE_URL + PATH).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 35000
            doOutput = true
            setRequestProperty("Accept", "audio/ogg")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("X-Device-Id", deviceId)
            setRequestProperty("X-Device-Timestamp", timestamp)
            setRequestProperty("X-Device-Nonce", nonce)
            setRequestProperty("X-Device-Signature", signature)
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("Online speech HTTP " + connection.responseCode + ".")
            }
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_AUDIO_BYTES) throw IllegalStateException("Online speech response too large.")
                    output.write(buffer, 0, count)
                }
            }
            return output.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private fun trimCache(directory: File, keep: File) {
        val files = directory.listFiles()?.filter { it.isFile && it.extension == "ogg" }
            ?.sortedBy { it.lastModified() }.orEmpty()
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= MAX_CACHE_BYTES) break
            if (file.absolutePath == keep.absolutePath) continue
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
