package com.spitech.abbie.ui.design

import android.content.Context
import android.graphics.drawable.GradientDrawable

/**
 * Shared Hybrid Futuristic Luxury tokens and surfaces.
 * Dark glass foundations are balanced with luminous rose, violet and cyan accents.
 */
internal object AbbieDesignSystem {
    fun color(role: String, theme: String): Int {
        val accent = when (theme) {
            "hybrid", "samsung" -> 0xFFFF79C8.toInt()
            "professional" -> 0xFF70E6D0.toInt()
            "dark" -> 0xFFB28AFF.toInt()
            else -> 0xFF5ADFFF.toInt()
        }
        val values = mapOf(
            "background" to 0xFF070914.toInt(),
            "surface" to 0xE912172A.toInt(),
            "text" to 0xFFF7F4FF.toInt(),
            "muted" to 0xFFAEB7D0.toInt(),
            "accent" to accent,
            "accentSecondary" to 0xFF54DDF7.toInt(),
            "violet" to 0xFFB18BFF.toInt(),
            "heart" to 0xFFFF79C8.toInt(),
            "border" to 0x665F6D9A.toInt(),
            "tile" to 0xFF171D34.toInt(),
            "heroStart" to 0xFF3A1D52.toInt(),
            "heroEnd" to 0xFF08475A.toInt()
        )
        return values[role] ?: accent
    }

    fun glassSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xE91A2037.toInt(), 0xE90B1021.toInt())
        ).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("border", theme))
        }
    }

    fun heroSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(color("heroStart", theme), color("heroEnd", theme))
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
        return GradientDrawable().apply {
            setColor(0x332A91A8)
            cornerRadius = 18f * density
            setStroke(density.toInt().coerceAtLeast(1), color("accent", theme))
        }
    }
}
