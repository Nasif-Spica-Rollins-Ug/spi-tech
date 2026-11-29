package com.spitech.abbie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.text.DecimalFormat

/** Three independent live gauges presented as a premium floating aura clock. */
internal class FloatingAuraClockView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var battery = -1
    private var mobileBytes = -1L
    private var signal = -1
    private var sizeMode = 1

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

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val base = (if (sizeMode == 0) 190 else if (sizeMode == 2) 280 else 230) * density
        setMeasuredDimension(base.toInt(), (base * 1.12f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height * .35f
        val radius = minOf(width * .35f, height * .27f)
        val scale = density * (if (sizeMode == 0) .86f else if (sizeMode == 2) 1.12f else 1f)
        paint.style = Paint.Style.FILL
        paint.color = 0xF0181428.toInt()
        canvas.drawRoundRect(RectF(1f, 1f, width - 1f, height - 1f), 24f * density, 24f * density, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        paint.color = 0xFF8D75F0.toInt()
        canvas.drawRoundRect(RectF(1f, 1f, width - 1f, height - 1f), 24f * density, 24f * density, paint)

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        paint.textSize = 10f * scale
        paint.color = 0xFFE9E2FF.toInt()
        canvas.drawText("ABBIE  ·  AURA", cx, 18f * density, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 7f * scale
        paint.color = 0xFF39324F.toInt()
        canvas.drawCircle(cx, cy, radius, paint)
        paint.strokeWidth = 2f * scale
        paint.color = 0x667B6BAE
        canvas.drawCircle(cx, cy, radius * .72f, paint)
        canvas.drawCircle(cx, cy, radius * .43f, paint)

        // Hour hand = battery, minute hand = mobile data since boot,
        // second hand = cellular signal strength.
        val batteryAngle = if (battery >= 0) battery.coerceIn(0, 100) / 100f * 360f - 90f else -90f
        val dataFraction = if (mobileBytes >= 0) (mobileBytes % (1024L * 1024L * 1024L)).toFloat() / (1024f * 1024f * 1024f) else 0f
        val dataAngle = dataFraction * 360f - 90f
        val signalAngle = if (signal >= 0) signal.coerceIn(0, 4) / 4f * 270f - 135f else -90f

        drawHand(canvas, cx, cy, radius * .50f, batteryAngle, 5f * scale, 0xFFFFC36B.toInt())
        drawHand(canvas, cx, cy, radius * .76f, dataAngle, 3.8f * scale, 0xFF62D7C4.toInt())
        drawHand(canvas, cx, cy, radius * .94f, signalAngle, 2.2f * scale, 0xFFB49AFF.toInt())
        paint.style = Paint.Style.FILL
        paint.color = 0xFFF6F1FF.toInt()
        canvas.drawCircle(cx, cy, 5f * scale, paint)
        paint.color = 0xFF8D75F0.toInt()
        canvas.drawCircle(cx, cy, 2.2f * scale, paint)

        paint.textAlign = Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        paint.textSize = 10f * scale
        paint.color = 0xFFFFC36B.toInt()
        canvas.drawText("HOUR  ·  BATTERY", cx, height * .68f, paint)
        paint.textSize = 12f * scale
        paint.color = ColorValue.WHITE
        canvas.drawText(if (battery >= 0) "$battery%" else "—", cx, height * .73f, paint)

        paint.textSize = 9f * scale
        paint.color = 0xFF62D7C4.toInt()
        canvas.drawText("MINUTE  ·  MOBILE DATA", cx, height * .80f, paint)
        paint.textSize = 11f * scale
        paint.color = ColorValue.WHITE
        canvas.drawText(if (mobileBytes >= 0) formatBytes(mobileBytes) + " since boot" else "Unavailable", cx, height * .85f, paint)

        paint.textSize = 9f * scale
        paint.color = 0xFFB49AFF.toInt()
        canvas.drawText("SECOND  ·  SIGNAL", cx, height * .92f - 4f * density, paint)
        paint.textSize = 10f * scale
        paint.color = ColorValue.WHITE
        canvas.drawText(if (signal >= 0) "${signal.coerceIn(0, 4)}/4 bars" else "Unavailable", cx, height * .98f - 3f * density, paint)
    }

    private fun drawHand(canvas: Canvas, cx: Float, cy: Float, length: Float, angle: Float, stroke: Float, color: Int) {
        val radians = Math.toRadians(angle.toDouble())
        val x = cx + kotlin.math.cos(radians).toFloat() * length
        val y = cy + kotlin.math.sin(radians).toFloat() * length
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = stroke
        paint.color = color
        canvas.drawLine(cx, cy, x, y, paint)
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = -1
        do { value /= 1024.0; index++ } while (value >= 1024.0 && index < units.lastIndex)
        return DecimalFormat("0.0").format(value) + " " + units[index]
    }

    private object ColorValue { const val WHITE = -1 }
}
