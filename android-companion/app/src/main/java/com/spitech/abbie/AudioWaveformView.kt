package com.spitech.abbie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/**
 * Audio-reactive waveform driven by Android SpeechRecognizer RMS callbacks.
 * It intentionally does not run a decorative timer animation when there is no audio.
 */
internal class AudioWaveformView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barBounds = RectF()
    private val density = resources.displayMetrics.density
    private var amplitude = 0f
    private var listening = false

    fun setListening(active: Boolean) {
        listening = active
        if (!active) amplitude = 0f
        invalidate()
    }

    fun setRmsLevel(rmsDb: Float) {
        if (!listening) return
        val normalized = ((rmsDb + 2f) / 14f).coerceIn(0f, 1f)
        amplitude = (amplitude * 0.28f + normalized * 0.72f).coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val count =  thirtyOne
        val centerY = height / 2f
        val gap = 3.5f * density
        val barWidth = ((width - paddingLeft - paddingRight) - gap * (count - 1)) / count
        val maxHeight = height * 0.42f
        val activeColor = 0xFF69D6C2.toInt()
        val idleColor = 0xFF596273.toInt()
        paint.color = if (listening && amplitude > 0.015f) activeColor else idleColor
        paint.style = Paint.Style.FILL
        for (i in 0 until count) {
            val distance = abs(i - (count - 1) / 2f) / ((count - 1) / 2f)
            val envelope = 0.24f + (1f - distance) * 0.76f
            val ripple = 0.30f + 0.70f * abs(sin(i * 0.72f))
            val liveHeight = maxHeight * (0.035f + amplitude * envelope * ripple)
            val h = if (listening) liveHeight else 3f * density
            val left = paddingLeft + i * (barWidth + gap)
            barBounds.set(left, centerY - h, left + barWidth, centerY + h)
            canvas.drawRoundRect(barBounds, barWidth / 2f, barWidth / 2f, paint)
        }
    }

    private companion object {
        const val thirtyOne = 31
    }
}
