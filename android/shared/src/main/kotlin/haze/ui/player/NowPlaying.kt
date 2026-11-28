package haze.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import haze.app.Load
import haze.app.LocalApp
import haze.model.Source
import haze.model.Track
import haze.settings.DjMode
import haze.settings.PlayerBackground
import haze.settings.PlayerLook
import haze.settings.ProgressStyle
import haze.settings.TextAlign
import haze.ui.LocalPlatform
import haze.ui.PlayerPage
import haze.ui.Tab
import haze.ui.TrackMenu
import haze.ui.UiState
import haze.ui.components.Cover
import haze.ui.components.HText
import haze.ui.components.IconBtn
import haze.ui.components.LocalInsets
import haze.ui.components.TrackRow
import haze.ui.components.softGlow
import haze.ui.components.pressable
import haze.ui.icons.HazeIcon
import haze.ui.icons.Lucide
import haze.ui.icons.Solid
import haze.ui.screens.openSource
import haze.ui.theme.Haze
import haze.ui.theme.LocalPalette
import haze.ui.theme.Palette
import kotlin.math.max
import kotlin.math.min

/** Now Playing slides up over everything; drag it down (from anywhere while it's scrolled to the top) to close it. */
@Composable
fun NowPlayingSheet(ui: UiState) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val progress = remember { Animatable(if (ui.playerOpen) 1f else 0f) }
    val drag = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(ui.playerOpen) {
        if (ui.playerOpen) drag.floatValue = 0f
        progress.animateTo(if (ui.playerOpen) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 340f))
    }
    LaunchedEffect(state.track == null) { if (state.track == null) ui.playerOpen = false }
    val track = state.track ?: return
    if (!ui.playerOpen && progress.value <= 0.001f) return

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        val connection = remember(height) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0f && drag.floatValue > 0f) {
                        val used = max(available.y, -drag.floatValue)
                        drag.floatValue += used
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y > 0f && source == NestedScrollSource.UserInput) {
                        drag.floatValue += available.y
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    val d = drag.floatValue
                    if (d <= 0f) return Velocity.Zero
                    if (d > height * 0.2f || available.y > 1800f) {
                        progress.snapTo(1f - d / height)
                        drag.floatValue = 0f
                        ui.playerOpen = false
                    } else {
                        animate(d, 0f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f)) { v, _ -> drag.floatValue = v }
                    }
                    return available
                }
            }
        }
        // Dim what's behind as the sheet comes up.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = progress.value * (1f - drag.floatValue / height) }.background(Color.Black.copy(alpha = 0.55f)))
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = (1f - progress.value) * height + drag.floatValue
                    val pulled = (drag.floatValue / height).coerceIn(0f, 1f)
                    shape = RoundedCornerShape((28 * min(pulled * 6f + (1f - progress.value) * 4f, 1f)).dp)
                    clip = true
                },
        ) {
            NowPlaying(ui, track, connection)
        }
    }
}

/** The page's colours: the theme's, but always light on dark over a blurred cover. */
@Composable
internal fun playerPalette(look: PlayerLook): Palette {
    val c = Haze.colors
    if (look.background != PlayerBackground.Blur || c.dark) return c
    return c.copy(
        background = Color(0xFF111116),
        surface = Color(0xFF1C1C24),
        text = Color.White,
        muted = Color.White.copy(alpha = 0.64f),
    )
}

