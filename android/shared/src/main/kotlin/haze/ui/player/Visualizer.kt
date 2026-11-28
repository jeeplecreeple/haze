package haze.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import haze.app.LocalApp
import haze.settings.PlayerLook
import haze.settings.Visualizer
import haze.settings.VisualizerColor
import haze.ui.shapes.PolarShape
import haze.ui.shapes.TAU
import haze.ui.theme.Palette
import haze.ui.theme.hsl
import haze.ui.theme.parseHex
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** How much bigger the cover gets on the hardest beat at full pulse (as on the desktop). */
const val PULSE = 0.09f

/** Wider, fainter copies drawn under the bars so they glow softly: (width ×, strength). */
private val GLOW = listOf(4.2f to 0.035f, 3f to 0.05f, 2f to 0.08f, 1f to 1f)

/**
 * What the Now Playing page redraws every frame: the visualizer's levels, the turning cover and
 * play button, and the beat. Reading [frame] in a draw block redraws that block each frame
 * without recomposing anything.
 */
@Stable
class PlayerFrame(val bands: Int) {
    val levels = FloatArray(bands)
    var frame by mutableLongStateOf(0L)
        internal set

    /** The cover's turn and the play button's turn, in radians. */
    var spin = 0f
        internal set
    var playTurn = 0f
        internal set

    /** How hard the bass hits right now, 0-1. */
    fun beat(): Float {
        val lows = max(min(bands / 8, bands), min(2, bands))
        if (lows == 0) return 0f
        var sum = 0f
        for (i in 0 until lows) sum += levels[i]
        return sum / lows
    }

    /** Bar [i] of [bars]: lows at the bottom, highs at the top, mirrored left and right when [mirror]. */
    fun level(i: Int, bars: Int, mirror: Boolean): Float {
        val n = max(bands, 1)
        val band = if (mirror) {
            val half = bars / 2
            val j = if (i <= half) i else bars - i
            j * (n - 1) / max(half, 1)
        } else i * n / bars
        return levels[min(band, n - 1)]
    }
}

/** A made-up but natural-looking level for band [i] of [n]: strong lows, uneven highs. */
fun restingLevel(i: Int, n: Int): Float {
    val wobble = sin(i * 1.9f)
    return 0.16f + 0.6f * (1f - i.toFloat() / n).pow(1.3f) * (0.5f + 0.5f * wobble * wobble)
}

/** How many frequency bands to ask for: a mirrored ring shows each one twice. */
fun bandsFor(look: PlayerLook): Int {
    val bars = look.visualizerBars.coerceIn(8, 256)
    return if (look.visualizerMirror && look.visualizer.isRing) bars / 2 + 1 else bars
}

/**
 * Runs the frame loop while the page is showing. Levels rise fast and fall with the smoothing
 * setting, exactly like the desktop's visualizer; when the music stops they sink to nothing and
 * the loop rests.
 */
@Composable
fun rememberPlayerFrame(look: PlayerLook, playing: Boolean, still: Boolean = false): PlayerFrame {
    val app = LocalApp.current
    val bands = bandsFor(look)
    val frame = remember(bands) { PlayerFrame(bands) }
    val lookNow by rememberUpdatedState(look)
    LaunchedEffect(frame, playing, still) {
        val raw = FloatArray(bands)
        var last = 0L
        if (still) {
            app.player.spectrum(raw)
            // Silence draws nothing, so a resting shape stands in for it in the previews.
            val quiet = raw.all { it < 0.01f }
            for (i in 0 until bands) {
                val v = if (quiet) restingLevel(i, bands) else raw[i] * lookNow.visualizerSensitivity / 100f
                frame.levels[i] = v.coerceIn(0f, 1f)
            }
            frame.spin = if (lookNow.spin) 0.35f else 0f
            frame.playTurn = if (lookNow.playSpin) 0.2f else 0f
            frame.frame = 1
            return@LaunchedEffect
        }
        while (true) {
            var resting = false
            withFrameMillis { now ->
                val dt = if (last == 0L) 1 / 60f else ((now - last) / 1000f).coerceIn(0.001f, 0.1f)
                last = now
                val p = lookNow
                if (playing) {
                    app.player.spectrum(raw)
                    if (p.spin) frame.spin = (frame.spin + dt * p.spinSpeed / 60f * TAU) % TAU
                    if (p.playSpin) frame.playTurn = (frame.playTurn + dt * 0.35f) % TAU
                } else raw.fill(0f)
                val keep = (p.visualizerSmoothing / 100f).coerceIn(0f, 0.95f).pow(dt * 30f)
                var top = 0f
                for (i in 0 until bands) {
                    val t = (raw[i] * p.visualizerSensitivity / 100f).coerceIn(0f, 1f)
                    val level = frame.levels[i]
                    val next = if (t > level) t * 0.7f + level * 0.3f else level * keep + t * (1 - keep)
                    frame.levels[i] = next
                    top = max(top, next)
                }
                frame.frame = now
                resting = !playing && top < 0.002f
            }
            if (resting) break
        }
    }
    return frame
}

