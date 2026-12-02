package com.spitech.abbie.ui.design

import android.content.Context
import android.graphics.drawable.GradientDrawable

/**
 * Unified instrument-grade visual system shared across every Abbie tab.
 * Deep graphite surfaces, restrained teal/amber accents and layered glass
 * establish one consistent visual language throughout the app.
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
        val values = mapOf(
            "background" to 0xFF080F17.toInt(),
            "surface" to 0xF21A2732.toInt(),
            "text" to 0xFFF0F5F8.toInt(),
            "muted" to 0xFF9EAFBA.toInt(),
            "accent" to if (hybrid) 0xFF63D8C6.toInt() else accent,
            "accentSecondary" to if (hybrid) 0xFFFFB45C.toInt() else secondary,
            "violet" to 0xFF8296A8.toInt(),
            "heart" to 0xFFE99AA8.toInt(),
            "border" to 0x665E7888,
            "tile" to 0xFF111D27.toInt(),
            "heroStart" to 0xFF1D514C.toInt(),
            "heroEnd" to 0xFF183B50.toInt()
        )
        return values[role] ?: accent
    }

    fun pageSurface(context: Context, theme: String): GradientDrawable {
        val colors = intArrayOf(0xFF080F17.toInt(), color("background", theme), 0xFF101C27.toInt())
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
    }

    fun glassSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val colors = intArrayOf(0xF2253542.toInt(), 0xF20D1822.toInt())
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("border", theme))
        }
    }

    fun heroSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val colors = intArrayOf(0xFF315B5A.toInt(), color("heroStart", theme), color("heroEnd", theme))
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("accent", theme))
        }
    }

    fun actionSurface(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val colors = intArrayOf(0xFF233D49.toInt(), color("accent", theme), color("accentSecondary", theme))
        return GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
            cornerRadius = 15f * density
            setStroke(density.toInt().coerceAtLeast(1), 0x99FFFFFF.toInt())
        }
    }

    fun statusPill(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val accent = color("accent", theme)
        return GradientDrawable().apply {
            setColor(0xFF172A34.toInt())
            cornerRadius = 18f * density
            setStroke(density.toInt().coerceAtLeast(1), accent)
        }
    }
}
