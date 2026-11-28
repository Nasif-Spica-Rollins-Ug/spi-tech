package com.spitech.abbie

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator

/** A lightweight, animated aura mark designed for low-memory devices. */
class AuraOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private var phase = 0f
    private var animator: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 3200L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) * (0.31f + phase * 0.012f)
        val haloRadius = radius * (1.72f + phase * 0.08f)

        glow.shader = RadialGradient(
            cx, cy, haloRadius,
            intArrayOf(0x667D5CFF, 0x3373DFFF, 0x0073DFFF),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, haloRadius, glow)
        glow.shader = null

        ring.color = 0x667CE8FF
        ring.alpha = (100 + phase * 45).toInt()
        canvas.drawCircle(cx, cy, radius * 1.48f, ring)
        ring.color = 0x667D5CFF
        ring.alpha = 115
        canvas.drawCircle(cx, cy, radius * 1.25f, ring)

        core.shader = RadialGradient(
            cx - radius * 0.25f, cy - radius * 0.32f, radius * 1.5f,
            intArrayOf(0xFFF7F0FF.toInt(), 0xFFBDA7FF.toInt(), 0xFF6D55D9.toInt(), 0xFF153E69.toInt()),
            floatArrayOf(0f, 0.28f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, core)
        core.shader = null
        ring.color = 0x99FFFFFF.toInt()
        ring.alpha = 130
        ring.strokeWidth = dp(1f)
        canvas.drawCircle(cx - radius * 0.16f, cy - radius * 0.19f, radius * 0.72f, ring)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
