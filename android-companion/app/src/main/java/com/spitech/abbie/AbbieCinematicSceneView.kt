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
import kotlin.math.cos
import kotlin.math.sin

/**
 * Cinematic Home backdrop based on the supplied Abbie composition.
 * The user's existing portrait is layered above this view by MainActivity;
 * this view deliberately does not fabricate or replace her face.
 */
internal class AbbieCinematicSceneView(context: Context) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val scene = SceneCanvas(context)
    private val enabled = mutableMapOf(
        "left-hand" to true, "right-hand" to true, "heart" to true,
        "rings" to true, "particles" to true
    )

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        addView(scene, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        scene.isClickable = false
        contentDescription = "Abbie in a cinematic holographic scene with Earth, heart, energy rings and glass panels"
    }

    fun setAuraEnabled(effect: String, value: Boolean) {
        enabled[effect] = value
        scene.invalidate()
    }

    private inner class SceneCanvas(context: Context) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var phase = 0f
        private val ticker = object : Runnable {
            override fun run() {
                phase = (phase + .018f) % 1f
                invalidate()
                postDelayed(this, 42L)
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            removeCallbacks(ticker)
            post(ticker)
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(ticker)
            super.onDetachedFromWindow()
        }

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
            if (enabled["right-hand"] == true) drawHeart(canvas, 296f, 292f, 1.0f)
            if (enabled["heart"] == true) drawHeart(canvas, 180f, 344f, .43f)
            if (enabled["particles"] == true) drawParticles(canvas)
            drawGlassPanels(canvas)
            canvas.restore()
        }

        private fun drawBackground(canvas: Canvas) {
            p.shader = LinearGradient(0f, 0f, 360f, 520f,
                intArrayOf(0xFF050914.toInt(), 0xFF10112A.toInt(), 0xFF080B19.toInt()),
                null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, 360f, 520f, p)
            p.shader = null
            // Soft architectural light columns.
            for (i in 0..8) {
                val x = 18f + i * 43f
                p.shader = LinearGradient(x, 50f, x + 18f, 430f,
                    intArrayOf(0x0038CFFF, if (i % 2 == 0) 0x443D9EFF else 0x333DDAE8, 0x0038CFFF),
                    null, Shader.TileMode.CLAMP)
                canvas.drawRect(x, 48f, x + 18f, 440f, p)
            }
            p.shader = null
            p.color = 0x2248C8FF
            canvas.drawRect(0f, 480f, 360f, 520f, p)
            p.color = Color.WHITE
        }

        private fun drawRings(canvas: Canvas) {
            val cx = 180f
            val cy = 282f
            val specs = arrayOf(
                floatArrayOf(151f, 205f, 0xAA28DFFF.toInt(), 2.6f),
                floatArrayOf(137f, 181f, 0xAA8A62FF.toInt(), 2.1f),
                floatArrayOf(165f, 148f, 0x99F04DCB.toInt(), 1.8f),
                floatArrayOf(116f, 224f, 0x9947A8FF.toInt(), 1.6f),
                floatArrayOf(174f, 126f, 0x9958E9F3.toInt(), 1.4f)
            )
            specs.forEachIndexed { i, s ->
                canvas.save()
                canvas.rotate((phase * 360f * (if (i % 2 == 0) 1f else -1f)) + i * 31f, cx, cy)
                p.style = Paint.Style.STROKE
                p.strokeWidth = s[3]
                p.color = s[2].toInt()
                p.setShadowLayer(10f, 0f, 0f, s[2].toInt())
                canvas.drawOval(RectF(cx-s[0], cy-s[1], cx+s[0], cy+s[1]), p)
                p.clearShadowLayer()
                canvas.restore()
            }
            p.style = Paint.Style.FILL
        }

        private fun drawFigure(canvas: Canvas) {
            // Stylised shoulders, torso and outstretched arms frame the existing portrait.
            val arm = Path().apply {
                moveTo(155f, 269f); cubicTo(130f, 268f, 112f, 278f, 91f, 292f)
                lineTo(56f, 307f); cubicTo(46f, 312f, 43f, 326f, 52f, 331f)
                cubicTo(64f, 338f, 80f, 326f, 96f, 319f)
                lineTo(145f, 306f); close()
                moveTo(205f, 269f); cubicTo(230f, 268f, 248f, 278f, 269f, 292f)
                lineTo(304f, 307f); cubicTo(314f, 312f, 317f, 326f, 308f, 331f)
                cubicTo(296f, 338f, 280f, 326f, 264f, 319f)
                lineTo(215f, 306f); close()
            }
            p.shader = LinearGradient(0f, 265f, 0f, 344f,
                intArrayOf(0xFF50305F.toInt(), 0xFF17172E.toInt(), 0xFF080D1C.toInt()),
                null, Shader.TileMode.CLAMP)
            canvas.drawPath(arm, p)
            p.shader = null
            p.color = 0xFF241A39.toInt()
            val torso = Path().apply {
                moveTo(145f, 276f); cubicTo(155f, 264f, 205f, 264f, 215f, 276f)
                lineTo(248f, 520f); lineTo(112f, 520f); close()
            }
            canvas.drawPath(torso, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.5f
            p.color = 0x997F6DCA.toInt()
            canvas.drawPath(arm, p)
            p.style = Paint.Style.FILL
            p.color = 0xFFB78BFF.toInt()
            canvas.drawCircle(180f, 365f, 3.5f, p)
            p.color = Color.WHITE
            p.textSize = 8f
            p.textAlign = Paint.Align.CENTER
            canvas.drawText("A", 180f, 368f, p)
        }

        private fun drawEarth(canvas: Canvas, x: Float, y: Float) {
            val r = 25f
            p.shader = RadialGradient(x-8f, y-10f, 42f,
                intArrayOf(0xFFE8FFFF.toInt(), 0xFF27CFFF.toInt(), 0xFF0751B6.toInt(), 0x002060FF),
                null, Shader.TileMode.CLAMP)
            p.setShadowLayer(16f, 0f, 0f, 0xFF00CFFF.toInt())
            canvas.drawCircle(x, y, r, p)
            p.shader = null
            p.clearShadowLayer()
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1f
            p.color = 0xCCB9FFFF.toInt()
            canvas.drawOval(RectF(x-10f,y-r,x+10f,y+r),p)
            canvas.drawOval(RectF(x-r,y-11f,x+r,y+11f),p)
            p.color = 0xFF83FFE8.toInt()
            p.style = Paint.Style.FILL
            val africa = Path().apply {
                moveTo(x-5f,y-13f); lineTo(x+5f,y-10f); lineTo(x+8f,y-3f)
                lineTo(x+2f,y+3f); lineTo(x+1f,y+15f); lineTo(x-5f,y+8f)
                lineTo(x-9f,y-3f); close()
            }
            canvas.drawPath(africa,p)
        }

        private fun drawHeart(canvas: Canvas, x: Float, y: Float, scale: Float) {
            val s = scale
            val path = Path().apply {
                moveTo(x, y+22f*s)
                cubicTo(x-42f*s,y-5f*s,x-27f*s,y-36f*s,x,y-17f*s)
                cubicTo(x+27f*s,y-36f*s,x+42f*s,y-5f*s,x,y+22f*s)
                close()
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = if (scale > .5f) 2.6f else 1.8f
            p.color = 0xFFFF83D8.toInt()
            p.setShadowLayer(14f,0f,0f,0xFFFF38CA.toInt())
            canvas.drawPath(path,p)
            p.clearShadowLayer()
            p.color = 0xFFBFA0FF.toInt()
            canvas.drawPath(path,p)
            p.style = Paint.Style.FILL
        }

        private fun drawParticles(canvas: Canvas) {
            for (i in 0 until 38) {
                val a = i * .79 + phase * 2.1
                val x = 180f + cos(a).toFloat() * (90f + (i % 5) * 18f)
                val y = 270f + sin(a).toFloat() * (135f + (i % 4) * 12f)
                p.color = if (i % 2 == 0) 0xFF67E8FF.toInt() else 0xFFD28BFF.toInt()
                p.alpha = (100 + (120 * (0.5 + 0.5 * sin(a * 1.7))).toInt()).coerceIn(0,255)
                p.setShadowLayer(6f,0f,0f,p.color)
                canvas.drawCircle(x,y,1.2f+(i%3)*.55f,p)
            }
            p.alpha = 255
            p.clearShadowLayer()
        }

        private fun drawGlassPanels(canvas: Canvas) {
            glass(canvas, 12f, 12f, 148f, 65f, 0xFF8B6CFF.toInt())
            p.color = Color.WHITE
            p.textAlign = Paint.Align.LEFT
            p.textSize = 14f
            p.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            canvas.drawText("Abbie  ♛", 23f, 34f, p)
            p.textSize = 9f
            p.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            p.color = 0xFFE5DFFF.toInt()
            canvas.drawText("Always here for you  ♥", 23f, 48f, p)
            p.color = 0xFF79F5B0.toInt()
            canvas.drawText("● Online", 23f, 63f, p)

            glass(canvas, 204f, 12f, 348f, 125f, 0xFFDA66F2.toInt())
            p.color = 0xFFF6EFFF.toInt()
            p.textSize = 11f
            p.typeface = android.graphics.Typeface.DEFAULT_BOLD
            canvas.drawText("✧ Aura Controls", 214f, 30f, p)
            val labels = listOf("Left Hand","Right Hand","Heart Aura","Ring Aura","Particles")
            labels.forEachIndexed { i, label ->
                val y = 47f + i * 15f
                p.textSize = 8.5f
                p.typeface = android.graphics.Typeface.DEFAULT
                p.color = 0xFFD8D4EA.toInt()
                canvas.drawText(label, 214f, y, p)
                val key = listOf("left-hand","right-hand","heart","rings","particles")[i]
                p.color = if (enabled[key] == true) 0xFF7DF5CE.toInt() else 0xFF697084.toInt()
                canvas.drawRoundRect(RectF(318f,y-8f,338f,y+1f),5f,5f,p)
                p.color = if (enabled[key] == true) Color.WHITE else 0xFF9AA1B5.toInt()
                canvas.drawCircle(if (enabled[key] == true) 333f else 323f,y-3.5f,3.2f,p)
            }

            glass(canvas, 12f, 83f, 112f, 113f, 0xFF5FCFFF.toInt())
            p.color = 0xFFBCEEFF.toInt()
            p.textSize = 9f
            p.textAlign = Paint.Align.LEFT
            canvas.drawText("◉ Listening...", 22f, 102f, p)

            glass(canvas, 235f, 392f, 348f, 457f, 0xFF5BC9F7.toInt())
            p.color = 0xFFECEBFF.toInt()
            p.textSize = 10f
            canvas.drawText("Battery status", 245f, 411f, p)
            p.textSize = 8f
            p.color = 0xFFB8C5E8.toInt()
            canvas.drawText("Live device information", 245f, 427f, p)
            canvas.drawText("See Device for current values", 245f, 441f, p)

            glass(canvas, 86f, 463f, 274f, 507f, 0xFFDA68E9.toInt())
            p.color = Color.WHITE
            p.textSize = 10f
            p.textAlign = Paint.Align.CENTER
            canvas.drawText("◉   Voice interface   )))", 180f, 481f, p)
            for (i in 0 until 25) {
                val h = 3f + (sin(i * .8 + phase * 8).toFloat().let { kotlin.math.abs(it) } * 11f)
                p.color = when (i % 3) { 0 -> 0xFF58DDFB.toInt(); 1 -> 0xFFB28AFF.toInt(); else -> 0xFFFF77CE.toInt() }
                canvas.drawRoundRect(RectF(126f+i*4.5f,497f-h,128f+i*4.5f,497f+h*.18f),1f,1f,p)
            }
            p.color = 0xFFD8D4EA.toInt()
            p.textSize = 7f
            canvas.drawText("HOME     SPEAKING     MUSIC     DASHBOARD     APPS",180f,516f,p)
        }

        private fun glass(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, glow: Int) {
            p.style = Paint.Style.FILL
            p.color = 0xD90A1022.toInt()
            p.setShadowLayer(13f,0f,0f,glow)
            rect.set(left,top,right,bottom)
            canvas.drawRoundRect(rect,13f,13f,p)
            p.clearShadowLayer()
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.2f
            p.shader = LinearGradient(left,top,right,bottom,
                intArrayOf(0xFF4DDCFF.toInt(),glow,0xFFB17AFF.toInt()),
                null,Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect,13f,13f,p)
            p.shader = null
            p.style = Paint.Style.FILL
        }
    }
}
