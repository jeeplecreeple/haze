package haze.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import haze.app.LocalApp
import haze.model.Track
import haze.settings.PlayerLook
import haze.settings.ProgressStyle
import haze.ui.components.Cover
import haze.ui.components.softGlow
import haze.ui.shapes.TAU
import haze.ui.shapes.coverShape
import haze.ui.theme.Haze
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The seek ring's distance from the cover's edge, and its thickness (dp). */
private const val ORBIT_GAP = 5f
private const val ORBIT_WIDTH = 4f

/** Room outside the cover for its edge and the seek ring, in dp. */
fun orbitWidth(look: PlayerLook): Float {
    val border = max(look.coverBorder, 0f)
    val ring = if (look.progress == ProgressStyle.Ring) ORBIT_GAP + ORBIT_WIDTH + 4f else 0f
    return if (border + ring > 0f) border + ring + 2f else 0f
}

/** How big the cover can be inside a [side]-wide box, with room for the ring, pulse and seek ring. */
fun coverFor(look: PlayerLook, side: Dp, screenWidth: Dp): Dp {
    val ring = look.visualizer.isRing
    val grow = PULSE * look.pulse.coerceIn(0f, 100f) / 100f
    val reach = if (ring) look.visualizerHeight / 100f else 0f
    val fixed = orbitWidth(look) + if (ring) look.barWidth * 2f + 10f else 0f
    val fits = (side.value - 2 * fixed) / (1f + grow + 2 * reach)
    val wanted = screenWidth.value * look.coverSize.coerceIn(40f, 95f) / 100f
    return min(fits, wanted).coerceAtLeast(96f).dp
}

/** The box the cover and everything around it needs. */
fun stageFor(look: PlayerLook, cover: Dp): Dp {
    val ring = look.visualizer.isRing
    val grow = PULSE * look.pulse.coerceIn(0f, 100f) / 100f
    val reach = if (ring) cover.value * look.visualizerHeight / 100f else 0f
    val pad = orbitWidth(look) + if (ring) reach + look.barWidth * 2f + 10f else 0f
    return (cover.value * (1 + grow) + pad * 2).dp
}

/**
 * The Now Playing centrepiece: the cover cut to its shape (turning like a record if you like),
 * swelling on the beat, with the ring visualizer around it, a soft glow behind, and the seek ring.
 * Swipe it sideways for the next or previous song.
 */
