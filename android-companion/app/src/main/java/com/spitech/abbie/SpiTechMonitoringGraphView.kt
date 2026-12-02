package com.spitech.abbie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.LinearGradient
import android.graphics.Shader
import android.util.TypedValue
import android.view.View
import kotlin.math.max
import kotlin.math.min

internal data class SpiTechMonitoringPoint(
    val label: String,
    val received: Int,
    val sent: Int,
    val errors: Int
)

/** Lightweight live 3D-style activity chart fed by authenticated monitoring records. */
internal class SpiTechMonitoringGraphView(context: Context) : View(context) {
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x334D6C91
        strokeWidth = resources.displayMetrics.density
        style = Paint.Style.STROKE
    }
    private val frontPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sidePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9EABC8.toInt()
        textSize = sp(10f)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF65E8FF.toInt()
        style = Paint.Style.FILL
    }
    private var points: List<SpiTechMonitoringPoint> = emptyList()
    private val density = resources.displayMetrics.density
    private fun sp(value: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    fun setPoints(value: List<SpiTechMonitoringPoint>) {
        points = value.takeLast(31)
        contentDescription = if (points.isEmpty()) {
            "No Spi_tech activity trend is available yet."
        } else {
            "Live Spi_tech daily activity chart with ${points.size} recorded days."
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = 12f * density
        val right = width - 12f * density
        val top = 24f * density
        val bottom = height - 25f * density
        val chartHeight = max(1f, bottom - top)
        val chartWidth = max(1f, right - left)

        for (line in 0..3) {
            val y = top + chartHeight * line / 3f
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        val pulse = .55f + .35f * kotlin.math.sin(System.currentTimeMillis() / 650.0).toFloat()
        glowPaint.alpha = (150 + 100 * pulse).toInt().coerceIn(0, 255)
        canvas.drawCircle(right - 3f * density, 9f * density, 3f + pulse * density, glowPaint)
        textPaint.textSize = sp(9f)
        canvas.drawText("DAILY ACTIVITY  ·  RECEIVED / SENT / ERRORS", left, 12f * density, textPaint)

        if (points.isEmpty()) {
            textPaint.textSize = sp(11f)
            canvas.drawText("Waiting for the first operational records…", left, top + chartHeight / 2f, textPaint)
            postInvalidateDelayed(1200L)
            return
        }

        val maximum = max(1, points.maxOf { max(it.received, max(it.sent, it.errors)) })
        val slot = chartWidth / points.size
        val clusterWidth = min(18f * density, slot * .72f)
        val gap = max(1f * density, clusterWidth * .08f)
        val barWidth = max(1.5f * density, (clusterWidth - gap * 2f) / 3f)
        val depth = 3.2f * density

        points.forEachIndexed { index, point ->
            val center = left + slot * (index + .5f)
            val values = intArrayOf(point.received, point.sent, point.errors)
            val colors = longArrayOf(0xFF63DFFFL, 0xFFB58AFFL, 0xFFFF7EA8L)
            values.forEachIndexed seriesLoop@ { series, value ->
                val barHeight = chartHeight * value.coerceAtLeast(0) / maximum.toFloat()
                if (barHeight <= 0f) return@seriesLoop
                val x = center - clusterWidth / 2f + series * (barWidth + gap)
                val y = bottom - barHeight
                val base = colors[series].toInt()
                val red = (base shr 16) and 0xff
                val green = (base shr 8) and 0xff
                val blue = base and 0xff
                frontPaint.shader = LinearGradient(x, y, x, bottom,
                    intArrayOf(0xFFFFFFFF.toInt(), base, (base and 0x00FFFFFF) or 0x88000000.toInt()),
                    null, Shader.TileMode.CLAMP)
                canvas.drawRoundRect(x, y, x + barWidth, bottom, 2f * density, 2f * density, frontPaint)
                frontPaint.shader = null

                sidePaint.color = android.graphics.Color.rgb((red * .48f).toInt(), (green * .48f).toInt(), (blue * .48f).toInt())
                val side = Path().apply {
                    moveTo(x + barWidth, y)
                    lineTo(x + barWidth + depth, y - depth)
                    lineTo(x + barWidth + depth, bottom - depth)
                    lineTo(x + barWidth, bottom)
                    close()
                }
                canvas.drawPath(side, sidePaint)

                topPaint.color = android.graphics.Color.rgb(
                    min(255, (red * 1.15f).toInt()),
                    min(255, (green * 1.15f).toInt()),
                    min(255, (blue * 1.15f).toInt())
                )
                val cap = Path().apply {
                    moveTo(x, y)
                    lineTo(x + depth, y - depth)
                    lineTo(x + barWidth + depth, y - depth)
                    lineTo(x + barWidth, y)
                    close()
                }
                canvas.drawPath(cap, topPaint)
            }
            if (points.size <= 10 || index % 5 == 0 || index == points.lastIndex) {
                textPaint.textSize = sp(8f)
                val label = point.label.takeLast(2)
                val labelWidth = textPaint.measureText(label)
                canvas.drawText(label, center - labelWidth / 2f, height - 7f * density, textPaint)
            }
        }
        postInvalidateDelayed(1200L)
    }
}
