package haze.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import haze.app.LocalApp
import haze.model.formatDuration
import haze.player.Repeat
import haze.settings.PlayerLook
import haze.settings.ProgressStyle
import haze.ui.components.HText
import haze.ui.components.IconBtn
import haze.ui.components.pressable
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.shapes.TAU
import haze.ui.shapes.playButtonShape
import haze.ui.theme.Haze
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Where the song is, redrawn each frame while it plays; also the time labels (once a second). */
@Composable
fun rememberPosition(playing: Boolean): Long {
    val app = LocalApp.current
    var pos by remember { mutableLongStateOf(app.player.position()) }
    LaunchedEffect(playing) {
        pos = app.player.position()
        while (playing) {
            kotlinx.coroutines.delay(250)
            pos = app.player.position()
        }
    }
    return pos
}

/**
 * A counter that ticks while [running]: every frame, or every [everyMs] for things that move
 * slowly (the mini player's progress line). Read it in a draw block so only that block redraws.
 */
@Composable
fun rememberTicker(running: Boolean, everyMs: Long = 0L): () -> Long {
    val tick = remember { mutableLongStateOf(0L) }
    LaunchedEffect(running, everyMs) {
        if (everyMs <= 0L) {
            while (running) withFrameMillis { tick.longValue = it }
        } else {
            while (running) {
                tick.longValue++
                kotlinx.coroutines.delay(everyMs)
            }
        }
    }
    return { tick.longValue }
}

/**
 * The seek bar: a wave that ripples while music plays (and lies flat when paused), a thin line,
 * a thick bar or dots. Drag or tap to seek.
 */
@Composable
fun SeekBar(
    style: ProgressStyle,
    durationMs: Long,
    playing: Boolean,
    modifier: Modifier = Modifier,
    played: Color = Haze.colors.accent,
    rest: Color = Haze.colors.text.copy(alpha = 0.2f),
    showTimes: Boolean = true,
    tick: () -> Long,
) {
    val app = LocalApp.current
    var preview by remember { mutableStateOf<Float?>(null) }
    val amp by animateFloatAsState(if (playing) 3.2f else 0.6f, tween(600), label = "amp")
    val thumbGrow by animateFloatAsState(if (preview != null) 1.4f else 1f, spring(), label = "thumb")
    val duration = max(durationMs, 1L)
    val position = rememberPosition(playing)
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .pointerInput(duration) {
                    detectTapGestures(onTap = { app.player.seek((it.x / size.width * duration).toLong()) })
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { preview = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            preview?.let { p -> app.player.seek((p * duration).toLong()) }
                            preview = null
                        },
                        onDragCancel = { preview = null },
                    ) { change, _ -> preview = (change.position.x / size.width).coerceIn(0f, 1f) }
                }
                .drawBehind {
                    tick()
                    val w = size.width
                    val mid = size.height / 2f
                    val share = preview ?: (app.player.position().toFloat() / duration).coerceIn(0f, 1f)
                    val end = share * w
                    fun line(from: Float, to: Float, width: Float, color: Color) {
                        if (to > from) drawLine(color, Offset(from, mid), Offset(to, mid), width, StrokeCap.Round)
                    }
                    fun thumb(x: Float, color: Color) {
                        val half = min(size.height * 0.38f, 8.dp.toPx()) * thumbGrow
                        drawLine(color, Offset(x, mid - half), Offset(x, mid + half), 4.dp.toPx(), StrokeCap.Round)
                    }
                    when (style) {
                        ProgressStyle.Wave -> {
                            val a = amp.dp.toPx()
                            val wavelength = 20.dp.toPx()
                            val phase = app.player.position() / 1000f * TAU * 0.6f
                            val path = Path()
                            path.moveTo(0f, mid + a * sin(-phase))
                            var x = 0f
                            val stop = end - 4.dp.toPx()
                            while (x < stop) {
                                x = min(x + 2f, stop)
                                path.lineTo(x, mid + a * sin(x / wavelength * TAU - phase))
                            }
                            drawPath(path, played, style = Stroke(3.5f.dp.toPx(), cap = StrokeCap.Round))
                            line(end + 6.dp.toPx(), w, 3.dp.toPx(), rest)
                            thumb(end, played)
                        }
                        ProgressStyle.Line -> {
                            line(0f, end, 3.dp.toPx(), played)
                            line(end, w, 3.dp.toPx(), rest)
                            drawCircle(played, 6.dp.toPx() * thumbGrow, Offset(end, mid))
                        }
                        ProgressStyle.Thick -> {
                            val bar = min(size.height * 0.45f, 10.dp.toPx())
                            line(bar / 2, w - bar / 2, bar, rest)
                            line(bar / 2, max(end, bar / 2), bar, played)
                        }
                        ProgressStyle.Dots -> {
                            val step = 9.dp.toPx()
                            val count = (w / step).toInt()
                            for (i in 0..count) {
                                val dx = i * step + 2.dp.toPx()
                                val on = dx <= end
                                drawCircle(if (on) played else rest, (if (on) 2.4f else 1.6f).dp.toPx(), Offset(min(dx, w - 2.dp.toPx()), mid))
                            }
                        }
                        ProgressStyle.Ring, ProgressStyle.Hidden -> {}
                    }
                },
        )
        if (showTimes) {
            val shown = preview?.let { (it * duration).toLong() } ?: position
            Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                HText(formatDuration(shown), Haze.type.caption, color = Haze.colors.muted)
                Spacer(Modifier.weight(1f))
                HText("-" + formatDuration(max(duration - shown, 0)), Haze.type.caption, color = Haze.colors.muted)
            }
        }
    }
}

