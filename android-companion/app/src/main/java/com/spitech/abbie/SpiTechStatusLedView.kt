package com.spitech.abbie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View

/** Compact status LED for Spi_tech pairing and live service reachability. */
class SpiTechStatusLedView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pairedColor = 0xFF55E6B8.toInt()
    private var pairingColor = 0xFFFFB84D.toInt()
    private var paired = false
    private var online = false
    private var blinkMillis = 900L
    private val pulseStart = System.currentTimeMillis()

    fun configure(pairedColor: Int, pairingColor: Int, blinkMillis: Long) {
        this.pairedColor = pairedColor
        this.pairingColor = pairingColor
        this.blinkMillis = blinkMillis.coerceIn(250L, 5000L)
        invalidate()
    }

    fun setConnectionState(isPaired: Boolean, isOnline: Boolean) {
        paired = isPaired
        online = isOnline
        contentDescription = when {
            !paired -> "Spi_tech pairing required"
            online -> "Spi_tech paired and connected"
            else -> "Spi_tech paired, connection lost"
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((32 * density).toInt(), (32 * density).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = 8f * density
        val offlineOrPairing = !paired || !online
        val phase = (System.currentTimeMillis() - pulseStart) % blinkMillis
        val pulse = if (offlineOrPairing) {
            if (phase < blinkMillis / 2) 1f else .22f
        } else .78f + .22f * (0.5f + 0.5f * kotlin.math.sin(phase * Math.PI * 2 / blinkMillis)).toFloat()
        val color = if (paired && online) pairedColor else pairingColor
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = (70 * pulse).toInt()
        canvas.drawCircle(cx, cy, radius * 1.9f, paint)
        paint.alpha = 255
        paint.shader = RadialGradient(cx - radius * .3f, cy - radius * .35f, radius * 1.5f,
            intArrayOf(0xFFFFFFFF.toInt(), color, 0xFF17202A.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * density
        paint.color = 0x99FFFFFF.toInt()
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.FILL
        postInvalidateDelayed(80L)
    }
}
