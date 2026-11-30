package com.spitech.abbie

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.widget.FrameLayout
import kotlin.math.cos
import kotlin.math.sin

/** Neon holographic presentation frame for Abbie's existing, user-selected portrait. */
internal class HolographicPortraitFrame(context: Context) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringBounds = RectF()
    private val ringX = floatArrayOf(112f, 124f, 103f, 135f)
    private val ringY = floatArrayOf(145f, 132f, 166f, 112f)
    private val ringColors = intArrayOf(0x9959DDFB.toInt(), 0xAA9A71FF.toInt(), 0x88EF55D5.toInt(), 0x8850A9FF.toInt())
    private var phase = 0f
    private val enabled = mutableMapOf("left-hand" to true, "right-hand" to true, "heart" to true, "rings" to true, "particles" to true)
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 5200L
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        contentDescription = "Abbie surrounded by animated blue, cyan and violet holographic effects"
    }

    fun setAuraEnabled(effect: String, value: Boolean) {
        enabled[effect] = value
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        if (enabled["rings"] == true) {
            val pulse = 1f + phase * .035f
            for (index in ringX.indices) {
                val color = ringColors[index]
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (if (index == 0) 1.8f else 1.1f) * density
                paint.color = color
                paint.setShadowLayer(9f*density,0f,0f,color)
                canvas.save()
                canvas.rotate(phase*18f*(if(index%2==0) 1f else -1f)+index*32f,cx,cy)
                ringBounds.set(
                    cx-ringX[index]*density*pulse, cy-ringY[index]*density,
                    cx+ringX[index]*density*pulse, cy+ringY[index]*density
                )
                canvas.drawOval(ringBounds,paint)
                canvas.restore()
            }
            paint.clearShadowLayer()
        }
        if (enabled["particles"] == true) for (i in 0 until 24) {
            val angle=i*(Math.PI/12.0)+phase*.42
            val rx=(119f+(i%4)*8f)*density
            val ry=(132f+(i%3)*7f)*density
            paint.style=Paint.Style.FILL
            paint.color=if(i%2==0) 0xFF66E8F4.toInt() else 0xFFC09AFF.toInt()
            paint.alpha=(100+120*phase).toInt().coerceIn(0,255)
            paint.setShadowLayer(5f*density,0f,0f,paint.color)
            canvas.drawCircle(cx+cos(angle).toFloat()*rx,cy+sin(angle).toFloat()*ry,(1.3f+(i%3)*.5f)*density,paint)
        }
        paint.clearShadowLayer()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val cx=width/2f; val cy=height/2f
        if(enabled["left-hand"]==true) drawEarth(canvas,cx-112f*density,cy+10f*density)
        if(enabled["right-hand"]==true) drawHeart(canvas,cx+112f*density,cy+10f*density)
        if(enabled["heart"]==true) drawHeart(canvas,cx,cy+104f*density,.43f)
    }

    private fun drawEarth(canvas: Canvas,x:Float,y:Float) {
        val r=21f*density
        paint.style=Paint.Style.FILL
        paint.shader=RadialGradient(x-r*.3f,y-r*.35f,r*1.6f,
            intArrayOf(0xFFB9FFFF.toInt(),0xFF16BFFF.toInt(),0xFF0750B8.toInt(),0x002060FF),null,Shader.TileMode.CLAMP)
        paint.setShadowLayer(12f*density,0f,0f,0xFF00CFFF.toInt())
        canvas.drawCircle(x,y,r,paint)
        paint.shader=null; paint.clearShadowLayer()
        paint.style=Paint.Style.STROKE; paint.strokeWidth=1f*density; paint.color=0xCCB7FFFF.toInt()
        canvas.drawOval(RectF(x-r*.43f,y-r,x+r*.43f,y+r),paint)
        canvas.drawOval(RectF(x-r,y-r*.45f,x+r,y+r*.45f),paint)
        val land=Path().apply {
            moveTo(x-r*.68f,y-r*.36f);lineTo(x-r*.3f,y-r*.53f);lineTo(x-r*.05f,y-r*.24f)
            lineTo(x-r*.18f,y+r*.05f);lineTo(x-r*.42f,y+r*.12f);lineTo(x-r*.58f,y-r*.04f);close()
            moveTo(x+r*.05f,y-r*.16f);lineTo(x+r*.48f,y-r*.3f);lineTo(x+r*.62f,y-r*.02f)
            lineTo(x+r*.36f,y+r*.12f);lineTo(x+r*.27f,y+r*.52f);lineTo(x+r*.04f,y+r*.22f);close()
        }
        paint.style=Paint.Style.FILL;paint.color=0xFF7FFFF5.toInt();canvas.drawPath(land,paint)
    }

    private fun drawHeart(canvas:Canvas,x:Float,y:Float,scale:Float=1f) {
        val s=density*scale
        val path=Path().apply {
            moveTo(x,y+17f*s);cubicTo(x-31f*s,y-2f*s,x-22f*s,y-29f*s,x,y-14f*s)
            cubicTo(x+22f*s,y-29f*s,x+31f*s,y-2f*s,x,y+17f*s);close()
        }
        paint.style=Paint.Style.STROKE;paint.strokeWidth=2f*density;paint.color=0xFFFF83DA.toInt()
        paint.setShadowLayer(12f*density,0f,0f,0xFFFF43CB.toInt());canvas.drawPath(path,paint)
        paint.clearShadowLayer();paint.strokeWidth=1f*density;paint.color=0xFFBBA0FF.toInt();canvas.drawPath(path,paint)
    }
}
