package haze.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.LocalApp
import haze.dj.DjLine
import haze.dj.DjState
import haze.model.Source
import haze.settings.PlayerLook
import haze.settings.Visualizer
import haze.ui.Route
import haze.ui.SettingsSection
import haze.ui.TrackMenu
import haze.ui.UiState
import haze.ui.LocalPlatform
import haze.ui.components.ButtonKind
import haze.ui.components.Chip
import haze.ui.components.Cover
import haze.ui.components.HText
import haze.ui.components.IconBtn
import haze.ui.components.LocalBottomSpace
import haze.ui.components.LocalInsets
import haze.ui.components.PageGlow
import haze.ui.components.PillButton
import haze.ui.components.SectionHeader
import haze.ui.components.TopBar
import haze.ui.components.TrackRow
import haze.ui.components.glass
import haze.ui.components.pressable
import haze.ui.components.softGlow
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.shapes.TAU
import haze.ui.player.rememberPlayerFrame
import haze.ui.player.rememberTicker
import haze.ui.theme.Haze
import haze.ui.theme.hsl
import haze.ui.theme.toHsl
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Quick requests under the box where you type your own. */
private class Mood(val label: String, val icon: ImageVector, val ask: String)

private val moods = listOf(
    Mood("Surprise me", Lucide.Dices, ""),
    Mood("Upbeat", Lucide.Zap, "Upbeat, high-energy songs"),
    Mood("Chill", Lucide.Coffee, "Chill, laid-back songs"),
    Mood("Throwbacks", Lucide.RotateCcwClock, "Throwbacks I used to love"),
    Mood("Discover", Lucide.Compass, "Songs I probably haven't heard yet"),
    Mood("Focus", Lucide.Brain, "Calm music to focus to, few vocals"),
    Mood("Rainy day", Lucide.CloudRain, "Rainy day songs"),
    Mood("Workout", Lucide.Dumbbell, "Workout songs with a strong beat"),
)

/** The frequency bands the orb's ring listens to. */
private val OrbLook = PlayerLook(visualizer = Visualizer.Ring, visualizerBars = 64, visualizerMirror = true, visualizerSmoothing = 72f)

