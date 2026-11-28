package haze.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.painter.Painter
import haze.ui.theme.parseHex
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * Cover art drawn from a seed ("demo:anything"), for the demo library the previews and the
 * emulator screenshots use. Each seed always gets the same picture.
 */
object DemoArt {
    private val palettes = listOf(
        listOf("#1b1038", "#ff4d8d", "#ffb347", "#6c3bff"),
        listOf("#06263a", "#1fb5c9", "#7ff0d9", "#f2f7f5"),
        listOf("#2b1b12", "#ff7a1a", "#ffd23f", "#ff3d5a"),
        listOf("#0f2a1d", "#3e8e5a", "#c8e6a0", "#f4d35e"),
        listOf("#2d1b4e", "#b48cff", "#ffd1f0", "#7a5cff"),
        listOf("#140b0b", "#e63946", "#f1faee", "#a8dadc"),
        listOf("#2e1a47", "#ff6f61", "#ffb88c", "#fde2a0"),
        listOf("#050a30", "#00e5ff", "#7b2ff7", "#f107a3"),
        listOf("#3b2f2f", "#f2a65a", "#e9d8c4", "#c17c54"),
        listOf("#0b1e2d", "#5eead4", "#a78bfa", "#f0abfc"),
        listOf("#1a1410", "#e0b04b", "#f6e7c1", "#8c5e2a"),
        listOf("#2c0e37", "#ff8fb1", "#ffe3ec", "#7a3cff"),
    ).map { p -> p.map { parseHex(it)!! } }

    private fun hash(seed: String): Int {
        var h = 0x811c9dc5.toInt()
        for (ch in seed) {
            h = h xor ch.code
            h *= 0x01000193
        }
        return h and 0x7fffffff
    }

    private fun pick(seed: String): Pair<List<Color>, Int> {
        val h = hash(seed)
        return palettes[h % palettes.size] to (h / palettes.size) % 8
    }

    /** The cover's most vivid colour, as accentOf would find it in a real picture. */
    fun accent(seed: String): Color = pick(seed).first[1]

    fun painter(seed: String): Painter = ArtPainter(seed)

    private class ArtPainter(seed: String) : Painter() {
        private val colors: List<Color>
        private val style: Int
        private val variation: Float

        init {
            val (c, s) = pick(seed)
            colors = c
            style = s
            variation = (hash(seed + "v") % 1000) / 1000f
        }

        override val intrinsicSize: Size get() = Size.Unspecified