/** The visualizer's colours, one per bar. */
fun barColors(look: PlayerLook, palette: Palette, coverAccent: Color?, count: Int): List<Color> {
    val cover = coverAccent ?: palette.accent
    val one = when (look.visualizerColor) {
        VisualizerColor.Accent -> palette.accent
        VisualizerColor.Cover -> cover
        VisualizerColor.Text -> palette.text
        VisualizerColor.Custom -> parseHex(look.visualizerCustom) ?: palette.accent
        VisualizerColor.Rainbow -> return List(count) { i -> hsl(i.toFloat() / count * 360f, 0.85f, 0.65f) }
        VisualizerColor.Gradient -> {
            val from = parseHex(look.visualizerCustom) ?: palette.accent
            val to = parseHex(look.visualizerCustomEnd) ?: cover
            val mirrored = look.visualizerMirror && look.visualizer.isRing
            val half = max(count / 2, 1)
            return List(count) { i ->
                val t = if (mirrored) min(i, count - i).toFloat() / half else i.toFloat() / max(count - 1, 1)
                androidx.compose.ui.graphics.lerp(from, to, t.coerceIn(0f, 1f))
            }
        }
    }
    return List(count) { one }
}

/** The cover's edge and seek ring colour: the visualizer's, where it has a single one. */
fun edgeColor(look: PlayerLook, palette: Palette, coverAccent: Color?): Color = when (look.visualizerColor) {
    VisualizerColor.Rainbow -> palette.accent
    VisualizerColor.Gradient -> barColors(look, palette, coverAccent, 2)[0]
    else -> barColors(look, palette, coverAccent, 1)[0]
}

/**
 * The ring visualizer hugging the cover's outline: bars, a wave, dots or spikes.
 * [cover] is the cover's size in pixels, [reach] how far a full bar goes, [gap] the space between them.
 */
