package com.spitech.abbie.ui.design

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity

/**
 * Shared visual language for Abbie.
 *
 * Keep palette decisions here so screens and native components can share the
 * same graphite, teal, silver and slate foundation. Legacy theme identifiers
 * are normalised at the boundary to avoid breaking existing installations.
 */
internal object AbbieDesignSystem {
    private data class Palette(
        val background: Int,
        val surface: Int,
        val tile: Int,
        val text: Int,
        val muted: Int,
        val accent: Int,
        val accentSecondary: Int,
        val border: Int,
        val heroStart: Int,
        val heroEnd: Int
    )

    private val hybrid = Palette(
        background = 0xFF0B1217.toInt(),
        surface = 0xE61A2930.toInt(),
        tile = 0xE6192A32.toInt(),
        text = 0xFFF0F6F6.toInt(),
        muted = 0xFF9DAFB5.toInt(),
        accent = 0xFF65DCC8.toInt(),
        accentSecondary = 0xFF9BC9CE.toInt(),
        border = 0x665D9A98.toInt(),
        heroStart = 0xFF245A58.toInt(),
        heroEnd = 0xFF142B35.toInt()
    )

    private val professional = Palette(
        background = 0xFF101820.toInt(),
        surface = 0xE61D2A34.toInt(),
        tile = 0xE61B2932.toInt(),
        text = 0xFFEAF0F3.toInt(),
        muted = 0xFFA5B2BB.toInt(),
        accent = 0xFF83C8C0.toInt(),
        accentSecondary = 0xFFB3C4CC.toInt(),
        border = 0x665D8588.toInt(),
        heroStart = 0xFF34565A.toInt(),
        heroEnd = 0xFF1A2A36.toInt()
    )

    private val dark = Palette(
        background = 0xFF090D12.toInt(),
        surface = 0xE6182029.toInt(),
        tile = 0xE6172029.toInt(),
        text = 0xFFF0F2F4.toInt(),
        muted = 0xFFA3ADB7.toInt(),
        accent = 0xFFB9C5D0.toInt(),
        accentSecondary = 0xFF8295A5.toInt(),
        border = 0x667E8D9B.toInt(),
        heroStart = 0xFF394957.toInt(),
        heroEnd = 0xFF151E28.toInt()
    )

    private val samsung = Palette(
        background = 0xFF0D1520.toInt(),
        surface = 0xE61A2838.toInt(),
        tile = 0xE619293B.toInt(),
        text = 0xFFF0F6FC.toInt(),
        muted = 0xFFA6B8CA.toInt(),
        accent = 0xFF86CBFF.toInt(),
        accentSecondary = 0xFF71D8D0.toInt(),
        border = 0x6673A9C7.toInt(),
        heroStart = 0xFF285B78.toInt(),
        heroEnd = 0xFF172A40.toInt()
    )

    fun normaliseTheme(theme: String?): String = when (theme?.lowercase()) {
        "hybrid", "abbie-bright", "futuristic", null -> "hybrid"
        "professional" -> "professional"
        "dark" -> "dark"
        "samsung" -> "samsung"
        else -> "hybrid"
    }

    private fun palette(theme: String): Palette = when (normaliseTheme(theme)) {
        "professional" -> professional
        "dark" -> dark
        "samsung" -> samsung
        else -> hybrid
    }

    fun color(role: String, theme: String): Int {
        val p = palette(theme)
        return when (role) {
            "background" -> p.background
            "surface" -> p.surface
            "tile" -> p.tile
            "text" -> p.text
            "muted" -> p.muted
            "accent", "violet", "heart" -> p.accent
            "accentSecondary" -> p.accentSecondary
            "border" -> p.border
            "heroStart" -> p.heroStart
            "heroEnd" -> p.heroEnd
            else -> p.accent
        }
    }

    fun pageSurface(context: Context, theme: String): Drawable {
        val imageId = context.resources.getIdentifier("abbie_bg", "drawable", context.packageName)
        val bitmap = if (imageId != 0) {
            try { BitmapFactory.decodeResource(context.resources, imageId) } catch (_: Exception) { null }
        } else null
        if (bitmap == null) return ColorDrawable(color("background", theme))
        val image = BitmapDrawable(context.resources, bitmap).apply { gravity = Gravity.FILL }
        val scrim = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xD9081118.toInt(), 0xB90D1820.toInt())
        )
        return LayerDrawable(arrayOf(image, scrim))
    }

    fun glassSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(color("surface", theme))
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
        val accent = color("accent", theme)
        val base = blend(color("surface", theme), accent, 0.24f)
        val edge = blend(accent, Color.WHITE, 0.12f)
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(blend(base, Color.WHITE, 0.045f), base)
        ).apply {
            cornerRadius = 15f * density
            setStroke(density.toInt().coerceAtLeast(1), edge)
        }
    }

    fun statusPill(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(color("tile", theme))
            cornerRadius = 18f * density
            setStroke(density.toInt().coerceAtLeast(1), color("accent", theme))
        }
    }

    private fun blend(from: Int, to: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        val inverse = 1f - t
        return Color.argb(
            (Color.alpha(from) * inverse + Color.alpha(to) * t).toInt(),
            (Color.red(from) * inverse + Color.red(to) * t).toInt(),
            (Color.green(from) * inverse + Color.green(to) * t).toInt(),
            (Color.blue(from) * inverse + Color.blue(to) * t).toInt()
        )
    }
}
