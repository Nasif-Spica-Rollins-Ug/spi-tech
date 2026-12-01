package com.spitech.abbie.ui.design

import android.content.Context
import android.graphics.drawable.GradientDrawable

/**
 * Hybrid Futuristic Luxury design tokens and reusable Android surfaces.
 * Deep midnight glass is layered with neon rose, electric violet and cyan.
 */
internal object AbbieDesignSystem {
    fun color(role: String, theme: String): Int {
        val accent = when (theme) {
            "professional" -> 0xFF70E6D0.toInt()
            "dark" -> 0xFFB28AFF.toInt()
            "samsung" -> 0xFFFF79C8.toInt()
            else -> 0xFFFF67C8.toInt()
        }
        val secondary = when (theme) {
            "professional" -> 0xFF5ADFFF.toInt()
            "dark" -> 0xFF6FCBFF.toInt()
            else -> 0xFF54DDF7.toInt()
        }
        val values = mapOf(
            "background" to 0xFF070713.toInt(),
            "surface" to 0xF217192D.toInt(),
            "text" to 0xFFF8F4FF.toInt(),
            "muted" to 0xFFB6B0CC.toInt(),
            "accent" to accent,
            "accentSecondary" to secondary,
            "violet" to 0xFFB18BFF.toInt(),
            "heart" to 0xFFFF79D2.toInt(),
            "border" to 0x806C719C.toInt(),
            "tile" to 0xFF17182E.toInt(),
            "heroStart" to 0xFF3A1B50.toInt(),
            "heroEnd" to 0xFF073B4C.toInt()
        )
        return values[role] ?: accent
    }

    fun pageSurface(context: Context, theme: String): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF0B0D20.toInt(), color("background", theme), 0xFF101027.toInt())
        )
    }

    fun glassSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xF21D1C35.toInt(), 0xE90D1023.toInt())
        ).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("border", theme))
        }
    }

    fun heroSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(color("heroStart", theme), color("violet", theme), color("heroEnd", theme))
        ).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("accent", theme))
        }
    }

    fun actionSurface(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF7845A7.toInt(), color("accent", theme), color("accentSecondary", theme))
        ).apply {
            cornerRadius = 15f * density
            setStroke(density.toInt().coerceAtLeast(1), 0x99D8F5FF.toInt())
        }
    }

    fun statusPill(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val accent = color("accent", theme)
        return GradientDrawable().apply {
            setColor(accent and 0x22FFFFFF)
            cornerRadius = 18f * density
            setStroke(density.toInt().coerceAtLeast(1), accent)
        }
    }
}