@Composable
private fun NowPlaying(ui: UiState, track: Track, connection: NestedScrollConnection) {
    val app = LocalApp.current
    val settings by app.settings.collectAsState()
    val state by app.player.state.collectAsState()
    val coverAccent by app.coverAccent.collectAsState()
    val look = settings.player
    val palette = playerPalette(look)
    val insets = LocalInsets.current
    CompositionLocalProvider(LocalPalette provides palette) {
        val c = Haze.colors
        val frame = rememberPlayerFrame(look, state.playing)
        val edge = edgeColor(look, c, coverAccent)
        val glow = coverAccent ?: c.accent
        Box(Modifier.fillMaxSize().background(c.background)) {
            PlayerBackdrop(look, track, c, glow)
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val page = maxHeight
                val screenWidth = maxWidth
                val scroll = rememberScrollState()
                Column(Modifier.fillMaxSize().nestedScroll(connection).verticalScroll(scroll)) {
                    Column(Modifier.fillMaxWidth().height(page)) {
                        Spacer(Modifier.height(insets.top))
                        PlayerTopBar(ui, state.source, track)
                        // The cover takes whatever room the controls leave.
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val side = min(maxWidth.value - 24f, maxHeight.value - 8f).dp
                            val cover = coverFor(look, side, screenWidth)
                            CoverStage(
                                track, look, frame, cover,
                                colors = barColors(look, c, coverAccent, look.visualizerBars.coerceIn(8, 256)),
                                edge = edge, glowColor = glow, durationMs = track.durationMs, tick = { frame.frame },
                            )
                        }
                        if (look.visualizer.isUnder) {
                            val count = (look.visualizerBars / 2).coerceIn(16, 64)
                            val colors = barColors(look, c, coverAccent, count)
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = 28.dp).height(54.dp).drawBehind {
                                    frame.frame
                                    drawUnder(frame, look, colors, look.barWidth.dp.toPx())
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        TitleBlock(track, look, ui)
                        Spacer(Modifier.height(16.dp))
                        if (look.progress != ProgressStyle.Ring && look.progress != ProgressStyle.Hidden) {
                            SeekBar(
                                look.progress, track.durationMs, state.playing, Modifier.padding(horizontal = 26.dp),
                                played = edge, rest = c.text.copy(alpha = 0.2f), showTimes = look.showTimes, tick = { frame.frame },
                            )
                        } else if (look.showTimes) {
                            TimesOnly(track.durationMs, state.playing, Modifier.padding(horizontal = 28.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                        TransportRow(look, frame, Modifier.padding(horizontal = 10.dp), accent = c.accent, onAccent = c.onAccent)
                        Spacer(Modifier.height(14.dp))
                        ExtrasRow(ui, track, look)
                        Spacer(Modifier.height(insets.bottom + 18.dp))
                    }
                    // Scroll down for more.
                    if (look.lyricsCard) LyricsCard(ui, Modifier.padding(horizontal = 18.dp))
                    UpNextCard(ui, Modifier.padding(horizontal = 18.dp, vertical = 16.dp))
                    Spacer(Modifier.height(insets.bottom + 24.dp))
                }
                DjBubble(Modifier.align(Alignment.TopCenter).padding(top = insets.top + 62.dp, start = 18.dp, end = 18.dp))
            }
            AnimatedVisibility(
                ui.playerPage == PlayerPage.Lyrics,
                enter = fadeIn(tween(260)) + slideInVertically(tween(320)) { it / 12 },
                exit = fadeOut(tween(200)) + slideOutVertically(tween(260)) { it / 12 },
            ) { LyricsPage(ui, track, look, glow) }
            AnimatedVisibility(
                ui.playerPage == PlayerPage.Queue,
                enter = fadeIn(tween(220)) + slideInVertically(spring(dampingRatio = 0.86f, stiffness = 420f)) { it / 3 },
                exit = fadeOut(tween(200)) + slideOutVertically(tween(240)) { it / 3 },
            ) { QueuePage(ui, glow) }
        }
    }
}

/** Behind everything: the blurred cover, a glow of its colour, a gradient, or just the theme. */
@Composable
fun PlayerBackdrop(look: PlayerLook, track: Track?, c: Palette, glow: Color, modifier: Modifier = Modifier) {
    val platform = LocalPlatform.current
    Box(modifier.fillMaxSize()) {
        when (look.background) {
            PlayerBackground.Blur -> {
                AnimatedContent(track?.imageUrl, transitionSpec = { fadeIn(tween(700)) togetherWith fadeOut(tween(700)) }, label = "backdrop") { url ->
                    val painter = platform.image(url, 64)
                    if (painter != null) {
                        // A tiny copy of the cover, blurred and stretched over the screen: soft on every phone
                        // (stretching smooths it even where there's no real blur) and cheap to draw.
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            val small = 36.dp
                            val stretch = max(maxWidth / small, maxHeight / small) * 1.25f
                            Image(
                                painter, null,
                                Modifier
                                    .align(Alignment.Center)
                                    .size(small)
                                    .graphicsLayer { scaleX = stretch; scaleY = stretch }
                                    .blur(5.dp, BlurredEdgeTreatment.Rectangle),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    } else {
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(lerp(glow, Color.Black, 0.45f), c.background))))
                    }
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.34f), 0.5f to Color.Black.copy(alpha = 0.42f), 1f to Color.Black.copy(alpha = 0.66f)),
                    ),
                )
            }
            PlayerBackground.Glow -> Box(
                Modifier.fillMaxSize().drawBehind {
                    drawRect(softGlow(glow, 0.46f, Offset(size.width / 2f, size.height * 0.36f), size.width * 1.25f))
                },
            )
            PlayerBackground.Gradient -> Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to lerp(glow, Color.Black, if (c.dark) 0.35f else 0f).copy(alpha = if (c.dark) 1f else 0.45f), 0.75f to c.background),
                ),
            )
            PlayerBackground.Theme -> {}
        }
    }
}

