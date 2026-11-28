package haze.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import haze.app.Load
import haze.app.LocalApp
import haze.lyrics.Line
import haze.lyrics.Lyrics
import haze.model.Track
import haze.player.Repeat
import haze.settings.LyricsPrefs
import haze.settings.PlayerBackground
import haze.settings.PlayerLook
import haze.settings.ProgressStyle
import haze.settings.TextAlign
import haze.ui.PlayerPage
import haze.ui.UiState
import haze.ui.components.EmptyState
import haze.ui.components.HText
import haze.ui.components.IconBtn
import haze.ui.components.LocalInsets
import haze.ui.components.TrackRow
import haze.ui.components.pressable
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.theme.Haze
import kotlinx.coroutines.flow.filter
import kotlin.math.max

/** The lyrics, big, scrolling along with the song. Tap a line to jump to it. */
@Composable
fun LyricsPage(ui: UiState, track: Track, look: PlayerLook, glow: Color) {
    val app = LocalApp.current
    val lyricsState by app.lyrics.collectAsState()
    val settings by app.settings.collectAsState()
    val state by app.player.state.collectAsState()
    val c = Haze.colors
    val insets = LocalInsets.current
    Box(Modifier.fillMaxSize().background(c.background)) {
        PlayerBackdrop(if (look.background == PlayerBackground.Theme) look.copy(background = PlayerBackground.Glow) else look, track, c, glow)
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(insets.top + 10.dp))
            MiniHeader(track, { ui.playerPage = PlayerPage.Main })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val lyrics = (lyricsState.lyrics as? Load.Ready)?.value
                when {
                    lyricsState.lyrics is Load.Loading -> HText("Looking for lyrics…", Haze.type.title, Modifier.align(Alignment.Center), color = c.muted)
                    lyrics == null || lyrics.lines.isEmpty() -> EmptyState(
                        Lucide.MicVocal, "No lyrics for this one",
                        "Spotify and LRCLIB don't have words for this song. You can change where lyrics come from in Settings.",
                        Modifier.align(Alignment.Center),
                    )
                    else -> LyricsList(lyrics, settings.lyrics, state.playing, glow)
                }
            }
            LyricsControls(track, state.playing, look)
            Spacer(Modifier.height(insets.bottom + 8.dp))
        }
    }
}

@Composable
private fun LyricsList(lyrics: Lyrics, prefs: LyricsPrefs, playing: Boolean, glow: Color) {
    val app = LocalApp.current
    val c = Haze.colors
    val list = rememberLazyListState()
    val clock = rememberTicker(playing)
    val now = remember { mutableLongStateOf(app.player.position()) }
    // The playing position, a few times a second (the active line's words follow every frame).
    LaunchedEffect(playing) {
        while (true) {
            now.longValue = app.player.position() + prefs.offsetMs
            kotlinx.coroutines.delay(if (playing) 120 else 400)
        }
    }
    val active by remember(lyrics) { derivedStateOf { lyrics.activeLine(now.longValue) } }
    var lastTouch by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.filter { it }.collect { if (list.isScrollInProgress) lastTouch = System.currentTimeMillis() }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Where the playing line sits; words that aren't timed simply start below the top fade.
        val top = maxHeight * if (lyrics.synced) 0.28f else 0.16f
        LaunchedEffect(active) {
            if (!lyrics.synced || active < 0) return@LaunchedEffect
            if (System.currentTimeMillis() - lastTouch < 3500) return@LaunchedEffect
            // The list's top padding already puts the line at `top`.
            list.animateScrollToItem(active)
        }
        LazyColumn(
            state = list,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    // Fade the lines out at the top and bottom edges.
                    drawRect(
                        Brush.verticalGradient(0f to Color.Transparent, 0.16f to Color.Black, 0.84f to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                },
            // Room below to scroll the last line up to the playing spot.
            contentPadding = PaddingValues(top = top, bottom = maxHeight * 0.55f),
        ) {
            if (!lyrics.synced) item {
                HText("These lyrics aren't timed to the song.", Haze.type.bodySmall, Modifier.padding(horizontal = 28.dp, vertical = 8.dp), color = c.muted)
            }
            itemsIndexed(lyrics.lines, key = { i, _ -> i }) { i, line ->
                LyricLine(
                    line, i, active, lyrics.synced, prefs, glow, clock,
                    onClick = { if (lyrics.synced) app.player.seek(max(line.startMs - prefs.offsetMs, 0)) },
                )
            }
            item {
                HText("Lyrics from ${lyrics.source}", Haze.type.caption, Modifier.padding(horizontal = 28.dp, vertical = 24.dp), color = c.muted)
            }
        }
    }
}

