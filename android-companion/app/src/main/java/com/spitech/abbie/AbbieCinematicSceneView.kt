package com.spitech.abbie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.widget.FrameLayout

/**
 * Static, purposeful Home hero. Decorative motion and simulated status panels
 * are intentionally omitted; the whole scene is an accessible voice-action target.
 */
internal class AbbieCinematicSceneView(context: Context) : FrameLayout(context) {
    private val scene = SceneCanvas(context)
    private val enabled = mutableMapOf(
        "left-hand" to true,
        "right-hand" to true,
        "heart" to true,
        "rings" to true
    )

    init {
        clipChildren = false
        clipToPadding = false
        addView(scene, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        scene.isClickable = false
        scene.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = true
        isFocusable = true
        contentDescription = "Abbie home scene. Tap to start voice input."
    }

    fun setAuraEnabled(effect: String, value: Boolean) {
        if (enabled.containsKey(effect)) {
            enabled[effect] = value
            scene.invalidate()
        }
    }

    private inner class SceneCanvas(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bounds = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val sx = width / 360f
            val sy = height / 520f
            canvas.save()
            canvas.scale(sx, sy)
            drawBackground(canvas)
            if (enabled["rings"] == true) drawRings(canvas)
            drawFigure(canvas)
            if (enabled["left-hand"] == true) drawEarth(canvas, 65f, 294f)
            if (enabled["right-hand"] == true) drawHeart(canvas, 296f, 292f, 1f)
            if (enabled["heart"] == true) drawHeart(canvas, 180f, 344f, .43f)
            drawCallToAction(canvas)
            canvas.restore()
        }

        private fun drawBackground(canvas: Canvas) {
            paint.shader = LinearGradient(
                0f, 0f, 360f, 520f,
                intArrayOf(0xFF100A1C.toInt(), 0xFF17112D.toInt(), 0xFF080B19.toInt()),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, 360f, 520f, paint)
            paint.shader = RadialGradient(
                180f, 275f, 245f,
                intArrayOf(0x44C05BCE, 0x223D6FC8, 0x00050A18),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, 360f, 520f, paint)
            paint.shader = null
            paint.color = 0x2248C8FF
            canvas.drawRect(0f, 478f, 360f, 520f, paint)
            paint.color = Color.WHITE
        }

        private fun drawRings(canvas: Canvas) {
            val cx = 180f
            val cy = 282f
            val specs = listOf(
                Triple(151f, 205f, 0xAA28DFFF.toInt()),
                Triple(137f, 181f, 0xAA8A62FF.toInt()),
                Triple(165f, 148f, 0x99F04DCB.toInt())
            )
            paint.style = Paint.Style.STROKE
            specs.forEachIndexed { index, spec ->
                paint.strokeWidth = 2.6f - index * .4f
                paint.color = spec.third
                paint.setShadowLayer(8f, 0f, 0f, spec.third)
                canvas.drawOval(
                    RectF(cx - spec.first, cy - spec.second, cx + spec.first, cy + spec.second),
                    paint
                )
                paint.clearShadowLayer()
            }
            paint.style = Paint.Style.FILL
        }

        private fun drawFigure(canvas: Canvas) {
            val arms = Path().apply {
                moveTo(155f, 269f)
                cubicTo(130f, 268f, 112f, 278f, 91f, 292f)
                lineTo(56f, 307f)
                cubicTo(46f, 312f, 43f, 326f, 52f, 331f)
                cubicTo(64f, 338f, 80f, 326f, 96f, 319f)
                lineTo(145f, 306f)
                close()
                moveTo(205f, 269f)
                cubicTo(230f, 268f, 248f, 278f, 269f, 292f)
                lineTo(304f, 307f)
                cubicTo(314f, 312f, 317f, 326f, 308f, 331f)
                cubicTo(296f, 338f, 280f, 326f, 264f, 319f)
                lineTo(215f, 306f)
                close()
            }
            paint.shader = LinearGradient(
                0f, 265f, 0f, 344f,
                intArrayOf(0xFF50305F.toInt(), 0xFF17172E.toInt(), 0xFF080D1C.toInt()),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawPath(arms, paint)
            paint.shader = null
            paint.color = 0xFF241A39.toInt()
            val torso = Path().apply {
                moveTo(145f, 276f)
                cubicTo(155f, 264f, 205f, 264f, 215f, 276f)
                lineTo(248f, 520f)
                lineTo(112f, 520f)
                close()
            }
            canvas.drawPath(torso, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f
            paint.color = 0x997F6DCA.toInt()
            canvas.drawPath(arms, paint)
            paint.style = Paint.Style.FILL
            paint.color = 0xFFB78BFF.toInt()
            canvas.drawCircle(180f, 365f, 3.5f, paint)
            paint.color = Color.WHITE
        }

        private fun drawEarth(canvas: Canvas, x: Float, y: Float) {
            paint.shader = RadialGradient(
                x - 8f, y - 10f, 42f,
                intArrayOf(0xFFE8FFFF.toInt(), 0xFF27CFFF.toInt(), 0xFF0751B6.toInt(), 0x002060FF),
                null, Shader.TileMode.CLAMP
            )
            paint.setShadowLayer(14f, 0f, 0f, 0xFF00CFFF.toInt())
            canvas.drawCircle(x, y, 25f, paint)
            paint.shader = null
            paint.clearShadowLayer()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            paint.color = 0xCCB9FFFF.toInt()
            canvas.drawOval(RectF(x - 10f, y - 25f, x + 10f, y + 25f), paint)
            canvas.drawOval(RectF(x - 25f, y - 11f, x + 25f, y + 11f), paint)
            paint.style = Paint.Style.FILL
            paint.color = 0xFF83FFE8.toInt()
            val continent = Path().apply {
                moveTo(x - 5f, y - 13f)
                lineTo(x + 5f, y - 10f)
                lineTo(x + 8f, y - 3f)
                lineTo(x + 2f, y + 3f)
                lineTo(x + 1f, y + 15f)
                lineTo(x - 5f, y + 8f)
                lineTo(x - 9f, y - 3f)
                close()
            }
            canvas.drawPath(continent, paint)
        }

        private fun drawHeart(canvas: Canvas, x: Float, y: Float, scale: Float) {
            val path = Path().apply {
                moveTo(x, y + 22f * scale)
                cubicTo(x - 42f * scale, y - 5f * scale, x - 27f * scale, y - 36f * scale, x, y - 17f * scale)
                cubicTo(x + 27f * scale, y - 36f * scale, x + 42f * scale, y - 5f * scale, x, y + 22f * scale)
                close()
            }
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                x - 24f * scale, y - 28f * scale, x + 24f * scale, y + 22f * scale,
                intArrayOf(0x88FF8DD5.toInt(), 0x668F6BFF.toInt(), 0x2238DDFB),
                null, Shader.TileMode.CLAMP
            )
            paint.setShadowLayer(18f * scale, 0f, 0f, 0xFFFF38CA.toInt())
            canvas.drawPath(path, paint)
            paint.clearShadowLayer()
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (scale > .5f) 2.8f else 1.9f
            paint.color = 0xFFFF83D8.toInt()
            paint.setShadowLayer(16f * scale, 0f, 0f, 0xFFFF38CA.toInt())
            canvas.drawPath(path, paint)
            paint.clearShadowLayer()
            paint.color = 0xFFBFA0FF.toInt()
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }

        private fun drawCallToAction(canvas: Canvas) {
            paint.color = 0xDD090F22.toInt()
            bounds.set(82f, 466f, 278f, 507f)
            canvas.drawRoundRect(bounds, 18f, 18f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.2f
            paint.color = 0xFF58DDFB.toInt()
            canvas.drawRoundRect(bounds, 18f, 18f, paint)
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            paint.textSize = 11f
            paint.color = Color.WHITE
            canvas.drawText("ABBIE  ·  TAP TO TALK", 180f, 491f, paint)
        }
    }
}