fun DrawScope.drawHalo(
    frame: PlayerFrame,
    look: PlayerLook,
    colors: List<Color>,
    outline: PolarShape,
    cover: Float,
    reach: Float,
    gap: Float,
    width: Float,
) {
    val c = center
    val bars = look.visualizerBars.coerceIn(8, 256)
    val mirror = look.visualizerMirror
    fun edge(a: Float) = outline.radius(a - frame.spin) * cover / 2f + gap
    fun at(a: Float, r: Float) = Offset(c.x + cos(a) * r, c.y + sin(a) * r)
    fun angle(i: Int) = (Math.PI / 2).toFloat() + i.toFloat() / bars * TAU
    val two = 2f * density
    when (look.visualizer) {
        Visualizer.Dots -> for (i in 0 until bars) {
            val a = angle(i)
            val level = frame.level(i, bars, mirror)
            val color = colors[i % colors.size]
            val r0 = edge(a) + width * 0.5f
            drawCircle(color.copy(alpha = 0.35f), width * 0.32f, at(a, r0))
            val tip = at(a, r0 + two + level * reach)
            val size = width * (0.45f + 0.4f * level)
            if (look.visualizerGlow) drawCircle(color.copy(alpha = 0.08f + 0.1f * level), size * 2.2f, tip)
            drawCircle(color.copy(alpha = 0.55f + 0.45f * level), size, tip)
        }
        Visualizer.Spikes -> {
            val halfStep = TAU / bars * 0.42f
            val path = Path()
            for (i in 0 until bars) {
                val a = angle(i)
                val level = frame.level(i, bars, mirror)
                val color = colors[i % colors.size]
                fun spike(r: Float) {
                    path.reset()
                    path.moveTo(at(a - halfStep, edge(a - halfStep)).x, at(a - halfStep, edge(a - halfStep)).y)
                    val tip = at(a, edge(a) + 3f * density + level * r)
                    path.lineTo(tip.x, tip.y)
                    val end = at(a + halfStep, edge(a + halfStep))
                    path.lineTo(end.x, end.y)
                    path.close()
                }
                if (look.visualizerGlow) {
                    spike(reach * 1.25f + width)
                    drawPath(path, color.copy(alpha = 0.1f + 0.08f * level))
                }
                spike(reach)
                drawPath(path, color.copy(alpha = 0.5f + 0.5f * level))
            }
        }
        Visualizer.RingWave -> {
            val points = List(bars) { i ->
                val a = angle(i)
                at(a, edge(a) + two + frame.level(i, bars, mirror) * reach)
            }
            val path = smoothClosed(points)
            val color = colors[0]
            drawPath(path, color.copy(alpha = 0.22f))
            if (look.visualizerGlow) drawPath(path, color.copy(alpha = 0.12f), style = Stroke(width * 3f))
            drawPath(path, color.copy(alpha = 0.9f), style = Stroke(two))
        }
        else -> {
            val passes = if (look.visualizerGlow) GLOW else listOf(1f to 1f)
            for ((wide, strength) in passes) {
                for (i in 0 until bars) {
                    val a = angle(i)
                    val level = frame.level(i, bars, mirror)
                    val r0 = edge(a)
                    val alpha = (0.45f + 0.55f * level) * strength
                    drawLine(colors[i % colors.size].copy(alpha = alpha), at(a, r0), at(a, r0 + two + level * reach), width * wide, StrokeCap.Round)
                }
            }
        }
    }
}

/** Bars or a wave in a strip under the cover, mirrored around the middle (lows in the middle). */
fun DrawScope.drawUnder(frame: PlayerFrame, look: PlayerLook, colors: List<Color>, width: Float) {
    val n = colors.size
    val w = size.width
    val h = size.height
    val mid = h / 2f
    fun level(i: Int): Float {
        val k = max(frame.bands, 1)
        val pos = if (look.visualizerMirror) kotlin.math.abs(2f * i / max(n - 1, 1) - 1f) else i.toFloat() / n
        return frame.levels[min((pos * (k - 1)).toInt(), k - 1)]
    }
    fun x(i: Int) = (i + 0.5f) * w / n
    if (look.visualizer == Visualizer.Wave) {
        val path = Path()
        path.moveTo(0f, mid)
        for (i in 0 until n) path.lineTo(x(i), mid - level(i) * (mid - 2f) - 1f)
        path.lineTo(w, mid)
        for (i in n - 1 downTo 0) path.lineTo(x(i), mid + level(i) * (mid - 2f) + 1f)
        path.close()
        drawPath(path, colors[0].copy(alpha = 0.7f))
        return
    }
    val passes = if (look.visualizerGlow) GLOW else listOf(1f to 1f)
    val slot = w / n * 0.8f
    for ((wide, strength) in passes) {
        for (i in 0 until n) {
            val half = 1f + level(i) * (mid - width)
            drawLine(
                colors[i].copy(alpha = (0.5f + 0.5f * level(i)) * strength),
                Offset(x(i), mid - half), Offset(x(i), mid + half),
                min(width * wide, slot * wide), StrokeCap.Round,
            )
        }
    }
}

/** A smooth closed curve through [points], each point a control between the midpoints. */
fun smoothClosed(points: List<Offset>): Path {
    val path = Path()
    val n = points.size
    if (n < 3) return path
    fun mid(a: Offset, b: Offset) = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
    val start = mid(points[n - 1], points[0])
    path.moveTo(start.x, start.y)
    for (i in 0 until n) {
        val m = mid(points[i], points[(i + 1) % n])
        path.quadraticTo(points[i].x, points[i].y, m.x, m.y)
    }
    path.close()
    return path
}
