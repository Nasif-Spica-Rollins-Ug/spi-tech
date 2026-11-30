package com.spitech.abbie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.abs
import kotlin.math.max

/** Live music visualizer. It draws captured output-session waveform data, not a decorative timer loop. */
internal class MusicVisualizerView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val samples = MusicEffects.waveformSnapshot()
        val bars = 48
        val gap = 3f * density
        val barWidth = (width - gap * (bars - 1)).coerceAtLeast(0f) / bars
        val center = height / 2f
        val maxHeight = height * 0.44f
        for (index in 0 until bars) {
            val sampleIndex = if (samples.isNotEmpty()) index * samples.size / bars else 0
            val level = if (samples.isNotEmpty()) abs(samples[sampleIndex]) else 0f
            val h = max(2f * density, level * maxHeight)
            paint.color = if (level > 0.035f) 0xFF65C9B4.toInt() else 0xFF3B5960.toInt()
            val left = index * (barWidth + gap)
            canvas.drawRoundRect(left, center - h, left + barWidth, center + h, barWidth, barWidth, paint)
        }
    }
}