@Composable
fun DjScreen(ui: UiState) {
    val app = LocalApp.current
    val platform = LocalPlatform.current
    val c = Haze.colors
    val insets = LocalInsets.current
    val settings by app.settings.collectAsState()
    val dj by app.dj.state.collectAsState()
    val player by app.player.state.collectAsState()
    val config = settings.dj
    val ready = app.djReady
    val onAir = dj.on && player.source is Source.Dj
    val djSource = Source.Dj(config.name)
    var request by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    list.followScrollToTop(ui)

    fun ask(text: String) {
        if (!ready) {
            ui.open(Route.SettingsPage(SettingsSection.Dj))
            return
        }
        if (onAir) app.dj.steer(text.trim()) else app.dj.start(text.trim())
        request = ""
    }

    Box(Modifier.fillMaxSize()) {
        PageGlow(c.accent, Modifier.graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) -list.firstVisibleItemScrollOffset.toFloat() else -3000f }, height = 560.dp, strength = 0.26f)
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = LocalBottomSpace.current + 28.dp)) {
            item(key = "stage") {
                Column(Modifier.fillMaxWidth().padding(top = insets.top), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        HText(
                            "YOUR AI DJ", Haze.type.label.copy(fontSize = 12.sp, letterSpacing = 1.6.sp),
                            Modifier.padding(start = 12.dp).weight(1f), color = c.accent, maxLines = 1,
                        )
                        IconBtn(Lucide.SlidersHorizontal, { ui.open(Route.SettingsPage(SettingsSection.Dj)) }, size = 22.dp, description = "DJ settings")
                    }
                    DjOrb(dj, playing = player.playing && onAir, running = !ui.playerOpen, modifier = Modifier.fillMaxWidth().height(290.dp))
                    HText(config.name, Haze.type.display, Modifier.padding(horizontal = 24.dp), maxLines = 1, align = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    StatusPill(dj, onAir, ready, player.track?.name)
                    Spacer(Modifier.height(18.dp))
                }
            }
            item(key = "line") {
                AnimatedContent(
                    targetState = dj.line,
                    transitionSpec = { (fadeIn(tween(400)) + scaleIn(tween(400), initialScale = 0.96f)) togetherWith fadeOut(tween(250)) },
                    contentKey = { it?.at },
                    label = "djLine",
                ) { line ->
                    if (line != null) LineCard(line, Modifier.padding(horizontal = 16.dp).padding(bottom = 18.dp))
                    else Spacer(Modifier.height(0.dp))
                }
            }
            if (!ready) item(key = "setup") {
                SetupCard(
                    onKey = { platform.openUrl("https://console.groq.com/keys") },
                    onSettings = { ui.open(Route.SettingsPage(SettingsSection.Dj)) },
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 18.dp),
                )
            }
            item(key = "start") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        dj.thinking && !onAir -> PillButton("Picking songs…", {}, Modifier.weight(1f), icon = Lucide.Sparkles, enabled = false, height = 54.dp)
                        dj.on -> {
                            PillButton("New set", { app.dj.start(dj.request) }, Modifier.weight(1f), icon = Lucide.RefreshCw, kind = ButtonKind.Tonal, height = 54.dp, enabled = !dj.thinking)
                            PillButton("Stop", { app.dj.stop() }, Modifier.weight(1f), icon = Lucide.Square, kind = ButtonKind.Tonal, height = 54.dp)
                        }
                        else -> PillButton(
                            if (ready) "Start the DJ" else "Set up the DJ",
                            { if (ready) app.dj.start(request.trim()) else ui.open(Route.SettingsPage(SettingsSection.Dj)) },
                            Modifier.weight(1f), icon = if (ready) Solid.Play else Lucide.KeyRound, height = 54.dp,
                        )
                    }
                }
            }
            item(key = "ask") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    SearchField(
                        request, { request = it },
                        if (onAir) "Steer the set: more upbeat, 90s only…" else "Ask for anything: rainy day indie…",
                        Modifier.weight(1f), icon = Lucide.WandSparkles, action = ImeAction.Send,
                        onSubmit = { if (request.isNotBlank()) ask(request) },
                    )
                    Spacer(Modifier.width(10.dp))
                    val canSend = request.isNotBlank()
                    IconBtn(
                        Lucide.SendHorizontal, { ask(request) }, size = 21.dp, box = 50.dp, enabled = canSend,
                        tint = if (canSend) c.onAccent else c.muted, background = if (canSend) c.accent else c.raised,
                        description = "Ask the DJ",
                    )
                }
            }
            item(key = "moods") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(moods, key = { it.label }) { m ->
                        Chip(m.label, selected = dj.on && dj.request == m.ask && m.ask.isNotEmpty(), onClick = { ask(m.ask) }, icon = m.icon)
                    }
                }
            }
            dj.error?.let { error ->
                item(key = "error") {
                    ErrorCard(
                        error,
                        onRetry = { app.dj.clearError(); app.dj.start(dj.request) },
                        onSettings = { ui.open(Route.SettingsPage(SettingsSection.Dj)) },
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp),
                    )
                }
            }
            if (dj.picks.isNotEmpty()) {
                item(key = "picksHeader") { SectionHeader("Picked for you", Modifier.padding(top = 0.dp)) }
                itemsIndexed(dj.picks, key = { i, t -> "pick$i:${t.id}" }) { i, t ->
                    TrackRow(
                        t, { app.player.playList(dj.picks, i, djSource, shuffle = false) },
                        current = player.track?.id == t.id, playing = player.playing,
                        onMore = { ui.menu = TrackMenu(t, djSource) },
                    )
                }
            }
            val said = dj.lines.asReversed().take(6)
            if (said.isNotEmpty()) {
                item(key = "saidHeader") { SectionHeader("On air") }
                items(said, key = { "said${it.at}" }) { line -> SaidRow(line) }
            }
            item(key = "brain") {
                BrainCard(
                    title = if (app.demo) "Demo DJ" else "Thinking with ${config.provider.label.substringBefore(" (")}",
                    detail = if (app.demo) "Made-up picks, no AI service needed" else "${config.modelOrDefault()} · ${config.mode.label}",
                    onChange = { ui.open(Route.SettingsPage(SettingsSection.Dj)) },
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 26.dp),
                )
            }
        }
        TopBar(config.name, list.scrolledPast(420))
    }
}

/** A line under the name: what the DJ is doing right now. */
@Composable
private fun StatusPill(dj: DjState, onAir: Boolean, ready: Boolean, track: String?) {
    val c = Haze.colors
    val live = onAir || dj.thinking || dj.speaking
    val text = when {
        dj.thinking -> "Picking songs…"
        dj.speaking -> "Talking"
        onAir && track != null -> "On air · $track"
        onAir -> "On air"
        ready -> "Ready when you are"
        else -> "Needs an AI key to start"
    }
    val clock = rememberTicker(live, everyMs = 50L)
    Row(
        Modifier.clip(CircleShape).background(if (live) c.accent.copy(alpha = 0.16f) else c.raised).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(8.dp)) {
            val pulse = if (live) 0.55f + 0.45f * abs(sin(clock() * 0.11f)) else 1f
            drawCircle((if (live) c.accent else c.muted).copy(alpha = pulse))
        }
        Spacer(Modifier.width(8.dp))
        HText(text, Haze.type.label, Modifier.padding(end = 2.dp), color = if (live) c.text else c.muted, maxLines = 1)
    }
}