@Composable
fun CoverStage(
    track: Track?,
    look: PlayerLook,
    frame: PlayerFrame,
    cover: Dp,
    colors: List<Color>,
    edge: Color,
    glowColor: Color,
    durationMs: Long,
    tick: () -> Long,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
) {
    val app = LocalApp.current
    val side = stageFor(look, cover)
    val shape = remember(look.coverShape, look.waveCount, look.waveDepth) { coverShape(look.coverShape, look.waveCount, look.waveDepth) }
    val grow = PULSE * look.pulse.coerceIn(0f, 100f) / 100f
    val ring = look.visualizer.isRing
    val orbit = orbitWidth(look)
    val swipe = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var seeking by remember { mutableStateOf<Float?>(null) }
    val rest = Haze.colors.text.copy(alpha = 0.18f)

    Box(modifier.size(side), contentAlignment = Alignment.Center) {
        // The glow and the ring visualizer, behind the cover.
        Canvas(Modifier.fillMaxSize()) {
            frame.frame
            val coverPx = cover.toPx() * (1 + grow * frame.beat())
            val beat = frame.beat()
            drawCircle(softGlow(glowColor, 0.5f + 0.25f * beat, center, coverPx * 0.86f), coverPx * 0.86f, center)
            if (ring) {
                drawHalo(
                    frame, look, colors, shape, coverPx,
                    reach = cover.toPx() * look.visualizerHeight / 100f,
                    gap = (6f + orbit).dp.toPx(),
                    width = look.barWidth.dp.toPx(),
                )
            }
        }
        // The cover's edge and the seek ring. Drawn under the cover (both sit just outside it), so the
        // cover's own swipe still gets touches on the cover and the ring only gets touches on the ring.
        if (orbit > 0f) {
            val duration = max(durationMs, 1L)
            Canvas(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (interactive && look.progress == ProgressStyle.Ring) Modifier.pointerInput(duration) {
                            fun share(p: Offset): Float {
                                val c = Offset(size.width / 2f, size.height / 2f)
                                val a = atan2(p.y - c.y, p.x - c.x)
                                return (((a + PI / 2) % (2 * PI) + 2 * PI) % (2 * PI)).toFloat() / TAU
                            }
                            fun onRing(p: Offset): Boolean {
                                val c = Offset(size.width / 2f, size.height / 2f)
                                val r = hypot(p.x - c.x, p.y - c.y)
                                val coverPx = cover.toPx()
                                return abs(r - (coverPx / 2f + max(look.coverBorder, 0f).dp.toPx() + (ORBIT_GAP + ORBIT_WIDTH / 2).dp.toPx())) < 22.dp.toPx()
                            }
                            // Only touches that start on the ring seek; everything else (swipes, closing the player) passes through.
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (!onRing(down.position)) return@awaitEachGesture
                                down.consume()
                                seeking = share(down.position)
                                drag(down.id) { change ->
                                    change.consume()
                                    seeking = share(change.position)
                                }
                                seeking?.let { s -> app.player.seek((s * duration).toLong()) }
                                seeking = null
                            }
                        } else Modifier,
                    ),
            ) {
                frame.frame
                tick()
                val coverPx = cover.toPx() * (1 + grow * frame.beat())
                val border = max(look.coverBorder, 0f).dp.toPx()
                if (border > 0f) {
                    val outline = shape.copy(rotation = frame.spin).path(
                        androidx.compose.ui.geometry.Size(coverPx + border, coverPx + border),
                        center = center,
                    )
                    drawPath(outline, edge, style = Stroke(border))
                }
                if (look.progress == ProgressStyle.Ring) {
                    val share = (seeking ?: (app.player.position().toFloat() / duration)).coerceIn(0f, 1f)
                    val hot = seeking != null
                    val width = (if (hot) ORBIT_WIDTH + 2f else ORBIT_WIDTH).dp.toPx()
                    fun ringR(a: Float) = shape.radius(a - frame.spin) * coverPx / 2f + border + (ORBIT_GAP + ORBIT_WIDTH / 2).dp.toPx()
                    fun arc(to: Float): Path {
                        val steps = max((240 * to).toInt(), 2)
                        val path = Path()
                        for (i in 0..steps) {
                            val a = -(PI / 2).toFloat() + to * TAU * i / steps
                            val r = ringR(a)
                            val x = center.x + cos(a) * r
                            val y = center.y + sin(a) * r
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        return path
                    }
                    drawPath(arc(1f), rest, style = Stroke(width, cap = StrokeCap.Round))
                    if (share > 0f) drawPath(arc(share), edge, style = Stroke(width, cap = StrokeCap.Round))
                    val a = -(PI / 2).toFloat() + share * TAU
                    val r = ringR(a)
                    drawCircle(edge, width * if (hot) 1.3f else 1f, Offset(center.x + cos(a) * r, center.y + sin(a) * r))
                }
            }
        }
        // The cover itself.
        Box(
            Modifier
                .size(cover)
                .graphicsLayer {
                    frame.frame
                    val s = 1f + grow * frame.beat()
                    scaleX = s
                    scaleY = s
                    rotationZ = Math.toDegrees(frame.spin.toDouble()).toFloat()
                    translationX = swipe.value
                    alpha = 1f - min(abs(swipe.value) / (size.width * 1.2f), 0.6f)
                }
                .clip(shape)
                .then(if (!interactive) Modifier else Modifier.pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val threshold = 72.dp.toPx()
                            val dx = swipe.value
                            scope.launch {
                                when {
                                    dx < -threshold -> app.player.next()
                                    dx > threshold -> app.player.previous()
                                }
                                swipe.animateTo(0f, spring(dampingRatio = 0.7f))
                            }
                        },
                        onDragCancel = { scope.launch { swipe.animateTo(0f) } },
                    ) { change, dx ->
                        change.consume()
                        scope.launch { swipe.snapTo(swipe.value + dx * 0.6f) }
                    }
                }),
        ) {
            AnimatedContent(
                track?.imageUrl,
                transitionSpec = { (fadeIn(tween(420)) + scaleIn(tween(420), initialScale = 0.94f)) togetherWith fadeOut(tween(300)) },
                label = "art",
            ) { url ->
                Cover(url, Modifier.fillMaxSize(), RectangleShape, hint = cover)
            }
        }
    }
}
