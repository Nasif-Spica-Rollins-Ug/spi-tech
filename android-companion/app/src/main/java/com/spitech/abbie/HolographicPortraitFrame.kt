package com.spitech.abbie

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.FrameLayout
import kotlin.math.cos
import kotlin.math.sin

/** Animated holographic frame around the real Abbie portrait. */
internal class HolographicPortraitFrame(context: Context) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 4200L
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val pulse = 1f + phase * .025f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.4f * density
        paint.color = 0x9959DDFB.toInt()
        canvas.drawOval(RectF(cx - 112f*density*pulse, cy - 116f*density*pulse,
            cx + 112f*density*pulse, cy + 116f*density*pulse), paint)
        paint.strokeWidth = .9f * density
        paint.color = 0xAA9A71FF.toInt()
        canvas.drawOval(RectF(cx - 121f*density, cy - 108f*density,
            cx + 121f*density, cy + 108f*density), paint)
        paint.style = Paint.Style.FILL
        for (i in 0 until 12) {
            val angle = i * (Math.PI / 6.0) + phase * .18
            val rx = 119f * density
            val ry = 113f * density
            val x = cx + cos(angle).toFloat() * rx
            val y = cy + sin(angle).toFloat() * ry
            paint.color = if (i % 2 == 0) 0xFF66E8F4.toInt() else 0xFFC09AFF.toInt()
            paint.alpha = (125 + 90 * phase).toInt().coerceIn(0, 255)
            canvas.drawCircle(x, y, (1.8f + (i % 3) * .6f) * density, paint)
        }
        val heart = Path().apply {
            val x = cx + 98f * density
            val y = cy + 96f * density
            moveTo(x, y + 8f*density)
            cubicTo(x - 17f*density, y - 2f*density, x - 11f*density, y - 17f*density, x, y - 8f*density)
            cubicTo(x + 11f*density, y - 17f*density, x + 17f*density, y - 2f*density, x, y + 8f*density)
            close()
        }
        paint.color = 0xFFFF7FCB.toInt()
        paint.alpha = 185
        canvas.drawPath(heart, paint)
    }
}
