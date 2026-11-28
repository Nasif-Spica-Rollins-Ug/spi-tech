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
import java.io.File
import java.io.FileOutputStream
import java.net.URL

/**
 * Abbie's offline speaking voice.
 * The compact Kitten model is downloaded once into app-private storage,
 * rather than being bundled into the APK.
 */
object AbbieVoiceEngine {
    private const val MODEL_BASE =
        "https://huggingface.co/csukuangfj/kitten-nano-en-v0_1-fp16/resolve/main/"
    private const val MODEL_FOLDER = "abbie-kitten-female"
    private const val LEXICON_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/lexicon-en-us.txt"

    @Volatile private var engine: OfflineTts? = null
    private val lock = Any()

    fun isReady(): Boolean = engine != null

    fun prepare(context: Context, onStatus: (String) -> Unit): Boolean {
        synchronized(lock) {
            if (engine != null) return true

            val modelDir = File(context.filesDir, "abbie-voice/$MODEL_FOLDER")
            val modelFile = File(modelDir, "model.fp16.onnx")
            val voicesFile = File(modelDir, "voices.bin")
            val tokensFile = File(modelDir, "tokens.txt")
            val lexiconFile = File(modelDir, "lexicon-en-us.txt")
            modelDir.mkdirs()

            if (!modelFile.isFile || modelFile.length() < 1_000_000L) {
                onStatus("Downloading Abbie's voice · model")
                download("$MODEL_BASE/model.fp16.onnx", modelFile) { downloaded ->
                    onStatus("Downloading Abbie's voice · @@MB@@ MB".replace("@@MB@@", (downloaded / (1024 * 1024)).toString()))
                }
            }
            if (!voicesFile.isFile) {
                onStatus("Finishing Abbie's voice setup…")
                download("$MODEL_BASE/voices.bin", voicesFile) {}
            }
            if (!tokensFile.isFile) {
                onStatus("Finishing Abbie's voice setup…")
                download("$MODEL_BASE/tokens.txt", tokensFile) {}
            }

            if (!lexiconFile.isFile || lexiconFile.length() < 100_000L) {
                onStatus("Downloading Abbie's pronunciation dictionary…")
                download(LEXICON_URL, lexiconFile) {}
            }

            onStatus("Preparing Abbie's voice…")
            val kitten = OfflineTtsKittenModelConfig(
                model = modelFile.absolutePath,
                voices = voicesFile.absolutePath,
                tokens = tokensFile.absolutePath,
                lexicon = lexiconFile.absolutePath
            )
            val model = OfflineTtsModelConfig(
                kitten = kitten,
                numThreads = 1,
                debug = false
            )
            engine = OfflineTts(config = OfflineTtsConfig(model = model))
            return true
        }
    }

    private fun download(url: String, destination: File, onProgress: (Long) -> Unit) {
        val partial = File(destination.parentFile, destination.name + ".part")
        try {
            val connection = URL(url).openConnection().apply {
                connectTimeout = 20000
                readTimeout = 60000
                useCaches = false
            }
            connection.getInputStream().use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    var lastUpdate = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        total += count
                        if (total - lastUpdate >= 4L * 1024L * 1024L) {
                            onProgress(total)
                            lastUpdate = total
                        }
                    }
                    output.fd.sync()
                }
            }
            check(partial.isFile && partial.length() > 0L) { "Voice download was empty." }
            destination.delete()
            check(partial.renameTo(destination)) { "Could not save Abbie's voice model." }
        } catch (error: Exception) {
            partial.delete()
            throw error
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
