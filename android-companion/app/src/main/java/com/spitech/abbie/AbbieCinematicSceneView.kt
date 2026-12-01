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
 * Heart-Tech Home hero: a bright holographic scene with Abbie, luminous
 * heart projections and a colourful energy field. The whole scene remains
 * one accessible voice-action target.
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
        contentDescription = "Abbie heart-tech home scene. Tap to start voice input."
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
            drawHeartConstellation(canvas)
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
                intArrayOf(0xFFFFE1F2.toInt(), 0xFFE9DFFF.toInt(), 0xFFDDF8FF.toInt()),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, 360f, 520f, paint)
            paint.shader = RadialGradient(
                180f, 265f, 255f,
                intArrayOf(0x88FF71C2.toInt(), 0x558D69F5, 0x0025CFF5),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, 360f, 520f, paint)
            paint.shader = null
            paint.color = 0x6687E8FF
            canvas.drawRect(0f, 478f, 360f, 520f, paint)
            paint.color = Color.WHITE
        }

        private fun drawHeartConstellation(canvas: Canvas) {
            val hearts = listOf(
                Triple(52f, 112f, .30f),
                Triple(304f, 112f, .27f),
                Triple(45f, 395f, .20f),
                Triple(316f, 402f, .22f)
            )
            hearts.forEachIndexed { index, item ->
                val (x, y, scale) = item
                val path = Path().apply {
                    moveTo(x, y + 13f * scale)
                    cubicTo(x - 24f * scale, y - 2f * scale, x - 15f * scale, y - 20f * scale, x, y - 10f * scale)
                    cubicTo(x + 15f * scale, y - 20f * scale, x + 24f * scale, y - 2f * scale, x, y + 13f * scale)
                    close()
                }
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                paint.color = if (index % 2 == 0) 0xFFFF54AC.toInt() else 0xFF16AFCF.toInt()
                paint.setShadowLayer(9f, 0f, 0f, paint.color)
                canvas.drawPath(path, paint)
                paint.clearShadowLayer()
            }
            paint.style = Paint.Style.FILL
            listOf(
                Triple(91f, 155f, 3.2f), Triple(274f, 166f, 2.6f),
                Triple(39f, 235f, 2.2f), Triple(325f, 238f, 3f),
                Triple(91f, 430f, 2.5f), Triple(273f, 438f, 2.2f)
            ).forEachIndexed { index, point ->
                paint.color = if (index % 2 == 0) 0xFFFF62B7.toInt() else 0xFF16BFEA.toInt()
                paint.setShadowLayer(8f, 0f, 0f, paint.color)
                canvas.drawCircle(point.first, point.second, point.third, paint)
                paint.clearShadowLayer()
            }
        }

        private fun drawRings(canvas: Canvas) {
            val cx = 180f
            val cy = 282f
            val specs = listOf(
                Triple(151f, 205f, 0xFF16BFEA.toInt()),
                Triple(137f, 181f, 0xFF8955F5.toInt()),
                Triple(165f, 148f, 0xFFFF4FA9.toInt())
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
                intArrayOf(0xFF75408F.toInt(), 0xFF34224F.toInt(), 0xFF17152F.toInt()),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawPath(arms, paint)
            paint.shader = null
            paint.color = 0xFF302044.toInt()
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
            paint.color = 0xFFFFA8D9.toInt()
            canvas.drawPath(arms, paint)
            paint.style = Paint.Style.FILL
            paint.color = 0xFFFF63B9.toInt()
            paint.setShadowLayer(10f, 0f, 0f, paint.color)
            canvas.drawCircle(180f, 365f, 4f, paint)
            paint.clearShadowLayer()
            paint.color = Color.WHITE
        }

        private fun drawEarth(canvas: Canvas, x: Float, y: Float) {
            paint.shader = RadialGradient(
                x - 8f, y - 10f, 42f,
                intArrayOf(0xFFFFFFFF.toInt(), 0xFF38DFFF.toInt(), 0xFF2466E8.toInt(), 0x002060FF),
                null, Shader.TileMode.CLAMP
            )
            paint.setShadowLayer(14f, 0f, 0f, 0xFF00CFFF.toInt())
            canvas.drawCircle(x, y, 25f, paint)
            paint.shader = null
            paint.clearShadowLayer()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            paint.color = 0xCCFFFFFF.toInt()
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
                intArrayOf(0xCCFF8DD5.toInt(), 0xAA8F6BFF.toInt(), 0x8838DDFB.toInt()),
                null, Shader.TileMode.CLAMP
            )
            paint.setShadowLayer(18f * scale, 0f, 0f, 0xFFFF38CA.toInt())
            canvas.drawPath(path, paint)
            paint.clearShadowLayer()
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (scale > .5f) 2.8f else 1.9f
            paint.color = 0xFFFF4BAA.toInt()
            paint.setShadowLayer(16f * scale, 0f, 0f, 0xFFFF38CA.toInt())
            canvas.drawPath(path, paint)
            paint.clearShadowLayer()
            paint.color = 0xFF8752F4.toInt()
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }

        private fun drawCallToAction(canvas: Canvas) {
            paint.color = 0xEEFFFFFF.toInt()
            bounds.set(82f, 466f, 278f, 507f)
            canvas.drawRoundRect(bounds, 18f, 18f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f
            paint.color = 0xFFFF329E.toInt()
            canvas.drawRoundRect(bounds, 18f, 18f, paint)
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            paint.textSize = 11f
            paint.color = 0xFF42164F.toInt()
            canvas.drawText("♥  ABBIE  ·  TAP TO TALK  ♥", 180f, 491f, paint)
        }
    }
}