/** The big play button: a filled cookie (or whichever shape) that slowly turns while music plays. */
@Composable
fun PlayButton(
    playing: Boolean,
    buffering: Boolean,
    look: PlayerLook,
    size: Dp,
    color: Color,
    iconColor: Color,
    onClick: () -> Unit,
    frame: PlayerFrame? = null,
) {
    val shape = remember(look.playShape, look.waveCount, look.waveDepth) { playButtonShape(look.playShape, look.waveCount, look.waveDepth) }
    val spinner = rememberInfiniteTransition(label = "buffering")
    val sweep by spinner.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    Box(Modifier.size(size).pressable(scale = 0.9f, onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            frame?.frame
            rotate(Math.toDegrees((frame?.playTurn ?: 0f).toDouble()).toFloat()) {
                drawPath(shape.path(this.size), color)
            }
            if (buffering) {
                drawArc(iconColor.copy(alpha = 0.35f), sweep, 70f, false, topLeft = Offset(this.size.width * 0.16f, this.size.height * 0.16f),
                    size = androidx.compose.ui.geometry.Size(this.size.width * 0.68f, this.size.height * 0.68f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        AnimatedContent(
            playing,
            transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn(tween(160))) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut(tween(120))) },
            label = "playIcon",
        ) { on ->
            HazeIcon(if (on) Solid.Pause else Solid.Play, size = size * 0.38f, tint = iconColor, contentDescription = if (on) "Pause" else "Play")
        }
    }
}

/** Shuffle, back, play, next, repeat. */
@Composable
fun TransportRow(look: PlayerLook, frame: PlayerFrame?, modifier: Modifier = Modifier, accent: Color = Haze.colors.accent, onAccent: Color = Haze.colors.onAccent) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        if (look.showShuffleRepeat) {
            ToggleIcon(Lucide.Shuffle, state.shuffle, accent) { app.player.toggleShuffle() }
        }
        IconBtn(Solid.Previous, { app.player.previous() }, size = 30.dp, box = 56.dp, description = "Previous")
        PlayButton(state.playing, state.buffering && state.playing, look, look.playSize.dp, accent, onAccent, { app.player.toggle() }, frame)
        IconBtn(Solid.Next, { app.player.next() }, size = 30.dp, box = 56.dp, description = "Next")
        if (look.showShuffleRepeat) {
            ToggleIcon(if (state.repeat == Repeat.One) Lucide.Repeat1 else Lucide.Repeat, state.repeat != Repeat.Off, accent) { app.player.cycleRepeat() }
        }
    }
}

/** An icon that lights up in the accent colour, with a dot under it, while on. */
@Composable
fun ToggleIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, accent: Color = Haze.colors.accent, onClick: () -> Unit) {
    val dot by animateFloatAsState(if (on) 1f else 0f, spring(), label = "dot")
    Box(Modifier.size(48.dp).pressable(scale = 0.86f, onClick = onClick), contentAlignment = Alignment.Center) {
        HazeIcon(icon, size = 22.dp, tint = if (on) accent else Haze.colors.text.copy(alpha = 0.75f))
        Canvas(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(4.dp)) {
            drawCircle(accent.copy(alpha = dot), this.size.minDimension / 2 * dot)
        }
    }
}