@Composable
private fun LyricLine(line: Line, index: Int, active: Int, synced: Boolean, prefs: LyricsPrefs, glow: Color, clock: () -> Long, onClick: () -> Unit) {
    val app = LocalApp.current
    val c = Haze.colors
    val isActive = synced && index == active
    val sung = synced && index < active
    val dim = (0.3f * prefs.otherLines / 100f).coerceIn(0.08f, 0.95f)
    val target = when {
        !synced -> 0.92f
        isActive -> 1f
        sung -> (dim * 1.15f).coerceAtMost(1f)
        else -> dim
    }
    val alpha by animateFloatAsState(target, tween(380), label = "lineAlpha")
    val scale by animateFloatAsState(if (isActive || !synced) 1f else 0.955f, spring(dampingRatio = 0.8f, stiffness = 300f), label = "lineScale")
    val center = prefs.align == TextAlign.Center
    val style = Haze.type.display.copy(
        fontSize = prefs.fontSize.sp,
        lineHeight = (prefs.fontSize * 1.2f).sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.015).em,
        textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start,
    )
    Box(
        Modifier
            .fillMaxWidth()
            .pressable(scale = 0.98f, onClick = onClick)
            .padding(horizontal = 28.dp, vertical = (prefs.fontSize * 0.36f).dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = if (center) TransformOrigin.Center else TransformOrigin(0f, 0.5f)
            },
    ) {
        if (isActive && prefs.wordHighlight && line.words.isNotEmpty()) {
            clock()
            val now = app.player.position() + prefs.offsetMs
            val text = buildAnnotatedString {
                line.words.forEachIndexed { j, w ->
                    val p = ((now - w.startMs).toFloat() / max(w.endMs - w.startMs, 1L)).coerceIn(0f, 1f)
                    val wordAlpha = dim + (1f - dim) * p
                    withStyle(
                        SpanStyle(
                            color = c.text.copy(alpha = wordAlpha),
                            shadow = if (prefs.shine && p > 0f) Shadow(glow.copy(alpha = 0.75f * p), blurRadius = 26f) else null,
                        ),
                    ) { append(w.text) }
                    if (j < line.words.lastIndex) append(" ")
                }
            }
            Text(text, style = style, modifier = Modifier.fillMaxWidth())
        } else {
            val shine = isActive && prefs.shine
            Text(
                line.text.ifEmpty { "♪" },
                style = if (shine) style.copy(shadow = Shadow(glow.copy(alpha = 0.7f), blurRadius = 26f)) else style,
                color = c.text.copy(alpha = alpha),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LyricsControls(track: Track, playing: Boolean, look: PlayerLook) {
    val app = LocalApp.current
    val c = Haze.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        val tick = rememberTicker(playing, everyMs = 100)
        SeekBar(
            if (look.progress == ProgressStyle.Wave) ProgressStyle.Wave else ProgressStyle.Line, track.durationMs, playing,
            played = c.text, rest = c.text.copy(alpha = 0.2f), showTimes = true, tick = tick,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Solid.Previous, { app.player.previous() }, size = 28.dp, box = 54.dp, description = "Previous")
            IconBtn(if (playing) Solid.Pause else Solid.Play, { app.player.toggle() }, size = 34.dp, box = 64.dp, description = if (playing) "Pause" else "Play")
            IconBtn(Solid.Next, { app.player.next() }, size = 28.dp, box = 54.dp, description = "Next")
        }
    }
}

/** What plays next: your own queue first, then the rest of the list. */
@Composable
fun QueuePage(ui: UiState, glow: Color) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val c = Haze.colors
    val insets = LocalInsets.current
    val track = state.track ?: return
    Box(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .drawWithContent {
                drawRect(Brush.verticalGradient(listOf(glow.copy(alpha = 0.2f), Color.Transparent), endY = size.height * 0.45f))
                drawContent()
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(insets.top + 10.dp))
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                HText("Up next", Haze.type.headline, Modifier.weight(1f))
                ToggleIcon(Lucide.Shuffle, state.shuffle) { app.player.toggleShuffle() }
                ToggleIcon(if (state.repeat == Repeat.One) Lucide.Repeat1 else Lucide.Repeat, state.repeat != Repeat.Off) { app.player.cycleRepeat() }
                Spacer(Modifier.width(4.dp))
                IconBtn(Lucide.ChevronDown, { ui.playerPage = PlayerPage.Main }, size = 26.dp, box = 44.dp, background = c.text.copy(alpha = 0.1f), description = "Close")
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = insets.bottom + 24.dp)) {
                item { QueueHeader("Now playing") }
                item { TrackRow(track, { ui.playerPage = PlayerPage.Main }, current = true, playing = state.playing) }
                if (state.queue.isNotEmpty()) {
                    item { QueueHeader("Next in queue", "Clear") { app.player.clearQueue() } }
                    itemsIndexed(state.queue, key = { i, t -> "q$i-${t.id}" }) { i, t ->
                        TrackRow(t, { app.player.jumpToQueued(i) }, trailing = {
                            IconBtn(Lucide.X, { app.player.removeFromQueue(i) }, size = 18.dp, tint = c.muted, box = 40.dp, description = "Remove")
                        }, onMore = { ui.menu = haze.ui.TrackMenu(t, state.source, queueIndex = i) })
                    }
                }
                if (state.upcoming.isNotEmpty()) {
                    item { QueueHeader("Next from ${state.source?.title ?: "this list"}") }
                    itemsIndexed(state.upcoming, key = { i, t -> "u$i-${t.id}" }) { i, t ->
                        TrackRow(t, { app.player.jumpToUpcoming(i) }, onMore = { ui.menu = haze.ui.TrackMenu(t, state.source) })
                    }
                    if (state.upcomingCount > state.upcoming.size) item {
                        HText("and ${state.upcomingCount - state.upcoming.size} more", Haze.type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = c.muted)
                    }
                } else if (state.queue.isEmpty()) {
                    item {
                        EmptyState(Lucide.ListMusic, "Nothing up next", "Long-press any song and pick Add to queue, or start the DJ to keep the music going.", Modifier.padding(top = 40.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HText(title, Haze.type.subtitle, Modifier.weight(1f), maxLines = 1)
        if (action != null && onAction != null) {
            HText(action, Haze.type.label, Modifier.pressable(onClick = onAction).padding(8.dp), color = Haze.colors.accent)
        }
    }
}
