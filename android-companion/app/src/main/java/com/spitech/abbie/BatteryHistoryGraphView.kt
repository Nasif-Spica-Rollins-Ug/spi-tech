package com.spitech.abbie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Session-only battery history graph. It plots measured battery percentages only. */
class BatteryHistoryGraphView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val samples = ArrayDeque<Int>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val graphPath = Path()

    fun addSample(percent: Int) {
        if (percent !in 0..100) return
        if (samples.lastOrNull() == percent) return
        samples.addLast(percent)
        while (samples.size > 60) samples.removeFirst()
        contentDescription = "Battery history with ${samples.size} measured samples. Latest $percent percent."
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = 18f * density
        val right = width - 18f * density
        val top = 14f * density
        val bottom = height - 22f * density
        if (right <= left || bottom <= top) return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * density
        paint.color = 0x334E6878
        for (i in 0..4) {
            val y = top + (bottom - top) * i / 4f
            canvas.drawLine(left, y, right, y, paint)
        }
        paint.style = Paint.Style.FILL
        paint.textSize = 9f * density
        paint.color = 0xFF9EAFBA.toInt()
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText("100%", left, top - 3f * density, paint)
        canvas.drawText("0%", left, bottom + 14f * density, paint)
        if (samples.isEmpty()) {
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText("Waiting for measured battery samples", width / 2f, height / 2f, paint)
            return
        }
        val count = samples.size
        graphPath.reset()
        samples.forEachIndexed { index, value ->
            val x = if (count == 1) (left + right) / 2f else left + (right - left) * index / (count - 1f)
            val y = bottom - (bottom - top) * value / 100f
            if (index == 0) graphPath.moveTo(x, y) else graphPath.lineTo(x, y)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.8f * density
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = 0xFF63D8C6.toInt()
        canvas.drawPath(graphPath, paint)
        val last = samples.last()
        val x = if (count == 1) (left + right) / 2f else right
        val y = bottom - (bottom - top) * last / 100f
        paint.style = Paint.Style.FILL
        paint.color = 0xFF63D8C6.toInt()
        canvas.drawCircle(x, y, 4.5f * density, paint)
        paint.color = 0xFFF0F5F8.toInt()
        paint.textAlign = Paint.Align.RIGHT
        paint.textSize = 10f * density
        canvas.drawText("$last% now", right, top - 3f * density, paint)
    }
}