private fun sourceLabel(source: Source?): String = when (source) {
    is Source.FromPlaylist -> "PLAYING FROM PLAYLIST"
    is Source.FromAlbum -> "PLAYING FROM ALBUM"
    is Source.FromArtist -> "PLAYING FROM ARTIST"
    Source.Liked -> "PLAYING FROM YOUR LIBRARY"
    is Source.Search -> "PLAYING FROM SEARCH"
    is Source.Dj -> "PLAYING FROM YOUR DJ"
    is Source.Other -> "PLAYING FROM"
    null -> "NOW PLAYING"
}

@Composable
private fun PlayerTopBar(ui: UiState, source: Source?, track: Track) {
    val c = Haze.colors
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Lucide.ChevronDown, { ui.playerOpen = false }, size = 28.dp, box = 46.dp, description = "Close")
        Column(
            Modifier.weight(1f).pressable(enabled = source != null && source !is Source.Other && source !is Source.Search) {
                source?.let { ui.openSource(it) }
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HText(sourceLabel(source), Haze.type.caption.copy(fontSize = 11.sp, letterSpacing = 1.1.sp), color = c.muted, maxLines = 1)
            HText(source?.title ?: track.album, Haze.type.label.copy(fontSize = 14.sp), maxLines = 1)
        }
        IconBtn(Lucide.EllipsisVertical, { ui.menu = TrackMenu(track, source) }, size = 22.dp, box = 46.dp, description = "More")
    }
}

@Composable
private fun TitleBlock(track: Track, look: PlayerLook, ui: UiState) {
    val app = LocalApp.current
    val liked by app.likedIds.collectAsState()
    val c = Haze.colors
    val center = look.align == TextAlign.Center
    Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = if (center) 28.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
            AnimatedContent(track, transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(180)) }, contentKey = { it.id }, label = "title") { t ->
                Column(horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
                    HText(
                        t.name,
                        Haze.type.headline.copy(fontSize = look.titleSize.sp, lineHeight = (look.titleSize * 1.18f).sp, fontWeight = FontWeight.ExtraBold),
                        Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 2500),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(3.dp))
                    HText(
                        t.artistLine, Haze.type.subtitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), color = c.text.copy(alpha = 0.72f), maxLines = 1,
                        modifier = Modifier.pressable(scale = 0.97f) { t.artistIds.firstOrNull()?.let { ui.open(haze.ui.Route.ArtistPage(it)) } },
                    )
                    if (look.showAlbum && t.album.isNotEmpty()) {
                        HText(t.album, Haze.type.bodySmall, color = c.muted.copy(alpha = 0.8f), maxLines = 1)
                    }
                }
            }
        }
        if (!center) {
            val isLiked = track.id in liked
            HeartButton(isLiked) { app.toggleLike(track) }
        }
    }
}

