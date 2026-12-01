package com.spitech.abbie.ui.design

import android.content.Context
import android.graphics.drawable.GradientDrawable

/**
 * Abbie's Heart-Tech visual system.
 *
 * The default Hybrid theme is deliberately bright and joyful: luminous rose,
 * violet and cyan accents sit on soft blush/lilac surfaces. Other saved
 * appearance presets retain their own colour identities.
 */
internal object AbbieDesignSystem {
    fun color(role: String, theme: String): Int {
        val hybrid = theme == "hybrid"
        val accent = when (theme) {
            "professional" -> 0xFF70E6D0.toInt()
            "dark" -> 0xFFB28AFF.toInt()
            "samsung" -> 0xFFFF79C8.toInt()
            else -> 0xFFFF2998.toInt()
        }
        val secondary = when (theme) {
            "professional" -> 0xFF5ADFFF.toInt()
            "dark" -> 0xFF6FCBFF.toInt()
            else -> 0xFF16BFEA.toInt()
        }
        val values = if (hybrid) {
            mapOf(
                "background" to 0xFFFFF2FA.toInt(),
                "surface" to 0xF9FFFFFF.toInt(),
                "text" to 0xFF291238.toInt(),
                "muted" to 0xFF765B83.toInt(),
                "accent" to accent,
                "accentSecondary" to secondary,
                "violet" to 0xFF8752F4.toInt(),
                "heart" to 0xFFFF329E.toInt(),
                "border" to 0x66E85AAE.toInt(),
                "tile" to 0xFFFFF9FD.toInt(),
                "heroStart" to 0xFFFF54A9.toInt(),
                "heroEnd" to 0xFF16BFEA.toInt()
            )
        } else {
            mapOf(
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
        }
        return values[role] ?: accent
    }

    fun pageSurface(context: Context, theme: String): GradientDrawable {
        val colors = if (theme == "hybrid") {
            intArrayOf(0xFFFFEAF6.toInt(), 0xFFF7F0FF.toInt(), 0xFFEAFBFF.toInt())
        } else {
            intArrayOf(0xFF0B0D20.toInt(), color("background", theme), 0xFF101027.toInt())
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
    }

    fun glassSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val colors = if (theme == "hybrid") {
            intArrayOf(0xF9FFFFFF.toInt(), 0xEEFDF4FF.toInt())
        } else {
            intArrayOf(0xF21D1C35.toInt(), 0xE90D1023.toInt())
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("border", theme))
        }
    }

    fun heroSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val colors = if (theme == "hybrid") {
            intArrayOf(0xFFFF5EAD.toInt(), 0xFF9859F5.toInt(), 0xFF19BFE8.toInt())
        } else {
            intArrayOf(color("heroStart", theme), color("violet", theme), color("heroEnd", theme))
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("accent", theme))
        }
    }

    fun actionSurface(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val colors = if (theme == "hybrid") {
            intArrayOf(0xFFD81783.toInt(), 0xFF8646E8.toInt(), 0xFF087DAA.toInt())
        } else {
            intArrayOf(0xFF7845A7.toInt(), color("accent", theme), color("accentSecondary", theme))
        }
        return GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
            cornerRadius = 15f * density
            setStroke(density.toInt().coerceAtLeast(1), 0x99FFFFFF.toInt())
        }
    }

    fun statusPill(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val accent = color("accent", theme)
        return GradientDrawable().apply {
            setColor(if (theme == "hybrid") 0xFFFFE0F1.toInt() else accent and 0x22FFFFFF)
            cornerRadius = 18f * density
            setStroke(density.toInt().coerceAtLeast(1), accent)
        }
    }
}
