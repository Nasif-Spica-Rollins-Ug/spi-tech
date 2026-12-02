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
        val accent = 0xFFDA4D8A.toInt()
        val secondary = 0xFFB56AE8.toInt()
        val values = mapOf(
            "background" to 0xFFFFF8FC.toInt(),
            "surface" to 0xF2FFFFFF.toInt(),
            "text" to 0xFF382638.toInt(),
            "muted" to 0xFF806B7C.toInt(),
            "accent" to accent,
            "accentSecondary" to secondary,
            "violet" to 0xFFB56AE8.toInt(),
            "heart" to 0xFFE84D91.toInt(),
            "border" to 0xFFFFC7DD.toInt(),
            "tile" to 0xFFFFEFF6.toInt(),
            "heroStart" to 0xFFDA4D8A.toInt(),
            "heroEnd" to 0xFF8E3D8F.toInt()
        )
        return values[role] ?: accent
    }

    fun pageSurface(context: Context, theme: String): GradientDrawable {
        val colors = intArrayOf(0xFFFFF8FC.toInt(), color("background", theme), 0xFFFFEDF5.toInt())
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
    }

    fun glassSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val colors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFF4F9.toInt())
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("border", theme))
        }
    }

    fun heroSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val colors = intArrayOf(color("heroStart", theme), color("heroEnd", theme))
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("accent", theme))
        }
    }

    fun actionSurface(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val colors = intArrayOf(0xFFDA4D8A.toInt(), color("accent", theme), color("accentSecondary", theme))
        return GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
            cornerRadius = 15f * density
            setStroke(density.toInt().coerceAtLeast(1), 0x99FFFFFF.toInt())
        }
    }

    fun statusPill(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        val accent = color("accent", theme)
        return GradientDrawable().apply {
            setColor(0xFFFFEAF3.toInt())
            cornerRadius = 18f * density
            setStroke(density.toInt().coerceAtLeast(1), accent)
        }
    }
}