/**
 * The DJ's face: a glowing, slowly turning blob that swells with the bass, ripples while it
 * talks and swirls while it thinks, inside a ring of bars that dance to the music.
 */
@Composable
internal fun DjOrb(dj: DjState, playing: Boolean, running: Boolean, modifier: Modifier = Modifier) {
    val c = Haze.colors
    val frame = rememberPlayerFrame(OrbLook, playing && running)
    val clock = rememberTicker(running)
    val thinking by animateFloatAsState(if (dj.thinking) 1f else 0f, tween(700), label = "thinking")
    val speaking by animateFloatAsState(if (dj.speaking) 1f else 0f, tween(400), label = "speaking")
    val (h, s, _) = c.accent.toHsl()
    val sat = max(s, 0.55f)
    val warm = hsl(h - 38, sat, 0.56f)
    val cool = hsl(h + 48, sat, 0.62f)
    val soft = hsl(h + 12, sat * 0.85f, 0.74f)
    Canvas(modifier) {
        val t = clock() / 1000f
        val beat = frame.beat()
        val talk = speaking * (0.3f + 0.3f * abs(sin(t * 8.5f)) * abs(sin(t * 3.1f + 1f)))
        val energy = (beat * 1.25f + talk).coerceIn(0f, 1f)
        val base = min(size.width, size.height) * 0.3f
        val r = base * (1f + 0.08f * energy + 0.018f * sin(t * 1.4f))
        val mid = center

        // The glow it sits in.
        drawCircle(softGlow(c.accent, 0.4f + 0.3f * energy, mid, r * 1.75f), r * 1.75f, mid)
        val side = mid + Offset(r * 0.5f, -r * 0.35f)
        drawCircle(softGlow(cool, 0.16f + 0.14f * energy, side, r * 1.2f), r * 1.2f, side)

        // The ring of bars.
        val bars = 64
        val inner = r * 1.17f
        val stroke = 3.dp.toPx()
        for (i in 0 until bars) {
            val a = i * TAU / bars - TAU / 4 + t * 0.12f
            val level = frame.level(i, bars, true)
            val len = r * (0.025f + 0.3f * level)
            val dir = Offset(cos(a), sin(a))
            val tint = lerp(warm, cool, (sin(a * 2f + t * 0.6f) + 1f) / 2f)
            drawLine(tint.copy(alpha = 0.3f + 0.6f * level), mid + dir * inner, mid + dir * (inner + len), stroke, StrokeCap.Round)
        }

        // The blob: a few slow waves around a circle, deeper when the music hits.
        val wobble = 0.03f + 0.055f * energy + 0.05f * thinking
        val turn = t * (0.3f + 1.5f * thinking)
        val path = Path()
        val points = 160
        for (k in 0..points) {
            val a = k * TAU / points
            val bump = 0.55f * sin(3 * a + turn * 1.7f) + 0.3f * sin(5 * a - turn * 1.1f + 1.3f) + 0.15f * sin(2 * a + turn * 0.6f)
            val rr = r * (1f + wobble * bump)
            val x = mid.x + cos(a) * rr
            val y = mid.y + sin(a) * rr
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        clipPath(path) {
            drawRect(Brush.linearGradient(listOf(warm, c.accent, cool), mid + Offset(-r, -r), mid + Offset(r, r)))
            // Colours drifting inside, like a lava lamp.
            val blobs = listOf(cool to 0f, warm to 2.1f, soft to 4.2f)
            for ((col, phase) in blobs) {
                val a = t * 0.5f + phase + turn * 0.35f
                val at = mid + Offset(cos(a) * r * 0.48f, sin(a * 1.3f) * r * 0.42f)
                drawCircle(softGlow(col, 0.9f, at, r * 0.95f), r * 0.95f, at)
            }
            val light = mid + Offset(-r * 0.36f, -r * 0.42f)
            drawCircle(softGlow(Color.White, 0.42f, light, r * 0.78f), r * 0.78f, light)
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0f), Color.Black.copy(alpha = 0.3f)), startY = mid.y, endY = mid.y + r * 1.1f))
        }
        drawPath(path, Color.White.copy(alpha = 0.24f), style = Stroke(1.2.dp.toPx()))

        // Thinking: a bright arc running round.
        if (thinking > 0.01f) {
            val ring = r * 1.08f
            drawArc(
                Brush.sweepGradient(listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0f)), mid),
                startAngle = (t * 260f) % 360f, sweepAngle = 120f, useCenter = false,
                topLeft = mid - Offset(ring, ring), size = Size(ring * 2, ring * 2),
                style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round), alpha = thinking,
            )
        }
    }
}

