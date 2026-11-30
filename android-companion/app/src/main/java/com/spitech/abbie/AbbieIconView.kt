package com.spitech.abbie

import android.content.Context
import android.util.AttributeSet
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** Small, consistent line icons for Abbie's low-memory native UI. */
class AbbieIconView(context: Context, private val kind: String) : View(context) {
    constructor(context: Context) : this(context, "abbie")
    constructor(context: Context, attrs: AttributeSet?) : this(context, "abbie")
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : this(context, "abbie")
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFFB9A5FF.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        val side = minOf(width, height).toFloat()
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(side / 32f, side / 32f)
        when (kind.lowercase()) {
            "battery" -> {
                canvas.drawRoundRect(RectF(5f, 9f, 27f, 24f), 3f, 3f, paint)
                canvas.drawRoundRect(RectF(27f, 13f, 30f, 20f), 1f, 1f, paint)
                canvas.drawRoundRect(RectF(8f, 12f, 18f, 21f), 1f, 1f, paint)
            }
            "data" -> {
                canvas.drawLine(6f, 25f, 6f, 18f, paint)
                canvas.drawLine(13f, 25f, 13f, 11f, paint)
                canvas.drawLine(20f, 25f, 20f, 15f, paint)
                canvas.drawLine(27f, 25f, 27f, 6f, paint)
                canvas.drawLine(4f, 27f, 29f, 27f, paint)
            }
            "network" -> {
                canvas.drawArc(RectF(4f, 5f, 28f, 29f), 225f, 90f, false, paint)
                canvas.drawArc(RectF(9f, 10f, 23f, 24f), 225f, 90f, false, paint)
                canvas.drawCircle(16f, 23f, 1.7f, paint)
            }
            "phone" -> {
                canvas.drawRoundRect(RectF(9f, 3f, 23f, 29f), 3f, 3f, paint)
                canvas.drawLine(13f, 7f, 19f, 7f, paint)
                canvas.drawCircle(16f, 25f, 1f, paint)
            }
            "security" -> {
                val p = Path().apply {
                    moveTo(16f, 3f); lineTo(27f, 7f); lineTo(26f, 18f)
                    cubicTo(25f, 24f, 20f, 28f, 16f, 30f)
                    cubicTo(12f, 28f, 7f, 24f, 6f, 18f); lineTo(5f, 7f); close()
                }
                canvas.drawPath(p, paint)
                canvas.drawLine(11f, 16f, 14f, 19f, paint)
                canvas.drawLine(14f, 19f, 21f, 12f, paint)
            }
            "spi_tech" -> {
                canvas.drawCircle(12f, 17f, 6f, paint)
                canvas.drawCircle(20f, 16f, 7f, paint)
                canvas.drawLine(8f, 23f, 25f, 23f, paint)
            }
            "abbie" -> {
                canvas.drawCircle(16f, 16f, 11f, paint)
                canvas.drawCircle(16f, 16f, 6f, paint)
                canvas.drawCircle(16f, 16f, 1.8f, paint)
            }
            "settings" -> {
                canvas.drawCircle(16f, 16f, 5f, paint)
                for (a in 0..7) {
                    val angle = Math.toRadians(a * 45.0)
                    val x1 = 16f + kotlin.math.cos(angle).toFloat() * 8f
                    val y1 = 16f + kotlin.math.sin(angle).toFloat() * 8f
                    val x2 = 16f + kotlin.math.cos(angle).toFloat() * 12f
                    val y2 = 16f + kotlin.math.sin(angle).toFloat() * 12f
                    canvas.drawLine(x1, y1, x2, y2, paint)
                }
            }
            "files" -> {
                val p = Path().apply {
                    moveTo(3f, 9f); lineTo(13f, 9f); lineTo(16f, 12f); lineTo(29f, 12f)
                    lineTo(27f, 26f); lineTo(5f, 26f); close()
                }
                canvas.drawPath(p, paint)
            }
            else -> {
                canvas.drawCircle(16f, 16f, 10f, paint)
                canvas.drawCircle(16f, 16f, 3f, paint)
            }
        }
        canvas.restoreToCount(save)
    }
}
