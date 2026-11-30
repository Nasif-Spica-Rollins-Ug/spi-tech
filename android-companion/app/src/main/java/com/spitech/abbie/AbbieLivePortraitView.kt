package com.spitech.abbie

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.media.FaceDetector
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageView

/** The user's selected portrait, kept recognizable while gently animated on the home screen. */
internal class AbbieLivePortraitView(context: Context) : ImageView(context) {
    private val density = resources.displayMetrics.density
    private var animation: AnimatorSet? = null
    private var mood = "idle"
    private val blinkHandler = Handler(Looper.getMainLooper())
    private var blinkAnimator: ValueAnimator? = null
    private var blinkProgress = 0f
    private var leftEyeX = -1f
    private var rightEyeX = -1f
    private var eyeY = -1f
    private var eyeRadiusX = 0f
    private var eyeRadiusY = 0f
    private var eyelidColor = 0xFFD9A98F.toInt()
    private val eyelidRect = RectF()
    private val eyelidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val eyelidLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val blinkRunnable = object : Runnable {
        override fun run() {
            startBlink()
            val delay = when (mood) {
                "listening" -> 2600L
                "thinking" -> 3300L
                "speaking" -> 2100L
                else -> 3600L
            } + kotlin.random.Random.nextLong(0L, 1800L)
            blinkHandler.postDelayed(this, delay)
        }
    }

    init {
        setImageResource(R.drawable.abbie_portrait)
        scaleType = ScaleType.CENTER_CROP
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF9B7BFF.toInt(), 0xFF4CCED0.toInt())
        ).apply { cornerRadius = 24f * density }
        foreground = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            setStroke((1.4f * density).toInt().coerceAtLeast(1), 0xCCBFAEFF.toInt())
            cornerRadius = 24f * density
        }
        clipToOutline = true
        outlineProvider = ViewOutlineProvider.BACKGROUND
        elevation = 9f * density
        contentDescription = "Abbie portrait"
    }

    fun setMood(value: String) {
        mood = value
        restartAnimation()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        detectEyePositions()
        restartAnimation()
        blinkHandler.removeCallbacks(blinkRunnable)
        blinkHandler.postDelayed(blinkRunnable, 1800L)
    }

    override fun onDetachedFromWindow() {
        animation?.cancel()
        animation = null
        blinkAnimator?.cancel()
        blinkAnimator = null
        blinkHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        detectEyePositions()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        if (blinkProgress <= 0f || leftEyeX < 0f || rightEyeX < 0f || eyeY < 0f) return
        val coverHeight = eyeRadiusY * 2f * blinkProgress
        val halfWidth = eyeRadiusX
        for (x in floatArrayOf(leftEyeX, rightEyeX)) {
            eyelidRect.set(x - halfWidth, eyeY - coverHeight / 2f, x + halfWidth, eyeY + coverHeight / 2f)
            eyelidPaint.color = eyelidColor
            canvas.drawRoundRect(eyelidRect, coverHeight / 2f, coverHeight / 2f, eyelidPaint)
            eyelidLinePaint.color = darken(eyelidColor)
            eyelidLinePaint.strokeWidth = (0.8f * density).coerceAtLeast(1f)
            canvas.drawLine(x - halfWidth * .72f, eyeY, x + halfWidth * .72f, eyeY, eyelidLinePaint)
        }
    }

    private fun detectEyePositions() {
        val bitmap = (drawable as? BitmapDrawable)?.bitmap ?: return
        if (width <= 0 || height <= 0 || bitmap.width < 2 || bitmap.height < 2) return
        Thread {
            try {
                val rgb = bitmap.copy(Bitmap.Config.RGB_565, false) ?: return@Thread
                val faces = arrayOfNulls<FaceDetector.Face>(1)
                val count = FaceDetector(rgb.width, rgb.height, 1).findFaces(rgb, faces)
                val face = if (count > 0) faces[0] else null
                if (face != null && face.confidence() >= FaceDetector.Face.CONFIDENCE_THRESHOLD) {
                    val midpoint = PointF()
                    face.getMidPoint(midpoint)
                    val eyeDistance = face.eyesDistance()
                    if (eyeDistance > 1f) {
                        val scale = maxOf(width.toFloat() / rgb.width, height.toFloat() / rgb.height)
                        val cropX = (rgb.width * scale - width) / 2f
                        val cropY = (rgb.height * scale - height) / 2f
                        val left = (midpoint.x - eyeDistance / 2f) * scale - cropX
                        val right = (midpoint.x + eyeDistance / 2f) * scale - cropX
                        val y = midpoint.y * scale - cropY
                        val sampleX = midpoint.x.toInt().coerceIn(0, rgb.width - 1)
                        val sampleY = (midpoint.y - eyeDistance * .28f).toInt().coerceIn(0, rgb.height - 1)
                        val skin = rgb.getPixel(sampleX, sampleY)
                        val radiusX = eyeDistance * .23f * scale
                        val radiusY = eyeDistance * .13f * scale
                        post {
                            leftEyeX = left
                            rightEyeX = right
                            eyeY = y
                            eyeRadiusX = radiusX
                            eyeRadiusY = radiusY
                            eyelidColor = skin
                            invalidate()
                        }
                    }
                }
                rgb.recycle()
            } catch (_: Exception) { }
        }.start()
    }

    private fun startBlink() {
        if (leftEyeX < 0f || rightEyeX < 0f || eyeY < 0f || blinkAnimator?.isRunning == true) return
        blinkAnimator = ValueAnimator.ofFloat(0f, 1f, 0f).apply {
            duration = 145L
            addUpdateListener {
                blinkProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun darken(color: Int): Int = Color.rgb(
        (Color.red(color) * .78f).toInt(),
        (Color.green(color) * .78f).toInt(),
        (Color.blue(color) * .78f).toInt()
    )

    private fun restartAnimation() {
        animation?.cancel()
        if (!isAttachedToWindow) return
        val duration = when (mood) {
            "listening" -> 1900L
            "thinking" -> 2600L
            "speaking" -> 1500L
            else -> 3600L
        }
        val breatheX = ObjectAnimator.ofFloat(this, View.SCALE_X, 1f, 1.018f, 1f).apply {
            this.duration = duration
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.RESTART
        }
        val breatheY = ObjectAnimator.ofFloat(this, View.SCALE_Y, 1f, 1.018f, 1f).apply {
            this.duration = duration
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.RESTART
        }
        val float = ObjectAnimator.ofFloat(this, View.TRANSLATION_Y, 0f, -3.5f * density, 0f).apply {
            this.duration = duration
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.RESTART
        }
        val gentleHeadTurn = ObjectAnimator.ofFloat(this, View.ROTATION, -0.22f, 0.18f, 0f).apply {
            this.duration = duration * 2
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.RESTART
        }
        val listeningLean = ObjectAnimator.ofFloat(this, View.TRANSLATION_X,
            if (mood == "listening") -1.8f * density else 0f,
            if (mood == "listening") 1.8f * density else 0f,
            0f).apply {
            this.duration = duration
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.RESTART
        }
        animation = AnimatorSet().apply {
            playTogether(breatheX, breatheY, float, gentleHeadTurn, listeningLean)
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }
}