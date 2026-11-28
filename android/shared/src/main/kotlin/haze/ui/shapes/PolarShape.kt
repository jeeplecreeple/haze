package haze.ui.shapes

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import haze.settings.CoverShape
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

const val TAU = (2 * PI).toFloat()

/**
 * How far from the middle [shape]'s edge is at [angle] (radians), where 1 touches the sides of the
 * box it's drawn in. The same formulas as the desktop app, so covers look alike on both.
 * [depth] is 0-1 (the "wave depth" setting) and [waves] the number of bumps.
 */
fun shapeRadius(shape: CoverShape, angle: Float, waves: Int, depth: Float): Float {
    val n = max(waves, 3)
    val c = abs(cos(angle))
    val s = abs(sin(angle))
    fun superellipse(p: Float) = 1f / (c.pow(p) + s.pow(p)).pow(1f / p)
    return when (shape) {
        CoverShape.Circle -> 1f
        CoverShape.Cookie -> 1f - depth * 0.18f * (0.5f - 0.5f * cos(n * angle))
        CoverShape.Flower -> 1f - depth * 0.4f * (1f - abs(cos(n * angle / 2f))).pow(1.6f)
        CoverShape.Burst -> {
            val t = (((n * angle / TAU) % 1f) + 1f) % 1f
            1f - depth * 0.38f * abs(2f * t - 1f)
        }
        CoverShape.Hexagon -> {
            val sixth = (PI / 3).toFloat()
            val m = ((angle % sixth) + sixth) % sixth
            cos(sixth / 2f) / cos(m - sixth / 2f)
        }
        CoverShape.Squircle -> superellipse(4f)
        CoverShape.Rounded -> superellipse(9f)
        CoverShape.Square -> 1f / max(c, s)
    }
}

/** Enough points that every corner and tip lands exactly on one, and curves stay smooth. */
internal fun sampleCount(waves: Int): Int {
    val n = max(waves, 3)
    fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    val step = 2 * n / gcd(2 * n, 24) * 24
    var count = step
    while (count < 360) count += step
    return count
}

/**
 * A cover shape, optionally part-way to another one ([morph] 0 is [shape], 1 is [to]).
 * [scale] shrinks the outline inside its box, for the beat pulse and press feedback.
 */
@Immutable
data class PolarShape(
    val shape: CoverShape,
    val waves: Int = 12,
    val depth: Float = 0.45f,
    val to: CoverShape? = null,
    val morph: Float = 0f,
    val rotation: Float = 0f,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(path(size))

    fun radius(angle: Float): Float {
        val a = shapeRadius(shape, angle - rotation, waves, depth)
        if (to == null || morph <= 0f) return a
        val b = shapeRadius(to, angle - rotation, waves, depth)
        return a + (b - a) * morph.coerceIn(0f, 1f)
    }

    fun path(size: Size, inset: Float = 0f, center: Offset = Offset(size.width / 2f, size.height / 2f)): Path {
        val rx = size.width / 2f - inset
        val ry = size.height / 2f - inset
        val count = sampleCount(waves)
        val path = Path()
        for (i in 0 until count) {
            val a = i * TAU / count
            val r = radius(a)
            val x = center.x + cos(a) * r * rx
            val y = center.y + sin(a) * r * ry
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }
}

/** The play button's shape: fewer, rounder bumps than the cover, as on the desktop. */
fun playButtonShape(shape: CoverShape, waveCount: Int, waveDepth: Float, rotation: Float = 0f) =
    PolarShape(shape, waves = max(waveCount * 2 / 3, 5), depth = waveDepth / 100f, rotation = rotation)

fun coverShape(shape: CoverShape, waveCount: Int, waveDepth: Float, rotation: Float = 0f) =
    PolarShape(shape, waves = waveCount, depth = waveDepth / 100f, rotation = rotation)
