package com.spitech.abbie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import java.text.DecimalFormat
import kotlin.math.cos
import kotlin.math.sin

/**
 * A readable, static three-hand dashboard.
 * Gold = battery percentage; cyan = mobile data used since boot (one-GB dial);
 * violet = cellular signal strength (0–4). No decorative idle animation.
 */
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
    private var sizeMode = 1

    init {
        isFocusable = true
        isClickable = true
        contentDescription = "Abbie floating aura dashboard. Gold hand is battery percentage. Cyan hand is mobile data used since boot on a one gigabyte scale. Violet hand is cellular signal from zero to four bars. Tap to open aura settings. Drag to move and snap to a screen edge."
    }

    fun update(batteryPercent: Int, mobileDataBytes: Long, signalLevel: Int) {
        battery = batteryPercent
        mobileBytes = mobileDataBytes
        signal = signalLevel
        val batteryText = if (battery >= 0) "$battery%" else "unavailable"
        val dataText = if (mobileBytes >= 0) formatBytes(mobileBytes) else "unavailable"
        val signalText = if (signal >= 0) "${signal.coerceIn(0, 4)} of 4 bars" else "unavailable"
        val visibleHands = listOf(
            "battery" to prefs.getBoolean("show_battery_hand", true),
            "mobile data" to prefs.getBoolean("show_data_hand", true),
            "cellular signal" to prefs.getBoolean("show_signal_hand", true)
        ).filter { it.second }.joinToString(", ") { it.first }
        contentDescription = "Abbie floating aura dashboard. Visible hands: $visibleHands. Battery: $batteryText. Mobile data since boot: $dataText; the cyan hand shows progress through each one gigabyte. Cellular signal: $signalText. Tap to open aura settings. Drag to move and snap to a screen edge."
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

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val base = (when (sizeMode) { 0 -> 120; 1 -> 144; else -> 168 }) * density
        setMeasuredDimension(base.toInt(), base.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val outer = minOf(w, h) * .47f
        if (outer <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        outerGlowShader = RadialGradient(cx, cy, outer * 1.25f,
            intArrayOf(0x5566CFC0, 0x333C7E86, 0x003D1D20),
            floatArrayOf(0f, .66f, 1f), Shader.TileMode.CLAMP)
        centerGlowShader = RadialGradient(cx - outer * .04f, cy - outer * .05f, outer * .20f,
            intArrayOf(0xFFEAF7F5.toInt(), 0xFF70D9C8.toInt(), 0xFF365B65.toInt()),
            null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val outer = minOf(width, height) * .47f

        paint.style = Paint.Style.FILL
        paint.shader = outerGlowShader
        canvas.drawCircle(cx, cy, outer * 1.25f, paint)
        paint.shader = null
        val shapeMode = prefs.getInt("shape_mode", 0).coerceIn(0, 2)
        val batteryColor = prefs.getInt("color_battery", COLOR_BATTERY)
        val dataColor = prefs.getInt("color_data", COLOR_DATA)
        val signalColor = prefs.getInt("color_signal", COLOR_SIGNAL)
        val ringColor = prefs.getInt("color_ring", COLOR_RING)
        paint.color = 0xE9081018.toInt()
        drawFrame(canvas, cx, cy, outer, shapeMode, Paint.Style.FILL)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * density
        paint.color = ringColor
        drawFrame(canvas, cx, cy, outer * .96f, shapeMode, Paint.Style.STROKE)
        paint.color = 0xAAA9C0C9.toInt()
        drawFrame(canvas, cx, cy, outer * .84f, shapeMode, Paint.Style.STROKE)

        if (prefs.getBoolean("show_ring_aura", true)) {
            paint.color = ringColor
            paint.strokeWidth = 1.1f * density
            bounds.set(cx - outer * .78f, cy - outer * .30f, cx + outer * .78f, cy + outer * .30f)
            canvas.drawOval(bounds, paint)
            paint.color = 0x66A9C0C9
            bounds.inset(0f, outer * .07f)
            canvas.drawOval(bounds, paint)
        }

        val dial = outer * .61f
        paint.color = 0xAAFFFFFF.toInt()
        paint.strokeWidth = .8f * density
        for (index in 0 until 12) {
            val angle = Math.toRadians(index * 30.0 - 90.0)
            val inner = outer * .72f
            val edge = outer * .80f
            canvas.drawLine(
                cx + cos(angle).toFloat() * inner,
                cy + sin(angle).toFloat() * inner,
                cx + cos(angle).toFloat() * edge,
                cy + sin(angle).toFloat() * edge,
                paint
            )
        }

        val batteryAngle = if (battery >= 0) battery.coerceIn(0, 100) / 100f * 360f - 90f else -90f
        val dataFraction = if (mobileBytes >= 0) {
            (mobileBytes % BYTES_PER_GIGABYTE).toFloat() / BYTES_PER_GIGABYTE.toFloat()
        } else 0f
        val signalAngle = if (signal >= 0) signal.coerceIn(0, 4) / 4f * 270f - 135f else -90f
        val showBattery = prefs.getBoolean("show_battery_hand", true)
        val showData = prefs.getBoolean("show_data_hand", true)
        val showSignal = prefs.getBoolean("show_signal_hand", true)
        if (showBattery && battery >= 0) {
            drawHand(canvas, cx, cy, dial * .48f, batteryAngle, 3.1f * density, batteryColor)
        }
        if (showData && mobileBytes >= 0) {
            drawHand(canvas, cx, cy, dial * .72f, dataFraction * 360f - 90f, 2.5f * density, dataColor)
        }
        if (showSignal && signal >= 0) {
            drawHand(canvas, cx, cy, dial, signalAngle, 1.8f * density, signalColor)
        }

        paint.style = Paint.Style.FILL
        paint.shader = centerGlowShader
        canvas.drawCircle(cx, cy, outer * .15f, paint)
        paint.shader = null
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        paint.textSize = outer * .19f
        paint.color = 0xFF101820.toInt()
        canvas.drawText("A", cx, cy + outer * .07f, paint)

        paint.textSize = outer * .15f
        paint.color = 0xFFEAF2F4.toInt()
        canvas.drawText("ABBIE", cx, cy - outer * .57f, paint)

        val legendY = cy + outer * .55f
        val valueY = cy + outer * .76f
        val labelSize = outer * .105f
        paint.textSize = labelSize
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        if (showBattery) {
            drawLegend(canvas, cx - outer * .58f, legendY, "BATTERY", batteryColor)
            drawMetricValue(canvas, cx - outer * .58f, valueY, if (battery >= 0) "$battery%" else "—", COLOR_BATTERY)
        }
        if (showData) {
            drawLegend(canvas, cx, legendY, "DATA", dataColor)
            drawMetricValue(canvas, cx, valueY, if (mobileBytes >= 0) formatBytes(mobileBytes) else "—", COLOR_DATA)
        }
        if (showSignal) {
            drawLegend(canvas, cx + outer * .58f, legendY, "SIGNAL", signalColor)
            drawMetricValue(canvas, cx + outer * .58f, valueY, if (signal >= 0) "${signal.coerceIn(0, 4)}/4" else "—", COLOR_SIGNAL)
        }
    }

    private fun drawFrame(canvas: Canvas, cx: Float, cy: Float, radius: Float, shape: Int, style: Paint.Style) {
        paint.style = style
        when (shape) {
            1 -> {
                val corner = radius * .22f
                bounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
                canvas.drawRoundRect(bounds, corner, corner, paint)
            }
            2 -> {
                val path = android.graphics.Path()
                for (index in 0 until 6) {
                    val angle = Math.toRadians(index * 60.0 - 90.0)
                    val x = cx + cos(angle).toFloat() * radius
                    val y = cy + sin(angle).toFloat() * radius
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                canvas.drawPath(path, paint)
            }
            else -> canvas.drawCircle(cx, cy, radius, paint)
        }
    }

    private fun drawLegend(canvas: Canvas, x: Float, y: Float, label: String, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(x - dp(11f), y - dp(3f), dp(2.4f), paint)
        paint.color = 0xFFE0E9ED.toInt()
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(label, x + dp(3f), y, paint)
    }

    private fun drawMetricValue(canvas: Canvas, x: Float, y: Float, value: String, color: Int) {
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        paint.textSize = minOf(outerTextSize(), dp(7.5f))
        paint.color = color
        canvas.drawText(value, x, y, paint)
    }

    private fun outerTextSize(): Float = minOf(width, height) * .049f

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
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x, y, stroke * .7f, paint)
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = -1
        do { value /= 1024.0; index++ } while (value >= 1024.0 && index < units.lastIndex)
        return DecimalFormat("0.0").format(value) + " " + units[index]
    }

    private fun dp(value: Float): Float = value * density

    companion object {
        private const val BYTES_PER_GIGABYTE = 1024L * 1024L * 1024L
        private const val COLOR_BATTERY = 0xFFFFB45C.toInt()
        private const val COLOR_DATA = 0xFF70D9C8.toInt()
        private const val COLOR_SIGNAL = 0xFFA9C0C9.toInt()
        private const val COLOR_RING = 0xFF70D9C8.toInt()
    }
}