@Composable
fun HeartButton(liked: Boolean, size: androidx.compose.ui.unit.Dp = 26.dp, onClick: () -> Unit) {
    val c = Haze.colors
    val pop = remember { Animatable(1f) }
    LaunchedEffect(liked) {
        if (liked) {
            pop.snapTo(0.6f)
            pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
        }
    }
    Box(Modifier.size(48.dp).pressable(scale = 0.84f, onClick = onClick), contentAlignment = Alignment.Center) {
        HazeIcon(
            if (liked) Solid.Heart else Lucide.Heart,
            Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value },
            size = size, tint = if (liked) c.accent else c.text.copy(alpha = 0.85f),
            contentDescription = if (liked) "Remove from Liked Songs" else "Add to Liked Songs",
        )
    }
}

/** Elapsed and remaining time on their own, for when the seek bar is the ring or hidden. */
@Composable
private fun TimesOnly(durationMs: Long, playing: Boolean, modifier: Modifier) {
    val position = rememberPosition(playing)
    Row(modifier.fillMaxWidth()) {
        HText(haze.model.formatDuration(position), Haze.type.caption, color = Haze.colors.muted)
        Spacer(Modifier.weight(1f))
        HText("-" + haze.model.formatDuration(max(durationMs - position, 0)), Haze.type.caption, color = Haze.colors.muted)
    }
}

@Composable
private fun ExtrasRow(ui: UiState, track: Track, look: PlayerLook) {
    val app = LocalApp.current
    val dj by app.dj.state.collectAsState()
    val liked by app.likedIds.collectAsState()
    Row(Modifier.fillMaxWidth().padding(horizontal = 26.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        ExtraButton(Lucide.MicVocal, "Lyrics") { ui.playerPage = PlayerPage.Lyrics }
        ExtraButton(Lucide.Sparkles, if (dj.on) "DJ on" else "DJ", active = dj.on) {
            ui.playerOpen = false
            ui.select(Tab.Dj)
        }
        if (look.align == TextAlign.Center) {
            val isLiked = track.id in liked
            HeartButton(isLiked, 24.dp) { app.toggleLike(track) }
        }
        val platform = LocalPlatform.current
        ExtraButton(Lucide.Share2, "Share") { platform.share(shareLink(track)) }
        ExtraButton(Lucide.ListMusic, "Up next") { ui.playerPage = PlayerPage.Queue }
    }
}

/** The song's page on Spotify, for sharing. */
fun shareLink(track: Track) = "https://open.spotify.com/track/${track.id}"

@Composable
private fun ExtraButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val c = Haze.colors
    Box(Modifier.size(48.dp).pressable(scale = 0.86f, onClick = onClick), contentAlignment = Alignment.Center) {
        HazeIcon(icon, size = 22.dp, tint = if (active) c.accent else c.text.copy(alpha = 0.78f), contentDescription = label)
        if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(4.dp).background(c.accent, CircleShape))
    }
}

/** A see-through panel for Now Playing, which already sits on a blurred or coloured background. */
fun Modifier.frost(shape: Shape, palette: Palette): Modifier = this
    .clip(shape)
    .background(if (palette.dark) Color.White.copy(alpha = 0.075f) else Color.Black.copy(alpha = 0.05f))
    .border(1.dp, Brush.verticalGradient(listOf(palette.text.copy(alpha = 0.12f), palette.text.copy(alpha = 0.03f))), shape)

