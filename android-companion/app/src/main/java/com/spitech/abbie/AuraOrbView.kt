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
    private var haloShader: RadialGradient? = null
    private var coreShader: RadialGradient? = null
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private var phase = 0f
    private var mood = "idle"
    private var animator: ValueAnimator? = null

    fun setState(value: String) {
        mood = value
        invalidate()
    }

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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val minDimension = minOf(w, h).toFloat()
        if (minDimension <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val maxRadius = minDimension * 0.322f
        haloShader = RadialGradient(
            cx, cy, maxRadius * 1.80f,
            intArrayOf(0x667D5CFF, 0x3373DFFF, 0x0073DFFF),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        coreShader = RadialGradient(
            cx - maxRadius * 0.25f, cy - maxRadius * 0.32f, maxRadius * 1.5f,
            intArrayOf(0xFFF7F0FF.toInt(), 0xFFBDA7FF.toInt(), 0xFF6D55D9.toInt(), 0xFF153E69.toInt()),
            floatArrayOf(0f, 0.28f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) * (0.31f + phase * 0.012f)
        val haloRadius = radius * (1.72f + phase * 0.08f)

        glow.shader = haloShader
        canvas.drawCircle(cx, cy, haloRadius, glow)

        val primary = when (mood) {
            "listening" -> 0xFF58D6D0.toInt()
            "thinking" -> 0xFFB49AFF.toInt()
            "speaking" -> 0xFF75E0B5.toInt()
            else -> 0xFF8C83F4.toInt()
        }
        val secondary = when (mood) {
            "listening" -> 0xFF63B8F2.toInt()
            "thinking" -> 0xFF8B72DB.toInt()
            "speaking" -> 0xFF4BAF91.toInt()
            else -> 0xFF73BDE0.toInt()
        }
        ring.color = primary
        ring.alpha = (100 + phase * 45).toInt()
        canvas.drawCircle(cx, cy, radius * 1.48f, ring)
        ring.color = secondary
        ring.alpha = 115
        canvas.drawCircle(cx, cy, radius * 1.25f, ring)

        core.shader = coreShader
        canvas.drawCircle(cx, cy, radius, core)
        ring.color = 0x99FFFFFF.toInt()
        ring.alpha = 130
        ring.strokeWidth = dp(1f)
        canvas.drawCircle(cx - radius * 0.16f, cy - radius * 0.19f, radius * 0.72f, ring)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
