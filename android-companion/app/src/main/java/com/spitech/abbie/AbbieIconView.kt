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
    private val rect = RectF()
    private val securityPath = Path()
    private val filesPath = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFF63D8C6.toInt()
    }
    private val shellGradient = android.graphics.RadialGradient(
        10f, 8f, 28f,
        intArrayOf(0xFF405563.toInt(), 0xFF1B2B37.toInt(), 0xFF0B141D.toInt()),
        null, android.graphics.Shader.TileMode.CLAMP
    )
    private val iconGradient = android.graphics.LinearGradient(
        5f, 4f, 27f, 28f,
        intArrayOf(0xFFF5FCFF.toInt(), 0xFF70E3D0.toInt(), 0xFF4E9BAE.toInt()),
        null, android.graphics.Shader.TileMode.CLAMP
    )
    private val highlightRect = RectF(3f, 3f, 29f, 29f)
    private val shellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * density
        color = 0xFF718B9A.toInt()
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x77FFFFFF
    }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        val side = minOf(width, height).toFloat()
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(side / 32f, side / 32f)
        shellPaint.style = Paint.Style.FILL
        shellPaint.shader = shellGradient
        shellPaint.setShadowLayer(3f, 0f, 2f, 0xAA000000.toInt())
        canvas.drawCircle(16f, 16f, 15f, shellPaint)
        shellPaint.clearShadowLayer()
        shellPaint.shader = null
        canvas.drawCircle(16f, 16f, 14.4f, rimPaint)
        highlightPaint.strokeWidth = 1.2f
        canvas.drawArc(highlightRect, 205f, 115f, false, highlightPaint)
        paint.shader = iconGradient
        paint.setShadowLayer(1.2f, 0f, 1f, 0x99000000.toInt())
        when (kind.lowercase()) {
            "battery" -> {
                rect.set(5f, 9f, 27f, 24f)
                canvas.drawRoundRect(rect, 3f, 3f, paint)
                rect.set(27f, 13f, 30f, 20f)
                canvas.drawRoundRect(rect, 1f, 1f, paint)
                rect.set(8f, 12f, 18f, 21f)
                canvas.drawRoundRect(rect, 1f, 1f, paint)
            }
            "data" -> {
                canvas.drawLine(6f, 25f, 6f, 18f, paint)
                canvas.drawLine(13f, 25f, 13f, 11f, paint)
                canvas.drawLine(20f, 25f, 20f, 15f, paint)
                canvas.drawLine(27f, 25f, 27f, 6f, paint)
                canvas.drawLine(4f, 27f, 29f, 27f, paint)
            }
            "network" -> {
                rect.set(4f, 5f, 28f, 29f)
                canvas.drawArc(rect, 225f, 90f, false, paint)
                rect.set(9f, 10f, 23f, 24f)
                canvas.drawArc(rect, 225f, 90f, false, paint)
                canvas.drawCircle(16f, 23f, 1.7f, paint)
            }
            "phone" -> {
                rect.set(9f, 3f, 23f, 29f)
                canvas.drawRoundRect(rect, 3f, 3f, paint)
                canvas.drawLine(13f, 7f, 19f, 7f, paint)
                canvas.drawCircle(16f, 25f, 1f, paint)
            }
            "security" -> {
                securityPath.reset()
                securityPath.moveTo(16f, 3f); securityPath.lineTo(27f, 7f); securityPath.lineTo(26f, 18f)
                securityPath.cubicTo(25f, 24f, 20f, 28f, 16f, 30f)
                securityPath.cubicTo(12f, 28f, 7f, 24f, 6f, 18f); securityPath.lineTo(5f, 7f); securityPath.close()
                canvas.drawPath(securityPath, paint)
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
                filesPath.reset()
                filesPath.moveTo(3f, 9f); filesPath.lineTo(13f, 9f); filesPath.lineTo(16f, 12f); filesPath.lineTo(29f, 12f)
                filesPath.lineTo(27f, 26f); filesPath.lineTo(5f, 26f); filesPath.close()
                canvas.drawPath(filesPath, paint)
            }
            else -> {
                canvas.drawCircle(16f, 16f, 10f, paint)
                canvas.drawCircle(16f, 16f, 3f, paint)
            }
        }
        paint.clearShadowLayer()
        paint.shader = null
        canvas.restoreToCount(save)
    }
}