/** What the DJ just said, in a speech bubble of frosted glass. */
@Composable
private fun LineCard(line: DjLine, modifier: Modifier = Modifier) {
    val c = Haze.colors
    val shape = RoundedCornerShape(Haze.shapes.large)
    Column(modifier.fillMaxWidth().clip(shape).glass(shape, tint = c.surface, strength = 0.7f).padding(18.dp)) {
        HazeIcon(Lucide.Quote, size = 22.dp, tint = c.accent)
        Spacer(Modifier.height(10.dp))
        HText(line.text, Haze.type.body.copy(fontSize = 17.sp, lineHeight = 25.sp))
        line.track?.let { track ->
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(track.imageUrl, Modifier.size(28.dp), RoundedCornerShape(6.dp), hint = 28.dp)
                Spacer(Modifier.width(10.dp))
                HText("Introducing ${track.name}", Haze.type.bodySmall, color = c.muted, maxLines = 1)
            }
        }
    }
}

/** Shown until the DJ has an AI service to think with. */
@Composable
private fun SetupCard(onKey: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    val c = Haze.colors
    val shape = RoundedCornerShape(Haze.shapes.large)
    Column(
        modifier.fillMaxWidth().clip(shape).background(c.surface)
            .background(Brush.linearGradient(listOf(c.accent.copy(alpha = 0.2f), c.accent.copy(alpha = 0.02f))))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                HazeIcon(Lucide.Brain, size = 19.dp, tint = c.accent)
            }
            Spacer(Modifier.width(12.dp))
            HText("Give your DJ a brain", Haze.type.title)
        }
        Spacer(Modifier.height(10.dp))
        HText(
            "The DJ uses an AI model to pick songs and write what it says. Groq is free and works best; Ollama runs on your own computer.",
            Haze.type.body, color = c.muted,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Free Groq key", onKey, icon = Lucide.ExternalLink, height = 44.dp)
            PillButton("Add a key", onSettings, kind = ButtonKind.Tonal, icon = Lucide.KeyRound, height = 44.dp)
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    val c = Haze.colors
    val shape = RoundedCornerShape(Haze.shapes.large)
    Column(modifier.fillMaxWidth().clip(shape).background(c.danger.copy(alpha = 0.12f)).padding(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            HazeIcon(Lucide.TriangleAlert, size = 20.dp, tint = c.danger)
            Spacer(Modifier.width(12.dp))
            HText(message, Haze.type.body, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(start = 32.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Try again", onRetry, icon = Lucide.RotateCcw, kind = ButtonKind.Tonal, height = 40.dp)
            PillButton("Settings", onSettings, kind = ButtonKind.Ghost, height = 40.dp)
        }
    }
}

/** One thing the DJ said earlier. */
@Composable
private fun SaidRow(line: DjLine) {
    val c = Haze.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            HazeIcon(Solid.Sparkle, size = 15.dp, tint = c.accent)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            HText(line.text, Haze.type.body)
            Spacer(Modifier.height(3.dp))
            HText(line.track?.let { "Before ${it.name}" } ?: "Opening the set", Haze.type.caption, color = c.muted, maxLines = 1)
        }
    }
}

/** Which AI service the DJ uses, with a way to change it. */
@Composable
private fun BrainCard(title: String, detail: String, onChange: () -> Unit, modifier: Modifier = Modifier) {
    val c = Haze.colors
    val shape = RoundedCornerShape(Haze.shapes.large)
    Row(
        modifier.fillMaxWidth().clip(shape).background(c.surface).pressable(scale = 0.98f, onClick = onChange).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(c.raised), contentAlignment = Alignment.Center) {
            HazeIcon(Lucide.Bot, size = 20.dp, tint = c.text)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            HText(title, Haze.type.subtitle, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            HText(detail, Haze.type.bodySmall, color = c.muted, maxLines = 1)
        }
        HText("Change", Haze.type.label, color = c.accent)
    }
}