        override fun DrawScope.onDraw() {
            val (bg, a, b, c) = colors
            val w = size.width
            val h = size.height
            val m = min(w, h)
            clipRect {
                when (style) {
                    0 -> { // a retro sun over stripes
                        drawRect(Brush.verticalGradient(listOf(bg, lerpColor(bg, c, 0.6f))))
                        val center = Offset(w * 0.5f, h * (0.52f + variation * 0.08f))
                        val r = m * 0.3f
                        drawCircle(Brush.verticalGradient(listOf(b, a), startY = center.y - r, endY = center.y + r), r, center)
                        for (i in 0 until 5) {
                            val y = center.y + r * (0.1f + i * 0.2f)
                            drawRect(lerpColor(bg, c, 0.6f), Offset(0f, y), Size(w, r * (0.03f + i * 0.025f)))
                        }
                        drawRect(lerpColor(bg, a, 0.25f), Offset(0f, h * 0.82f), Size(w, h * 0.18f))
                    }
                    1 -> { // soft mesh gradient
                        drawRect(bg)
                        drawCircle(Brush.radialGradient(listOf(a, a.copy(alpha = 0f)), Offset(w * 0.2f, h * 0.25f), m * 0.75f), m * 0.75f, Offset(w * 0.2f, h * 0.25f))
                        drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), Offset(w * 0.85f, h * 0.4f), m * 0.7f), m * 0.7f, Offset(w * 0.85f, h * 0.4f))
                        drawCircle(Brush.radialGradient(listOf(b, b.copy(alpha = 0f)), Offset(w * (0.3f + variation * 0.4f), h * 0.95f), m * 0.6f), m * 0.6f, Offset(w * (0.3f + variation * 0.4f), h * 0.95f))
                    }
                    2 -> { // rings
                        drawRect(bg)
                        val center = Offset(w * (0.25f + variation * 0.5f), h * 0.7f)
                        for (i in 12 downTo 1) {
                            val col = if (i % 2 == 0) a else b
                            drawCircle(col.copy(alpha = 0.25f + 0.06f * i), m * 0.1f * i, center, style = Stroke(m * 0.035f))
                        }
                        drawCircle(c, m * 0.07f, center)
                    }
                    3 -> { // hills under a sky
                        drawRect(Brush.verticalGradient(listOf(c, b)))
                        drawCircle(Color.White.copy(alpha = 0.85f), m * 0.08f, Offset(w * (0.65f + variation * 0.15f), h * 0.28f))
                        hill(a.copy(alpha = 0.75f), 0.55f, 0.07f, 1.4f, variation)
                        hill(lerpColor(a, bg, 0.45f), 0.67f, 0.06f, 2.1f, variation + 0.3f)
                        hill(bg, 0.8f, 0.05f, 2.9f, variation + 0.6f)
                    }
                    4 -> { // diagonal stripes with a cut-out circle
                        drawRect(bg)
                        rotate(-30f) {
                            val band = m * 0.16f
                            var x = -w
                            var i = 0
                            while (x < w * 2) {
                                drawRect(listOf(a, b, c)[i % 3], Offset(x, -h), Size(band * 0.6f, h * 3))
                                x += band
                                i++
                            }
                        }
                        drawCircle(bg, m * 0.26f, Offset(w * 0.5f, h * 0.5f))
                        drawCircle(a, m * 0.12f, Offset(w * 0.5f, h * 0.5f))
                    }
                    5 -> { // a glowing orb
                        drawRect(Brush.verticalGradient(listOf(bg, lerpColor(bg, c, 0.35f))))
                        val center = Offset(w * 0.5f, h * (0.42f + variation * 0.1f))
                        drawCircle(Brush.radialGradient(listOf(b, a, a.copy(alpha = 0f)), center, m * 0.48f), m * 0.48f, center)
                        drawCircle(Color.White.copy(alpha = 0.7f), m * 0.06f, center + Offset(-m * 0.08f, -m * 0.08f))
                        for (i in 0 until 14) {
                            val t = (i * 37 % 100) / 100f
                            val u = (i * 61 % 100) / 100f
                            drawCircle(Color.White.copy(alpha = 0.25f + 0.4f * u), m * (0.004f + 0.006f * t), Offset(w * t, h * u))
                        }
                    }
                    6 -> { // halftone dots
                        drawRect(Brush.linearGradient(listOf(a, c), Offset.Zero, Offset(w, h)))
                        val cells = 9
                        val step = m / cells
                        for (ix in 0..cells) for (iy in 0..cells) {
                            val d = (ix + iy) / (2f * cells)
                            drawCircle(bg.copy(alpha = 0.85f), step * 0.45f * abs(sin((d + variation) * PI.toFloat())), Offset(ix * step, iy * step))
                        }
                    }
                    else -> { // bauhaus blocks
                        drawRect(c)
                        val half = Size(w / 2, h / 2)
                        drawRect(bg, Offset(w / 2, 0f), half)
                        drawCircle(a, w / 2, Offset(0f, h / 2))
                        drawArc(b, 180f, 90f, true, Offset(w / 2, h / 2), Size(w, h))
                        drawCircle(b, m * 0.12f, Offset(w * 0.75f, h * 0.25f))
                        drawRect(bg, Offset(0f, h * 0.5f), Size(w * 0.5f, h * 0.06f))
                    }
                }
            }
        }

        private fun DrawScope.hill(color: Color, base: Float, amp: Float, freq: Float, phase: Float) {
            val w = size.width
            val h = size.height
            val path = Path()
            path.moveTo(0f, h)
            val steps = 48
            for (i in 0..steps) {
                val x = w * i / steps
                val y = h * (base + amp * sin((i / steps.toFloat() * freq + phase) * 2 * PI.toFloat()))
                path.lineTo(x, y)
            }
            path.lineTo(w, h)
            path.close()
            drawPath(path, color)
        }
    }
}

internal fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)
