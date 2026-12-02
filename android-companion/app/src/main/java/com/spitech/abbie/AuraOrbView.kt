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
    private val coreShaders = mutableMapOf<String, RadialGradient>()
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private var phase = 0f
    private var audioLevel = 0f
    private var mood = "idle"
    private var animator: ValueAnimator? = null

    fun setState(value: String) {
        mood = value
        invalidate()
    }

    /** Live microphone or TTS amplitude; zero means no active audio input. */
    fun setAudioLevel(value: Float) {
        audioLevel = value.coerceIn(0f, 1f)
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
        audioLevel = 0f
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
        val coreCenterX = cx - maxRadius * 0.25f
        val coreCenterY = cy - maxRadius * 0.32f
        val coreRadius = maxRadius * 1.5f
        val stops = floatArrayOf(0f, 0.28f, 0.68f, 1f)
        coreShaders["listening"] = RadialGradient(coreCenterX, coreCenterY, coreRadius,
            intArrayOf(0xFFF0FFFF.toInt(), 0xFF8FE9E3.toInt(), 0xFF329BB5.toInt(), 0xFF153E69.toInt()), stops, Shader.TileMode.CLAMP)
        coreShaders["thinking"] = RadialGradient(coreCenterX, coreCenterY, coreRadius,
            intArrayOf(0xFFF7F0FF.toInt(), 0xFFD1BFFF.toInt(), 0xFF8066D8.toInt(), 0xFF35265F.toInt()), stops, Shader.TileMode.CLAMP)
        coreShaders["speaking"] = RadialGradient(coreCenterX, coreCenterY, coreRadius,
            intArrayOf(0xFFF0FFF8.toInt(), 0xFF9BE8C8.toInt(), 0xFF389E83.toInt(), 0xFF164B48.toInt()), stops, Shader.TileMode.CLAMP)
        coreShaders["idle"] = RadialGradient(coreCenterX, coreCenterY, coreRadius,
            intArrayOf(0xFFF7F0FF.toInt(), 0xFFBDA7FF.toInt(), 0xFF6D55D9.toInt(), 0xFF153E69.toInt()), stops, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) * (0.31f + phase * 0.012f + audioLevel * 0.035f)
        val haloRadius = radius * (1.72f + phase * 0.08f + audioLevel * 0.16f)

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
        ring.alpha = (100 + phase * 45 + audioLevel * 65).toInt()
        canvas.drawCircle(cx, cy, radius * 1.48f, ring)
        ring.color = secondary
        ring.alpha = 115
        canvas.drawCircle(cx, cy, radius * 1.25f, ring)

        core.shader = coreShaders[mood] ?: coreShaders["idle"]
        canvas.drawCircle(cx, cy, radius * (1f + audioLevel * .035f), core)
        ring.color = 0x99FFFFFF.toInt()
        ring.alpha = 130
        ring.strokeWidth = dp(1f)
        canvas.drawCircle(cx - radius * 0.16f, cy - radius * 0.19f, radius * 0.72f, ring)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
