package com.spitech.abbie

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.media.FaceDetector
import android.os.Handler
import android.os.Looper
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import kotlin.math.max

/**
 * The supplied Abbie portrait with subtle breathing, head drift and face-aware eyelid blinks.
 * Animation follows the real listening/thinking/speaking state and stops when the view detaches.
 * If Android's legacy face detector cannot locate eyes in the source image, motion still works
 * and the blink overlay safely remains disabled rather than drawing over an incorrect region.
 */
internal class AbbieLivePortraitView(context: Context) : ImageView(context) {
    private data class EyeGeometry(
        val left: PointF,
        val right: PointF,
        val distance: Float,
        val leftSkin: Int,
        val rightSkin: Int,
        val lidColor: Int
    )

    private val density = resources.displayMetrics.density
    private val animationHandler = Handler(Looper.getMainLooper())
    private val eyeBitmap: Bitmap? = BitmapFactory.decodeResource(resources, R.drawable.abbie_portrait)
    private val eyeGeometry: EyeGeometry? = detectEyes(eyeBitmap)
    private val eyelidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val eyelidLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var blinkProgress = 0f
    private var mood = "idle"
    private var breathAnimator: ValueAnimator? = null
    private var swayAnimator: ValueAnimator? = null
    private var blinkAnimator: ValueAnimator? = null

    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            startBlink()
            animationHandler.postDelayed(this, nextBlinkDelay())
        }
    }

    init {
        setImageResource(R.drawable.abbie_portrait)
        scaleType = ScaleType.CENTER_CROP
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF65DCC8.toInt(), 0xFF789FA6.toInt())
        ).apply {
            cornerRadius = 24f * density
        }
        clipToOutline = true
        elevation = 9f * density
        setMood("idle")
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        pivotX = w / 2f
        pivotY = h * .30f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startMotion()
        animationHandler.removeCallbacks(blinkRunnable)
        animationHandler.postDelayed(blinkRunnable, nextBlinkDelay())
    }

    override fun onDetachedFromWindow() {
        animationHandler.removeCallbacksAndMessages(null)
        breathAnimator?.cancel()
        swayAnimator?.cancel()
        blinkAnimator?.cancel()
        breathAnimator = null
        swayAnimator = null
        blinkAnimator = null
        scaleX = 1f
        scaleY = 1f
        rotation = 0f
        rotationY = 0f
        translationX = 0f
        translationY = 0f
        blinkProgress = 0f
        super.onDetachedFromWindow()
    }

    fun setMood(value: String) {
        mood = when (value) {
            "listening", "thinking", "speaking" -> value
            else -> "idle"
        }
        val (accent, label) = when (mood) {
            "listening" -> 0xFF65DCC8.toInt() to "Listening"
            "thinking" -> 0xFFB9C5D0.toInt() to "Thinking"
            "speaking" -> 0xFF8AE0D0.toInt() to "Speaking"
            else -> 0xFF9DAFB5.toInt() to "Ready"
        }
        foreground = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            setStroke((2f * density).toInt().coerceAtLeast(1), accent)
            cornerRadius = 24f * density
        }
        contentDescription = "Abbie portrait. $label."
        invalidate()
    }

    private fun startMotion() {
        if (breathAnimator?.isRunning == true) return
        breathAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4_200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                val phase = it.animatedValue as Float
                val amplitude = when (mood) {
                    "speaking" -> .010f
                    "listening" -> .006f
                    "thinking" -> .004f
                    else -> .008f
                }
                val breath = (1f - kotlin.math.cos(phase * Math.PI * 2.0).toFloat()) * .5f
                scaleX = 1f + breath * amplitude * .45f
                scaleY = 1f + breath * amplitude
                translationY = -breath * 1.4f * density
            }
            start()
        }
        swayAnimator = ValueAnimator.ofFloat(-1f, 1f).apply {
            duration = 6_800L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val drift = it.animatedValue as Float
                val amount = when (mood) {
                    "thinking" -> .72f
                    "listening" -> .48f
                    "speaking" -> .22f
                    else -> .34f
                }
                rotation = drift * amount
                rotationY = drift * amount * .55f
                translationX = drift * .65f * density
            }
            start()
        }
    }

    private fun nextBlinkDelay(): Long {
        val range = when (mood) {
            "thinking" -> 2_800L..4_400L
            "listening" -> 3_800L..5_800L
            "speaking" -> 4_000L..6_000L
            else -> 3_000L..5_200L
        }
        return range.first + (Math.random() * (range.last - range.first)).toLong()
    }

    private fun startBlink() {
        if (eyeGeometry == null || blinkAnimator?.isRunning == true) return
        blinkAnimator = ValueAnimator.ofFloat(0f, 1f, 0f).apply {
            duration = 190L
            interpolator = LinearInterpolator()
            addUpdateListener {
                blinkProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val geometry = eyeGeometry ?: return
        if (blinkProgress <= 0.01f || eyeBitmap == null || width <= 0 || height <= 0) return
        val scale = max(width.toFloat() / eyeBitmap.width, height.toFloat() / eyeBitmap.height)
        val offsetX = (width - eyeBitmap.width * scale) * .5f
        val offsetY = (height - eyeBitmap.height * scale) * .5f
        val eyeWidth = geometry.distance * scale * .34f
        val eyeHeight = geometry.distance * scale * .19f
        drawEyelid(canvas, geometry.left, offsetX, offsetY, scale, eyeWidth, eyeHeight, geometry.leftSkin, geometry.lidColor)
        drawEyelid(canvas, geometry.right, offsetX, offsetY, scale, eyeWidth, eyeHeight, geometry.rightSkin, geometry.lidColor)
    }

    private fun drawEyelid(
        canvas: Canvas,
        sourceCenter: PointF,
        offsetX: Float,
        offsetY: Float,
        scale: Float,
        eyeWidth: Float,
        eyeHeight: Float,
        skinColor: Int,
        lidColor: Int
    ) {
        val centerX = sourceCenter.x * scale + offsetX
        val centerY = sourceCenter.y * scale + offsetY
        val coverHeight = eyeHeight * blinkProgress
        val top = centerY - eyeHeight * .48f
        val patch = RectF(centerX - eyeWidth * .58f, top, centerX + eyeWidth * .58f, top + coverHeight)
        eyelidPaint.color = skinColor
        canvas.drawRoundRect(patch, eyeHeight * .22f, eyeHeight * .22f, eyelidPaint)
        if (blinkProgress > .48f) {
            eyelidLinePaint.color = lidColor
            eyelidLinePaint.strokeWidth = max(1f, eyeHeight * .075f)
            val lineY = top + coverHeight * .91f
            canvas.drawLine(centerX - eyeWidth * .46f, lineY, centerX + eyeWidth * .46f, lineY, eyelidLinePaint)
        }
    }

    private fun detectEyes(source: Bitmap?): EyeGeometry? {
        if (source == null || source.width < 2 || source.height < 2) return null
        val sampleWidth = (minOf(source.width, 512) / 2) * 2
        if (sampleWidth < 2) return null
        val sampleHeight = (source.height.toFloat() * sampleWidth / source.width).toInt().coerceAtLeast(2)
        val scaled = Bitmap.createScaledBitmap(source, sampleWidth, sampleHeight, true)
        val rgb = if (scaled.config == Bitmap.Config.RGB_565) scaled else scaled.copy(Bitmap.Config.RGB_565, false)
        return try {
            val faces = arrayOfNulls<FaceDetector.Face>(1)
            val count = FaceDetector(rgb.width, rgb.height, 1).findFaces(rgb, faces)
            val face = if (count > 0) faces.firstOrNull() else null
            if (face == null || face.confidence() < .35f) return null
            val midpoint = PointF()
            face.getMidPoint(midpoint)
            val sampleDistance = face.eyesDistance()
            if (sampleDistance <= 1f) return null
            val xScale = source.width.toFloat() / rgb.width
            val yScale = source.height.toFloat() / rgb.height
            val centerX = midpoint.x * xScale
            val centerY = midpoint.y * yScale
            val distance = sampleDistance * xScale
            val left = PointF(centerX - distance * .5f, centerY)
            val right = PointF(centerX + distance * .5f, centerY)
            EyeGeometry(
                left,
                right,
                distance,
                sampleSkin(source, left.x, left.y, distance),
                sampleSkin(source, right.x, right.y, distance),
                0xFF65483F.toInt()
            )
        } catch (_: Exception) {
            null
        } finally {
            if (rgb !== source && rgb !== scaled && !rgb.isRecycled) rgb.recycle()
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        }
    }

    private fun sampleSkin(bitmap: Bitmap, x: Float, y: Float, distance: Float): Int {
        val sampleX = x.coerceIn(0f, (bitmap.width - 1).toFloat()).toInt()
        val sampleY = (y - distance * .18f).coerceIn(0f, (bitmap.height - 1).toFloat()).toInt()
        return bitmap.getPixel(sampleX, sampleY)
    }
}
