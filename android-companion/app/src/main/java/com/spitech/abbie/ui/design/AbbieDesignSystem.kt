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
 * Abbie's dark violet visual system. The optional abbie_bg drawable is supplied
 * by the app owner; a solid dark surface is used until that asset is added.
 */
internal object AbbieDesignSystem {
    fun color(role: String, theme: String): Int {
        val values = mapOf(
            "background" to 0xFF121212.toInt(),
            "surface" to 0xCC1A1A2E.toInt(),
            "text" to Color.WHITE,
            "muted" to 0xFFBDBDBD.toInt(),
            "accent" to 0xFF7C4DFF.toInt(),
            "accentSecondary" to 0xFF7C4DFF.toInt(),
            "violet" to 0xFF7C4DFF.toInt(),
            "heart" to 0xFF7C4DFF.toInt(),
            "border" to 0x667C4DFF.toInt(),
            "tile" to 0xCC1A1A2E.toInt(),
            "heroStart" to 0xFF7C4DFF.toInt(),
            "heroEnd" to 0xFF4527A0.toInt()
        )
        return values[role] ?: 0xFF7C4DFF.toInt()
    }

    fun pageSurface(context: Context, theme: String): Drawable {
        val imageId = context.resources.getIdentifier("abbie_bg", "drawable", context.packageName)
        val bitmap = if (imageId != 0) {
            try { BitmapFactory.decodeResource(context.resources, imageId) } catch (_: Exception) { null }
        } else null
        if (bitmap == null) return ColorDrawable(0xFF121212.toInt())
        val image = BitmapDrawable(context.resources, bitmap).apply { gravity = Gravity.FILL }
        return LayerDrawable(arrayOf(image, ColorDrawable(0x66000000)))
    }

    fun glassSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(0xCC1A1A2E.toInt())
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("border", theme))
        }
    }

    fun heroSurface(context: Context, theme: String, radiusDp: Float): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(color("heroStart", theme), color("heroEnd", theme))).apply {
            cornerRadius = radiusDp * density
            setStroke(density.toInt().coerceAtLeast(1), color("accent", theme))
        }
    }

    fun actionSurface(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(0xFF7C4DFF.toInt())
            cornerRadius = 15f * density
            setStroke(density.toInt().coerceAtLeast(1), 0x99FFFFFF.toInt())
        }
    }

    fun statusPill(context: Context, theme: String): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(0xCC1A1A2E.toInt())
            cornerRadius = 18f * density
            setStroke(density.toInt().coerceAtLeast(1), color("accent", theme))
        }
    }
}