/** What the DJ just said, over the top of the player. */
@Composable
private fun DjBubble(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val dj by app.dj.state.collectAsState()
    val settings by app.settings.collectAsState()
    val c = Haze.colors
    val line = dj.line
    val shown = line != null && settings.dj.mode != DjMode.Queue
    var last by remember { androidx.compose.runtime.mutableStateOf(line) }
    if (line != null) last = line
    AnimatedVisibility(
        shown, modifier,
        enter = fadeIn(tween(240)) + slideInVertically(spring(dampingRatio = 0.75f)) { -it / 2 },
        exit = fadeOut(tween(300)) + slideOutVertically(tween(300)) { -it / 3 },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Color.Black.copy(alpha = 0.42f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.size(30.dp).background(Brush.linearGradient(listOf(c.accent, lerp(c.accent, Color.White, 0.45f))), CircleShape), contentAlignment = Alignment.Center) {
                HazeIcon(Solid.Sparkle, size = 15.dp, tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                HText(settings.dj.name.uppercase(), Haze.type.caption.copy(fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold), color = Color.White.copy(alpha = 0.75f))
                Spacer(Modifier.height(2.dp))
                HText(last?.text.orEmpty(), Haze.type.body.copy(fontSize = 14.5.sp, lineHeight = 20.sp), color = Color.White, maxLines = 4)
            }
        }
    }
}

/** A peek at the lyrics under the controls; tap for the full page. */
@Composable
private fun LyricsCard(ui: UiState, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val lyricsState by app.lyrics.collectAsState()
    val state by app.player.state.collectAsState()
    val settings by app.settings.collectAsState()
    val c = Haze.colors
    val lyrics = (lyricsState.lyrics as? Load.Ready)?.value
    val tick = rememberTicker(state.playing, everyMs = 200)
    Column(
        modifier
            .fillMaxWidth()
            .frost(RoundedCornerShape(Haze.shapes.large), c)
            .pressable(scale = 0.98f) { ui.playerPage = PlayerPage.Lyrics }
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HText("Lyrics", Haze.type.title)
            Spacer(Modifier.weight(1f))
            HazeIcon(Lucide.Maximize2, size = 18.dp, tint = c.muted)
        }
        Spacer(Modifier.height(14.dp))
        when {
            lyricsState.lyrics is Load.Loading -> HText("Looking for lyrics…", Haze.type.body, color = c.muted)
            lyrics == null || lyrics.lines.isEmpty() -> HText("No lyrics for this song.", Haze.type.body, color = c.muted)
            else -> {
                tick()
                val at = app.player.position() + settings.lyrics.offsetMs
                val active = lyrics.activeLine(at).coerceAtLeast(0)
                val from = max(active - 1, 0)
                for (i in from until min(from + 4, lyrics.lines.size)) {
                    val line = lyrics.lines[i]
                    HText(
                        line.text.ifEmpty { "♪" },
                        Haze.type.headline.copy(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.ExtraBold),
                        color = if (i == active && lyrics.synced) c.text else c.text.copy(alpha = 0.38f),
                        maxLines = 2,
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun UpNextCard(ui: UiState, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val next = (state.queue + state.upcoming).take(3)
    if (next.isEmpty()) return
    val c = Haze.colors
    Column(modifier.fillMaxWidth().frost(RoundedCornerShape(Haze.shapes.large), c).padding(vertical = 14.dp)) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            HText("Up next", Haze.type.title)
            Spacer(Modifier.weight(1f))
            HText("Open queue", Haze.type.label, color = c.accent, modifier = Modifier.pressable { ui.playerPage = PlayerPage.Queue })
        }
        Spacer(Modifier.height(6.dp))
        next.forEachIndexed { i, t ->
            TrackRow(t, {
                if (i < state.queue.size) app.player.jumpToQueued(i) else app.player.jumpToUpcoming(i - state.queue.size)
            })
        }
    }
}

/** The small cover, title and artist at the top of the lyrics and queue pages. */
@Composable
fun MiniHeader(track: Track, onClose: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    val c = Haze.colors
    Row(modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(track.imageUrl, Modifier.size(48.dp), RoundedCornerShape(Haze.shapes.small), hint = 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            HText(track.name, Haze.type.subtitle, maxLines = 1)
            HText(track.artistLine, Haze.type.bodySmall, color = c.muted, maxLines = 1)
        }
        trailing()
        IconBtn(Lucide.ChevronDown, onClose, size = 26.dp, box = 44.dp, background = c.text.copy(alpha = 0.1f), description = "Close")
    }
}

/** Space for the gesture bar: fills the bottom inset. */
@Composable
fun BottomInset() {
    Spacer(Modifier.height(LocalInsets.current.bottom))
}
