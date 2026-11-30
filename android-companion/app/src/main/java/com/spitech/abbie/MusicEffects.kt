package com.spitech.abbie

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.media.audiofx.Visualizer
import android.content.Context
import kotlin.math.abs

/**
 * Optional device audio effects attached to Abbie's active Media3 audio session.
 * Some Android audio HALs do not expose every effect; failures are handled gracefully.
 */
object MusicEffects {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var visualizer: Visualizer? = null
    @Volatile private var waveform: FloatArray = FloatArray(0)
    private var sessionId: Int = 0
    @Volatile var selectedPreset: String = "Flat"
        private set

    @Synchronized fun attach(id: Int, context: Context) {
        if (id <= 0 || sessionId == id) return
        release()
        sessionId = id
        try { equalizer = Equalizer(0, id).apply { enabled = true } } catch (_: Exception) { equalizer = null }
        try { bassBoost = BassBoost(0, id).apply { enabled = true } } catch (_: Exception) { bassBoost = null }
        try { virtualizer = Virtualizer(0, id).apply { enabled = true } } catch (_: Exception) { virtualizer = null }
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try {
                val captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
                visualizer = Visualizer(id).apply {
                    this.captureSize = captureSize
                    setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(effect: Visualizer?, data: ByteArray?, samplingRate: Int) {
                            if (data != null) waveform = FloatArray(data.size) { index -> ((data[index].toInt() and 0xFF) - 128) / 128f }
                        }
                        override fun onFftDataCapture(effect: Visualizer?, data: ByteArray?, samplingRate: Int) { }
                    }, (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(5000), true, false)
                    enabled = true
                }
            } catch (_: Exception) { visualizer = null; waveform = FloatArray(0) }
        }
        applyPreset(selectedPreset)
    }

    @Synchronized fun applyPreset(name: String) {
        selectedPreset = name
        val curves = mapOf(
            "Flat" to floatArrayOf(0f, 0f, 0f, 0f, 0f),
            "Hip-Hop" to floatArrayOf(6f, 4f, -1f, 3f, 4f),
            "Rock" to floatArrayOf(4f, 2f, -1f, 4f, 5f),
            "Pop" to floatArrayOf(2f, 3f, 1f, 2f, 3f),
            "Dance" to floatArrayOf(6f, 3f, 0f, 4f, 5f),
            "R&B" to floatArrayOf(5f, 3f, 1f, 2f, 2f),
            "Jazz" to floatArrayOf(3f, 1f, 0f, 2f, 3f),
            "Classical" to floatArrayOf(1f, 0f, 1f, 2f, 3f),
            "Vocal" to floatArrayOf(-2f, 0f, 4f, 3f, 1f)
        )
        val curve = curves[name] ?: curves["Flat"]!!
        try {
            val eq = equalizer ?: return
            val range = eq.bandLevelRange
            val count = eq.numberOfBands.toInt()
            for (i in 0 until count) {
                val hz = eq.getCenterFreq(i.toShort()).toFloat() / 1000f
                val slot = when {
                    hz < 120f -> 0
                    hz < 500f -> 1
                    hz < 2000f -> 2
                    hz < 8000f -> 3
                    else -> 4
                }
                val millibels = (curve[slot] * 100f).toInt()
                val level = millibels.coerceIn(range[0].toInt(), range[1].toInt()).toShort()
                eq.setBandLevel(i.toShort(), level)
            }
            eq.enabled = true
        } catch (_: Exception) { }
        try {
            bassBoost?.let {
                val strength = when (name) {
                    "Hip-Hop", "Dance" -> 850
                    "Rock", "R&B" -> 650
                    "Pop" -> 500
                    else -> 250
                }
                it.setStrength(strength.toShort())
                it.enabled = name != "Flat" && name != "Classical" && name != "Vocal"
            }
        } catch (_: Exception) { }
        try {
            virtualizer?.let {
                it.setStrength(if (name == "Classical" || name == "Jazz") 450.toShort() else 250.toShort())
                it.enabled = name != "Flat"
            }
        } catch (_: Exception) { }
    }

    fun waveformSnapshot(): FloatArray = waveform.copyOf()

    @Synchronized fun release() {
        try { equalizer?.release() } catch (_: Exception) { }
        try { bassBoost?.release() } catch (_: Exception) { }
        try { virtualizer?.release() } catch (_: Exception) { }
        try { visualizer?.enabled = false; visualizer?.release() } catch (_: Exception) { }
        waveform = FloatArray(0)
        equalizer = null
        bassBoost = null
        virtualizer = null
        visualizer = null
        sessionId = 0
    }
}
