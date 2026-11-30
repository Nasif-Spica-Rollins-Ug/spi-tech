package com.spitech.abbie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import java.text.DecimalFormat

/** Compact circular three-metric aura dashboard. */
internal class FloatingAuraClockView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val prefs = context.getSharedPreferences("floating_aura", Context.MODE_PRIVATE)
    private var battery = -1
    private var mobileBytes = -1L
    private var signal = -1
    private var sizeMode = 0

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
        val base = (when (sizeMode) { 0 -> 92; 1 -> 112; else -> 132 }) * density
        setMeasuredDimension(base.toInt(), base.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val outer = minOf(width, height) * .48f
        val dial = outer * .64f
        paint.style = Paint.Style.FILL
        paint.color = 0xF0181428.toInt()
        canvas.drawCircle(cx, cy, outer, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        paint.color = 0xFF8D75F0.toInt()
        canvas.drawCircle(cx, cy, outer, paint)

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        paint.textSize = 8f * density
        paint.color = 0xFFE9E2FF.toInt()
        canvas.drawText("ABBIE", cx, cy - outer * .69f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f * density
        paint.color = 0xFF39324F.toInt()
        canvas.drawCircle(cx, cy, dial, paint)
        paint.strokeWidth = 1.5f * density
        paint.color = 0x557B6BAE
        canvas.drawCircle(cx, cy, dial * .68f, paint)

        val batteryAngle = if (battery >= 0) battery.coerceIn(0, 100) / 100f * 360f - 90f else -90f
        val dataFraction = if (mobileBytes >= 0) (mobileBytes % (1024L * 1024L * 1024L)).toFloat() / (1024f * 1024f * 1024f) else 0f
        val dataAngle = dataFraction * 360f - 90f
        val signalAngle = if (signal >= 0) signal.coerceIn(0, 4) / 4f * 270f - 135f else -90f
        val showBattery = prefs.getBoolean("show_battery_hand", true)
        val showData = prefs.getBoolean("show_data_hand", true)
        val showSignal = prefs.getBoolean("show_signal_hand", true)
        if (showBattery) drawHand(canvas, cx, cy, dial * .50f, batteryAngle, 3.6f * density, 0xFFFFC36B.toInt())
        if (showData) drawHand(canvas, cx, cy, dial * .76f, dataAngle, 2.8f * density, 0xFF62D7C4.toInt())
        if (showSignal) drawHand(canvas, cx, cy, dial * .98f, signalAngle, 1.8f * density, 0xFFB49AFF.toInt())
        paint.style = Paint.Style.FILL
        paint.color = 0xFFF6F1FF.toInt()
        canvas.drawCircle(cx, cy, 3.8f * density, paint)
        paint.color = 0xFF8D75F0.toInt()
        canvas.drawCircle(cx, cy, 1.7f * density, paint)

        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 6.3f * density
        paint.color = 0xFFE9E2FF.toInt()
        val data = if (mobileBytes >= 0) formatBytes(mobileBytes) else "—"
        val bat = if (battery >= 0) "$battery%" else "—"
        val sig = if (signal >= 0) "\${signal.coerceIn(0, 4)}/4" else "—"
        canvas.drawText("BAT $bat  ·  DATA $data  ·  SIG $sig", cx, cy + outer * .72f, paint)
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
        val units = arrayOf("K", "M", "G", "T")
        var value = bytes.toDouble()
        var index = -1
        do { value /= 1024.0; index++ } while (value >= 1024.0 && index < units.lastIndex)
        return DecimalFormat("0.0").format(value) + units[index]
    }
}