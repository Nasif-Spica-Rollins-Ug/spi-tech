package com.spitech.abbie

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import java.text.DecimalFormat
import kotlin.math.cos
import kotlin.math.sin

/** Animated holographic three-metric aura. Draws locally and stays lightweight. */
internal class FloatingAuraClockView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val bounds = RectF()
    private var outerGlowShader: RadialGradient? = null
    private var centerGlowShader: RadialGradient? = null
    private val prefs = context.getSharedPreferences("floating_aura", Context.MODE_PRIVATE)
    private var battery = -1
    private var mobileBytes = -1L
    private var signal = -1
    private var sizeMode = 0
    private var phase = 0f
    private var animator: ValueAnimator? = null

    fun update(batteryPercent: Int, mobileDataBytes: Long, signalLevel: Int) {
        battery = batteryPercent
        mobileBytes = mobileDataBytes
        signal = signalLevel
        invalidate()
    }

    fun setSizeMode(mode: Int) {
        sizeMode = mode.coerceIn(0, 2)
        requestLayout()
        invalidate()
    }

    fun sizeMode(): Int = sizeMode

    override fun performClick(): Boolean {
        super.performClick()
        return true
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

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val base = (when (sizeMode) { 0 -> 104; 1 -> 124; else -> 148 }) * density
        setMeasuredDimension(base.toInt(), base.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val outer = minOf(w, h) * .475f
        if (outer <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        outerGlowShader = RadialGradient(cx, cy, outer * 1.28f,
            intArrayOf(0x553B4DFF, 0x3322CFFF, 0x003D1D80),
            floatArrayOf(0f, .66f, 1f), Shader.TileMode.CLAMP)
        centerGlowShader = RadialGradient(cx - outer * .04f, cy - outer * .05f, outer * .20f,
            intArrayOf(0xFFF9F5FF.toInt(), 0xFFB78CFF.toInt(), 0xFF4B55C8.toInt()),
            null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val outer = minOf(width, height) * .475f

        paint.style = Paint.Style.FILL
        paint.shader = outerGlowShader
        canvas.drawCircle(cx, cy, outer * 1.28f, paint)
        paint.shader = null
        paint.color = 0xE9081024.toInt()
        canvas.drawCircle(cx, cy, outer, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * density
        paint.color = 0xFF8B4DFF.toInt()
        canvas.drawCircle(cx, cy, outer * .98f, paint)
        paint.strokeWidth = (2.2f + phase * 1.1f) * density
        paint.color = 0x885A8CFF.toInt()
        canvas.drawCircle(cx, cy, outer * (.93f + phase * .015f), paint)
        paint.strokeWidth = .8f * density
        paint.color = 0xAA28E7FF.toInt()
        canvas.drawCircle(cx, cy, outer * .84f, paint)

        if (prefs.getBoolean("show_ring_aura", true)) {
            canvas.save()
            canvas.rotate(-24f + phase * 8f, cx, cy)
            bounds.set(cx - outer * .79f, cy - outer * .31f, cx + outer * .79f, cy + outer * .31f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.15f * density
            paint.color = 0xCC26DFFF.toInt()
            canvas.drawOval(bounds, paint)
            paint.color = 0x997C4DFF.toInt()
            bounds.inset(0f, outer * .055f)
            canvas.drawOval(bounds, paint)
            canvas.restore()
        }

        if (prefs.getBoolean("show_particles", true)) {
            paint.style = Paint.Style.FILL
            for (i in 0 until 9) {
                val angle = Math.toRadians((i * 40.0) + phase * 22.0)
                val radius = outer * (if (i % 2 == 0) .91f else .73f)
                val x = cx + cos(angle).toFloat() * radius
                val y = cy + sin(angle).toFloat() * radius
                paint.color = if (i % 3 == 0) 0xFFFF7BEA.toInt() else 0xFF63E8FF.toInt()
                paint.alpha = (110 + phase * 120).toInt().coerceIn(0, 230)
                canvas.drawCircle(x, y, (if (i % 3 == 0) 1.8f else 1.15f) * density, paint)
            }
            paint.alpha = 255
        }

        paint.style = Paint.Style.FILL
        paint.color = 0xCC0B1730.toInt()
        canvas.drawCircle(cx, cy, outer * .69f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * density
        paint.color = 0x6659CFFF
        canvas.drawCircle(cx, cy, outer * .66f, paint)

        val dial = outer * .61f
        val batteryAngle = if (battery >= 0) battery.coerceIn(0, 100) / 100f * 360f - 90f else -90f
        val dataFraction = if (mobileBytes >= 0) (mobileBytes % (1024L * 1024L * 1024L)).toFloat() / (1024f * 1024f * 1024f) else 0f
        val signalAngle = if (signal >= 0) signal.coerceIn(0, 4) / 4f * 270f - 135f else -90f
        if (prefs.getBoolean("show_battery_hand", true)) drawHand(canvas, cx, cy, dial * .53f, batteryAngle, 3.1f * density, 0xFFFFC36B.toInt())
        if (prefs.getBoolean("show_data_hand", true)) drawHand(canvas, cx, cy, dial * .78f, dataFraction * 360f - 90f, 2.5f * density, 0xFF35E5FF.toInt())
        if (prefs.getBoolean("show_signal_hand", true)) drawHand(canvas, cx, cy, dial, signalAngle, 1.8f * density, 0xFFC38AFF.toInt())

        paint.style = Paint.Style.FILL
        paint.shader = centerGlowShader
        canvas.drawCircle(cx, cy, outer * .16f, paint)
        paint.shader = null
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        paint.textSize = outer * .20f
        paint.color = 0xFF10142B.toInt()
        canvas.drawText("A", cx, cy + outer * .075f, paint)
        paint.textSize = outer * .105f
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        paint.color = 0xFFF2F2FF.toInt()
        canvas.drawText("ABBIE", cx, cy - outer * .34f, paint)
        paint.textSize = outer * .078f
        paint.color = 0xFFB9C7E8.toInt()
        canvas.drawText("AURA ACTIVE", cx, cy + outer * .39f, paint)

        if (prefs.getBoolean("show_heart_aura", true)) drawHeart(canvas, cx + outer * .56f, cy - outer * .49f, outer * .085f)

        paint.textSize = outer * .075f
        paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        paint.color = 0xFFE6E9FF.toInt()
        val bat = if (battery >= 0) "$battery%" else "—"
        val data = if (mobileBytes >= 0) formatBytes(mobileBytes) else "—"
        val sig = if (signal >= 0) "${signal.coerceIn(0, 4)}/4" else "—"
        canvas.drawText("BAT $bat  ·  DATA $data  ·  SIG $sig", cx, cy + outer * .82f, paint)
    }

    private fun drawHand(canvas: Canvas, cx: Float, cy: Float, length: Float, angle: Float, stroke: Float, color: Int) {
        val radians = Math.toRadians(angle.toDouble())
        val x = cx + cos(radians).toFloat() * length
        val y = cy + sin(radians).toFloat() * length
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = stroke + density
        paint.color = (color and 0x00FFFFFF) or 0x44000000
        canvas.drawLine(cx, cy, x, y, paint)
        paint.strokeWidth = stroke
        paint.color = color
        canvas.drawLine(cx, cy, x, y, paint)
    }

    private fun drawHeart(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val path = Path().apply {
            moveTo(cx, cy + size)
            cubicTo(cx - size * 2.0f, cy - size * .2f, cx - size, cy - size * 1.7f, cx, cy - size * .65f)
            cubicTo(cx + size, cy - size * 1.7f, cx + size * 2.0f, cy - size * .2f, cx, cy + size)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.4f * density
        paint.color = 0xFFFF6EE8.toInt()
        canvas.drawPath(path, paint)
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("K", "M", "G", "T")
        var value = bytes.toDouble()
        var index = -1
        do { value /= 1024.0; index++ } while (value >= 1024.0 && index < units.lastIndex)
        return DecimalFormat("0.0").format(value) + units[index]
    }
}