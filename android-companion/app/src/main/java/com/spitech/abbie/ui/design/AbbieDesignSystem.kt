package com.spitech.abbie.ui.design

import android.content.Context
import android.graphics.drawable.GradientDrawable

/**
 * Shared visual tokens and surfaces for Abbie's cinematic glass interface.
 * Keeping these primitives central prevents screen-by-screen style drift.
 */
internal object AbbieDesignSystem {
    fun color(role: String, theme: String): Int {
        val accent = when (theme) {
            "professional" -> 0xFF70E6D0.toInt()
            "dark" -> 0xFFB28AFF.toInt()
            "samsung" -> 0xFFFF82D1.toInt()
            else -> 0xFF5ADFFF.toInt()
        }
        val values = mapOf(
            "background" to 0xFF070A16.toInt(),
            "surface" to 0xE90E1528.toInt(),
            "text" to 0xFFF3F5FF.toInt(),
            "muted" to 0xFFA6B1C9.toInt(),
            "accent" to accent,
            "border" to 0x665B6F9D.toInt(),
            "tile" to 0xFF151D33.toInt(),
            "heroStart" to 0xFF302052.toInt(),
            "heroEnd" to 0xFF0B5264.toInt()
        )
        return values[role] ?: accent
    }

    fun glassSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xE9162038.toInt(), 0xE90B1225.toInt())
        ).apply {
            cornerRadius = radiusDp * density
            setStroke((density).toInt().coerceAtLeast(1), color("border", theme))
        }
    }

    fun heroSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF332052.toInt(), 0xFF0A4B60.toInt())
        ).apply {
            cornerRadius = radiusDp * density
            setStroke((density).toInt().coerceAtLeast(1), color("accent", theme))
        }
    }

    fun actionSurface(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val accent = color("accent", theme)
        return GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF236A86.toInt(), accent, 0xFF7352A6.toInt())
        ).apply {
            cornerRadius = 15f * density
            setStroke((density).toInt().coerceAtLeast(1), 0x99D8F5FF.toInt())
        }
    }

    fun statusPill(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(0x332A91A8)
            cornerRadius = 18f * density
            setStroke((density).toInt().coerceAtLeast(1), color("accent", theme))
        }
    }
}
