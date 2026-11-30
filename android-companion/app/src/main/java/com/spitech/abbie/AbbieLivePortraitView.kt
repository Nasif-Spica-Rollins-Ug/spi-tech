package com.spitech.abbie

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView

/**
 * Static portrait with a state-linked accent. It does not run idle breathing,
 * random blinking, or autonomous head motion; the border reflects real voice state.
 */
internal class AbbieLivePortraitView(context: Context) : ImageView(context) {
    private val density = resources.displayMetrics.density

    init {
        setImageResource(R.drawable.abbie_portrait)
        scaleType = ScaleType.CENTER_CROP
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF9B7BFF.toInt(), 0xFF4CCED0.toInt())
        ).apply {
            cornerRadius = 24f * density
        }
        clipToOutline = true
        elevation = 9f * density
        setMood("idle")
    }

    fun setMood(value: String) {
        val (accent, label) = when (value) {
            "listening" -> 0xFF58DDFB.toInt() to "Listening"
            "thinking" -> 0xFFB28AFF.toInt() to "Thinking"
            "speaking" -> 0xFFFF77CE.toInt() to "Speaking"
            else -> 0xFF8D9AB8.toInt() to "Ready"
        }
        foreground = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            setStroke((2f * density).toInt().coerceAtLeast(1), accent)
            cornerRadius = 24f * density
        }
        contentDescription = "Abbie portrait. $label."
        invalidate()
    }
}
