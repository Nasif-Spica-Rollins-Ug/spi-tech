package com.spitech.abbie

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageView

/** The user's selected portrait, kept recognizable while gently animated on the home screen. */
internal class AbbieLivePortraitView(context: Context) : ImageView(context) {
    private val density = resources.displayMetrics.density
    private var animation: AnimatorSet? = null
    private var mood = "idle"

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
        restartAnimation()
    }

    override fun onDetachedFromWindow() {
        animation?.cancel()
        animation = null
        super.onDetachedFromWindow()
    }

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