package com.spitech.abbie

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URL

/**
 * Abbie's own offline speaking voice.
 * The lightweight Piper Amy voice is downloaded once into app-private storage.
 * It is not packed into the APK, so it does not inflate the install size.
 */
object AbbieVoiceEngine {
    private const val MODEL_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kitten-nano-en-v0_1-fp16.tar.bz2"
    private const val MODEL_FOLDER = "abbie-kitten-female"

    @Volatile private var engine: OfflineTts? = null
    private val lock = Any()

    fun isReady(): Boolean = engine != null

    fun prepare(context: Context, onStatus: (String) -> Unit): Boolean {
        synchronized(lock) {
            if (engine != null) return true

            val root = File(context.filesDir, "abbie-voice")
            val modelDir = File(root, MODEL_FOLDER)
            val modelFile = File(modelDir, "model.fp16.onnx")
            val tokensFile = File(modelDir, "tokens.txt")
            val espeakDir = File(modelDir, "espeak-ng-data")

            if (!modelFile.isFile || !tokensFile.isFile || !espeakDir.isDirectory) {
                root.mkdirs()
                val archive = File(root, "voice.tar.bz2.part")
                val staging = File(root, "extracting")
                onStatus("Downloading Abbie's natural voice…")
                try {
                    val connection = URL(MODEL_URL).openConnection().apply {
                        connectTimeout = 20000
                        readTimeout = 60000
                        useCaches = false
                    }
                    connection.getInputStream().use { input ->
                        FileOutputStream(archive).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            var lastUpdate = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                total += count
                                if (total - lastUpdate >= 4L * 1024L * 1024L) {
                                    onStatus("Downloading Abbie's voice · @@MB@@ MB".replace("@@MB@@", (total / (1024 * 1024)).toString()))
                                    lastUpdate = total
                                }
                            }
                            output.fd.sync()
                        }
                    }

                    staging.deleteRecursively()
                    staging.mkdirs()
                    BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive))).use { bz ->
                        TarArchiveInputStream(bz).use { tar ->
                            var entry = tar.nextTarEntry
                            while (entry != null) {
                                val parts = entry.name.replace('\\', '/')
                                    .split('/')
                                    .filter { it.isNotBlank() && it != "." }
                                val relative = parts.drop(1).joinToString(File.separator)
                                if (relative.isNotBlank()) {
                                    val destination = File(staging, relative)
                                    val safeRoot = staging.canonicalPath + File.separator
                                    require(destination.canonicalPath.startsWith(safeRoot)) {
                                        "Invalid voice archive path"
                                    }
                                    if (entry.isDirectory) {
                                        destination.mkdirs()
                                    } else if (entry.isFile) {
                                        destination.parentFile?.mkdirs()
                                        FileOutputStream(destination).use { tar.copyTo(it) }
                                    }
                                }
                                entry = tar.nextTarEntry
                            }
                        }
                    }

                    check(File(staging, "model.fp16.onnx").isFile) {
                        "The voice model was missing from the download."
                    }
                    check(File(staging, "tokens.txt").isFile) {
                        "The voice tokens were missing from the download."
                    }
                    check(File(staging, "espeak-ng-data").isDirectory) {
                        "The voice phoneme data was missing from the download."
                    }

                    modelDir.deleteRecursively()
                    check(staging.renameTo(modelDir)) { "Could not install Abbie's voice files." }
                    archive.delete()
                } catch (error: Exception) {
                    archive.delete()
                    staging.deleteRecursively()
                    throw error
                }
            }

            onStatus("Preparing Abbie's voice…")
            val kitten = OfflineTtsKittenModelConfig(
                model = modelFile.absolutePath,
                voices = File(modelDir, "voices.bin").absolutePath,
                tokens = tokensFile.absolutePath,
                dataDir = espeakDir.absolutePath
            )
            check(File(modelDir, "voices.bin").isFile) { "Abbie's voice profiles were missing." }
            val model = OfflineTtsModelConfig(
                kitten = kitten,
                numThreads = 1,
                debug = false
            )
            engine = OfflineTts(config = OfflineTtsConfig(model = model))
            return true
        }
    }

    fun speak(text: String) {
        val audio = synchronized(lock) {
            val current = engine ?: return
            current.generateWithConfigAndCallback(
                text = text,
                config = GenerationConfig(sid = 1, speed = 1.0f, silenceScale = 0.2f),
                callback = { 1 }
            )
        }

        val sampleRate = audio.sampleRate
        if (audio.samples.isEmpty() || sampleRate <= 0) return
        val pcm = ShortArray(audio.samples.size) { index ->
            (audio.samples[index].coerceIn(-1.0f, 1.0f) * 32767.0f).toInt().toShort()
        }
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuffer, 8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        try {
            check(track.state == AudioTrack.STATE_INITIALIZED) { "Audio output could not start." }
            track.play()
            var offset = 0
            while (offset < pcm.size) {
                val count = minOf(4096, pcm.size - offset)
                val written = track.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING)
                check(written > 0) { "Audio output was interrupted." }
                offset += written
            }
            while (track.playbackHeadPosition < pcm.size && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                Thread.sleep(20)
            }
        } finally {
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
            } catch (_: Exception) {}
            track.release()
        }
    }

    fun release() {
        synchronized(lock) {
            try { engine?.release() } catch (_: Exception) {}
            engine = null
        }
    }
}
