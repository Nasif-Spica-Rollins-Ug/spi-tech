package com.spitech.abbie

import android.content.Context
import android.util.AttributeSet
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View

/**
 * Compact, shaded 3D-style object illustrations for Abbie's native UI.
 * Home shortcut artwork is drawn as layered, volumetric forms rather than
 * thin glyphs. The parent tile supplies the coloured circular pedestal.
 */
class AbbieIconView(context: Context, private val kind: String) : View(context) {
    constructor(context: Context) : this(context, "abbie")
    constructor(context: Context, attrs: AttributeSet?) : this(context, "abbie")
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : this(context, "abbie")

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val density = resources.displayMetrics.density

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        contentDescription = when (kind.lowercase()) {
            "battery" -> "Three-dimensional battery"
            "network" -> "Three-dimensional Wi-Fi signal"
            "phone" -> "Three-dimensional smartphone"
            "security" -> "Three-dimensional security shield"
            "spi_tech" -> "Three-dimensional Spi_tech cloud server"
            "activity" -> "Three-dimensional activity waveform"
            else -> kind
        }
    }

    private fun solid(color: Int, style: Paint.Style = Paint.Style.FILL, width: Float = 1f) {
        p.shader = null
        p.color = color
        p.style = style
        p.strokeWidth = width
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.clearShadowLayer()
    }

    private fun linear(x0: Float, y0: Float, x1: Float, y1: Float, vararg colors: Int) {
        p.shader = LinearGradient(x0, y0, x1, y1, colors, null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        p.clearShadowLayer()
    }

    private fun radial(cx: Float, cy: Float, radius: Float, vararg colors: Int) {
        p.shader = RadialGradient(cx, cy, radius, colors, null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        p.clearShadowLayer()
    }

    private fun rounded(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float) {
        rect.set(l, t, r, b)
        c.drawRoundRect(rect, radius, radius, p)
    }

    /** Extruded solid: dark offset sidewall, shaded front face, and a fine rim highlight. */
    private fun extruded(c: Canvas, shape: Path, dx: Float, dy: Float, side: Int, top: IntArray) {
        c.save()
        c.translate(dx, dy)
        solid(side)
        c.drawPath(shape, p)
        c.restore()
        linear(12f, 8f, 54f, 58f, *top)
        p.setShadowLayer(2.2f, 0.7f, 2.2f, 0x99000000.toInt())
        c.drawPath(shape, p)
        p.clearShadowLayer()
        solid(0x66FFFFFF, Paint.Style.STROKE, 0.9f)
        c.drawPath(shape, p)
    }

    private fun tube(c: Canvas, shape: Path, width: Float, dark: Int, colors: IntArray) {
        solid(dark, Paint.Style.STROKE, width + 3.2f)
        c.drawPath(shape, p)
        linear(10f, 10f, 52f, 52f, *colors)
        p.style = Paint.Style.STROKE
        p.strokeWidth = width
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.setShadowLayer(2f, 0.5f, 1.5f, 0x99000000.toInt())
        c.drawPath(shape, p)
        p.clearShadowLayer()
        solid(0x99FFFFFF, Paint.Style.STROKE, maxOf(0.8f, width * 0.13f))
        c.drawPath(shape, p)
    }

    private fun drawBattery(c: Canvas) {
        // Metallic terminal and deep casing.
        linear(44f, 21f, 53f, 42f, 0xFFE8F5FA.toInt(), 0xFF557080.toInt(), 0xFF1D3546.toInt())
        rounded(c, 44f, 23f, 55f, 41f, 4f)
        path.reset()
        path.moveTo(9f, 19f); path.lineTo(43f, 19f); path.quadTo(49f, 19f, 49f, 25f)
        path.lineTo(49f, 39f); path.quadTo(49f, 45f, 43f, 45f); path.lineTo(9f, 45f)
        path.quadTo(4f, 45f, 4f, 39f); path.lineTo(4f, 25f); path.quadTo(4f, 19f, 9f, 19f); path.close()
        extruded(c, path, 0f, 4f, 0xFF102C39.toInt(), intArrayOf(0xFFF4FFFF.toInt(), 0xFF66E7D2.toInt(), 0xFF159C91.toInt()))
        // Recessed glass window and luminous charge core.
        linear(8f, 22f, 43f, 42f, 0xFF132D3B.toInt(), 0xFF071A28.toInt())
        rounded(c, 9f, 24f, 42f, 40f, 3f)
        linear(10f, 24f, 36f, 39f, 0xFFB9FFF0.toInt(), 0xFF37D6B4.toInt(), 0xFF078D83.toInt())
        rounded(c, 11f, 26f, 35f, 38f, 2f)
        linear(12f, 26f, 28f, 32f, 0x99FFFFFF.toInt(), 0x00FFFFFF)
        rounded(c, 12f, 26f, 27f, 29f, 1.5f)
        solid(0x66FFFFFF, Paint.Style.STROKE, 1f)
        rounded(c, 7f, 21f, 46f, 43f, 5f)
    }

    private fun drawNetwork(c: Canvas) {
        // Three raised signal bands with dark sidewalls and bright enamel faces.
        val arcs = listOf(
            RectF(7f, 8f, 57f, 58f) to 225f,
            RectF(16f, 18f, 48f, 50f) to 225f,
            RectF(25f, 28f, 39f, 42f) to 225f
        )
        for ((bounds, start) in arcs) {
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = if (bounds.width() > 40f) 7f else if (bounds.width() > 20f) 6f else 5f
            p.color = 0xFF123A63.toInt()
            p.shader = null
            rect.set(bounds); c.drawArc(rect, start, 90f, false, p)
            linear(10f, 10f, 50f, 50f, 0xFFFFFFFF.toInt(), 0xFF8BD4FF.toInt(), 0xFF2389F4.toInt())
            p.style = Paint.Style.STROKE
            p.strokeWidth -= 1.5f
            p.strokeCap = Paint.Cap.ROUND
            p.setShadowLayer(2f, 0f, 2f, 0xAA061A3A.toInt())
            c.drawArc(bounds, start, 90f, false, p)
            p.clearShadowLayer()
        }
        radial(32f, 48f, 11f, 0xFFFFFFFF.toInt(), 0xFF79D8FF.toInt(), 0xFF1675DB.toInt())
        c.drawCircle(32f, 48f, 6.2f, p)
        solid(0x88FFFFFF, Paint.Style.STROKE, 0.9f)
        c.drawCircle(30f, 46f, 4.8f, p)
    }

    private fun drawPhone(c: Canvas) {
        // Tilted handset body with a visible metallic bevel.
        c.save()
        c.rotate(-8f, 32f, 32f)
        rect.set(14f, 4f, 51f, 61f)
        linear(12f, 6f, 51f, 60f, 0xFFE9F7FF.toInt(), 0xFF7899B3.toInt(), 0xFF263D58.toInt())
        p.setShadowLayer(4f, 2f, 4f, 0xCC000000.toInt())
        c.drawRoundRect(rect, 8f, 8f, p)
        p.clearShadowLayer()
        rect.set(16f, 5f, 49f, 58f)
        linear(14f, 6f, 48f, 58f, 0xFFB9D9EE.toInt(), 0xFF42617F.toInt(), 0xFF152A43.toInt())
        c.drawRoundRect(rect, 7f, 7f, p)
        rect.set(18f, 8f, 47f, 55f)
        linear(18f, 8f, 46f, 55f, 0xFF294C70.toInt(), 0xFF10243E.toInt(), 0xFF071526.toInt())
        c.drawRoundRect(rect, 5f, 5f, p)
        // Glossy screen reflection.
        path.reset()
        path.moveTo(20f, 10f); path.lineTo(43f, 10f); path.lineTo(27f, 39f); path.lineTo(20f, 39f); path.close()
        linear(20f, 10f, 43f, 39f, 0x66FFFFFF, 0x00FFFFFF)
        c.drawPath(path, p)
        radial(32f, 43f, 20f, 0xFF64DDF2.toInt(), 0xFF277FC4.toInt(), 0xFF132E56.toInt())
        c.drawCircle(32f, 42f, 8f, p)
        solid(0xFFB9F7FF.toInt())
        c.drawCircle(32f, 42f, 3f, p)
        linear(26f, 7f, 38f, 9f, 0xFFD8F1FF.toInt(), 0xFF526E83.toInt())
        rounded(c, 27f, 7f, 36f, 8.5f, 1f)
        solid(0x99FFFFFF, Paint.Style.STROKE, 0.8f)
        rect.set(16f, 5f, 49f, 58f); c.drawRoundRect(rect, 7f, 7f, p)
        c.restore()
    }

    private fun drawSecurity(c: Canvas) {
        path.reset()
        path.moveTo(32f, 5f); path.cubicTo(39f, 9f, 47f, 11f, 55f, 13f)
        path.lineTo(53f, 35f); path.cubicTo(52f, 47f, 43f, 55f, 32f, 61f)
        path.cubicTo(21f, 55f, 12f, 47f, 11f, 35f); path.lineTo(9f, 13f); path.close()
        extruded(c, path, 1.5f, 4f, 0xFF075B43.toInt(), intArrayOf(0xFFE8FFF5.toInt(), 0xFF5BE6B0.toInt(), 0xFF07865F.toInt()))
        // Raised inner inset.
        path.reset()
        path.moveTo(32f, 12f); path.cubicTo(39f, 15f, 44f, 17f, 48f, 18f)
        path.lineTo(46f, 35f); path.cubicTo(45f, 44f, 39f, 50f, 32f, 55f)
        path.cubicTo(25f, 50f, 19f, 44f, 18f, 35f); path.lineTo(16f, 18f); path.close()
        linear(16f, 14f, 46f, 52f, 0xFFBFFFF0.toInt(), 0xFF16B985.toInt(), 0xFF056044.toInt())
        c.drawPath(path, p)
        // Sculpted checkmark, dark extrusion then polished face.
        path.reset()
        path.moveTo(21f, 32f); path.lineTo(28f, 39f); path.lineTo(43f, 23f)
        tube(c, path, 5.5f, 0xFF06452F.toInt(), intArrayOf(0xFFFFFFFF.toInt(), 0xFFE5FFF5.toInt(), 0xFF83F5C5.toInt()))
    }

    private fun drawSpiTech(c: Canvas) {
        // Distinctive cloud/server mark: a cloud crown over three solid server bays.
        path.reset()
        path.moveTo(13f, 35f); path.cubicTo(5f, 35f, 3f, 28f, 7f, 22f)
        path.cubicTo(9f, 17f, 14f, 15f, 19f, 16f)
        path.cubicTo(23f, 6f, 38f, 5f, 44f, 15f)
        path.cubicTo(55f, 15f, 61f, 23f, 58f, 31f)
        path.cubicTo(57f, 35f, 53f, 37f, 48f, 37f)
        path.close()
        extruded(c, path, 0f, 4f, 0xFF73370F.toInt(), intArrayOf(0xFFFFF1D9.toInt(), 0xFFFFB86B.toInt(), 0xFFDB7028.toInt()))
        // Three chunky, perspective server modules.
        for (i in 0..2) {
            val x = 10f + i * 15f
            path.reset()
            path.moveTo(x, 34f); path.lineTo(x + 12f, 34f); path.lineTo(x + 15f, 38f)
            path.lineTo(x + 15f, 51f); path.lineTo(x + 3f, 51f); path.lineTo(x, 47f); path.close()
            extruded(c, path, 0f, 2f, 0xFF572B14.toInt(), intArrayOf(0xFFFFE6C5.toInt(), 0xFFFFA64F.toInt(), 0xFFB94D1D.toInt()))
            radial(x + 6f, 41f, 5f, 0xFFFFFFFF.toInt(), 0xFFFFE5B5.toInt(), 0xFFFF8A36.toInt())
            c.drawCircle(x + 6f, 41f, 2.2f, p)
            solid(0xFF713714.toInt(), Paint.Style.STROKE, 1f)
            c.drawLine(x + 4f, 47f, x + 11f, 47f, p)
        }
        // Cloud's bright glass highlight.
        path.reset()
        path.moveTo(13f, 27f); path.cubicTo(16f, 19f, 23f, 19f, 28f, 22f)
        path.cubicTo(34f, 12f, 44f, 15f, 47f, 22f)
        solid(0x99FFFFFF, Paint.Style.STROKE, 1.5f)
        c.drawPath(path, p)
    }

    private fun drawActivity(c: Canvas) {
        // A stepped luminous waveform with deep extruded columns beneath it.
        val bars = listOf(12f to 26f, 22f to 17f, 32f to 43f, 42f to 23f, 52f to 29f)
        for ((x, top) in bars) {
            linear(x, top, x + 7f, 51f, 0xFFFFFFFF.toInt(), 0xFFBBA8FF.toInt(), 0xFF6546C9.toInt())
            rounded(c, x, top + 3f, x + 7f, 52f, 3f)
            linear(x, top, x + 7f, top + 15f, 0xFFFFFFFF.toInt(), 0xFF8C7BFF.toInt(), 0xFF4930A7.toInt())
            rounded(c, x - 1f, top, x + 6f, top + 6f, 2.5f)
        }
        path.reset()
        path.moveTo(5f, 33f); path.lineTo(17f, 33f); path.lineTo(24f, 18f)
        path.lineTo(32f, 47f); path.lineTo(40f, 27f); path.lineTo(46f, 33f); path.lineTo(59f, 33f)
        tube(c, path, 4.5f, 0xFF30206E.toInt(), intArrayOf(0xFFFFFFFF.toInt(), 0xFFE2D9FF.toInt(), 0xFF8E7BFF.toInt()))
        // Small specular bead at the waveform peak.
        radial(24f, 18f, 6f, 0xFFFFFFFF.toInt(), 0xFFB8A8FF.toInt(), 0xFF7659E8.toInt())
        c.drawCircle(24f, 18f, 3f, p)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(side / 64f, side / 64f)
        when (kind.lowercase()) {
            "battery" -> drawBattery(canvas)
            "network" -> drawNetwork(canvas)
            "phone" -> drawPhone(canvas)
            "security" -> drawSecurity(canvas)
            "spi_tech" -> drawSpiTech(canvas)
            "activity" -> drawActivity(canvas)
            else -> drawLegacy(canvas)
        }
        p.shader = null
        p.clearShadowLayer()
        canvas.restoreToCount(save)
    }

    /** Existing non-home glyphs remain available and visually unchanged in purpose. */
    private fun drawLegacy(c: Canvas) {
        val scale = 2f
        canvas.save()
        canvas.scale(scale, scale)
        val accent = 0xFFB9F7EE.toInt()
        solid(accent, Paint.Style.STROKE, 2.2f)
        when (kind.lowercase()) {
            "home" -> {
                path.reset(); path.moveTo(4f, 15f); path.lineTo(16f, 5f); path.lineTo(28f, 15f)
                path.lineTo(25f, 15f); path.lineTo(25f, 27f); path.lineTo(18f, 27f); path.lineTo(18f, 19f)
                path.lineTo(14f, 19f); path.lineTo(14f, 27f); path.lineTo(7f, 27f); path.lineTo(7f, 15f); path.close()
                canvas.drawPath(path, p)
            }
            "voice" -> { rect.set(10f, 5f, 22f, 20f); canvas.drawRoundRect(rect, 6f, 6f, p); rect.set(6f, 9f, 26f, 27f); canvas.drawArc(rect, 0f, 180f, false, p); canvas.drawLine(16f, 27f, 16f, 30f, p); canvas.drawLine(11f, 30f, 21f, 30f, p) }
            "dashboard" -> { rect.set(4f, 4f, 28f, 28f); canvas.drawRoundRect(rect, 3f, 3f, p); canvas.drawLine(16f, 5f, 16f, 27f, p); canvas.drawLine(5f, 16f, 27f, 16f, p); canvas.drawCircle(16f, 16f, 4f, p) }
            "apps", "more" -> for (y in 0..2) for (x in 0..2) { rect.set(x * 9f + 4f, y * 9f + 4f, x * 9f + 9f, y * 9f + 9f); canvas.drawRoundRect(rect, 1.5f, 1.5f, p) }
            "data" -> { canvas.drawLine(6f, 25f, 6f, 18f, p); canvas.drawLine(13f, 25f, 13f, 11f, p); canvas.drawLine(20f, 25f, 20f, 15f, p); canvas.drawLine(27f, 25f, 27f, 6f, p); canvas.drawLine(4f, 27f, 29f, 27f, p) }
            "abbie" -> { canvas.drawCircle(16f, 16f, 11f, p); canvas.drawCircle(16f, 16f, 6f, p); canvas.drawCircle(16f, 16f, 1.8f, p) }
            "settings" -> { canvas.drawCircle(16f, 16f, 5f, p); for (a in 0..7) { val angle = Math.toRadians(a * 45.0); canvas.drawLine(16f + kotlin.math.cos(angle).toFloat() * 8f, 16f + kotlin.math.sin(angle).toFloat() * 8f, 16f + kotlin.math.cos(angle).toFloat() * 12f, 16f + kotlin.math.sin(angle).toFloat() * 12f, p) } }
            "files" -> { path.reset(); path.moveTo(3f, 9f); path.lineTo(13f, 9f); path.lineTo(16f, 12f); path.lineTo(29f, 12f); path.lineTo(27f, 26f); path.lineTo(5f, 26f); path.close(); canvas.drawPath(path, p) }
            else -> { canvas.drawCircle(16f, 16f, 10f, p); canvas.drawCircle(16f, 16f, 3f, p) }
        }
        canvas.restore()
    }
}
